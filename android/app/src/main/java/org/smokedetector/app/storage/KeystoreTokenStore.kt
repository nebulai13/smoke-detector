package org.smokedetector.app.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.TokenStore
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The refresh token on the device (NFR-06; HLD §6.4): encrypted with AES-GCM under a key that lives in the Android
 * Keystore and never leaves it, the result in one small file in `noBackupFilesDir` (never in a backup, and the app
 * declares `allowBackup="false"` besides). The file holds the 12-byte IV and then the ciphertext with its tag.
 *
 * Why not EncryptedSharedPreferences: deprecated (security-crypto 1.1.0); the same protection takes these few lines.
 * Why not DataStore: one value that is replaced whole; an [AtomicFile] writes it all or nothing as well.
 *
 * A failure of the Keystore or of the file is thrown (an [IOException]): the core then says "cannot tell" and keeps the
 * user's state. One case is not a failure but a loss: the file is there and the key is gone (the Keystore was reset,
 * the phone restored from a full image). That token can never be read again, so the file is removed and there is no
 * token: the app starts signed out and the user logs in again.
 */
class KeystoreTokenStore(private val file: File, private val logger: CoreLogger) : TokenStore {
    private val mutex = Mutex()
    private val atomic = AtomicFile(file)

    override suspend fun read(): String? = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val key = existingKey()
            if (key == null) {
                logger.log("The key of the stored refresh token is gone; the token is removed.")
                atomic.delete()
                return@withContext null
            }
            storage("read") {
                val bytes = atomic.readFully()
                if (bytes.size <= IV_BYTES) throw IOException("The stored refresh token is cut short.")
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
                String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
            }
        }
    }

    override suspend fun write(refreshToken: String): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            storage("write") {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                // The Keystore chooses the IV: a key that is not allowed to take a caller's IV cannot be misused.
                cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey())
                val sealed = cipher.iv + cipher.doFinal(refreshToken.toByteArray(Charsets.UTF_8))
                val stream = atomic.startWrite()
                try {
                    stream.write(sealed)
                    atomic.finishWrite(stream)
                } catch (e: IOException) {
                    atomic.failWrite(stream)
                    throw e
                }
            }
        }
    }

    override suspend fun clear(): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            atomic.delete()
            if (file.exists()) throw IOException("The stored refresh token could not be removed.")
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = storage("open the key") { keyStore().getKey(ALIAS, null) as SecretKey? }

    private fun newKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    /** Turns the Keystore's and the cipher's exceptions into an [IOException], without their message (never logged). */
    private inline fun <T> storage(what: String, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: GeneralSecurityException) {
        throw IOException("The refresh token store could not $what (${e.javaClass.simpleName}).")
    } catch (e: RuntimeException) {
        // The Keystore throws ProviderException and friends for a locked or broken keystore.
        throw IOException("The refresh token store could not $what (${e.javaClass.simpleName}).")
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "smoke-detector.refresh-token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
