package org.smokedetector.app.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.TokenStore
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The refresh token on the device (NFR-06; HLD §6.4): encrypted with AES-GCM under a key that lives in the Android
 * Keystore and never leaves it, the result in one small file in `noBackupFilesDir` (never in a backup, and the app
 * declares `allowBackup="false"` besides). The file holds the 12-byte IV and then the ciphertext with its tag. It is read
 * and written through [AtomicFile], so a write cut short by a crash leaves the token of before (its backup file is
 * honoured when it is read).
 *
 * Why not EncryptedSharedPreferences: deprecated (security-crypto 1.1.0); the same protection takes these few lines.
 * Why not DataStore: one value that is replaced whole; an [AtomicFile] writes it all or nothing as well.
 *
 * Two kinds of failure, kept apart so that the app can neither lose a good token nor be stuck on "cannot start". Only
 * these count as "never readable"; everything else may pass:
 * - **Can never be read again: no token.** Exactly these: the file is cut short (no more than the IV); the key is gone
 *   (no entry under the alias: the Keystore was reset, the phone restored from an image); the key cannot be recovered
 *   (`UnrecoverableKeyException`); the key was permanently invalidated (`KeyPermanentlyInvalidatedException`); the tag
 *   does not match (`AEADBadTagException`: the file was damaged, or it was sealed under another key). Trying again would
 *   fail the same way for ever, so the file is removed, [read] answers `null`, and the app starts signed out: the user
 *   logs in again.
 * - **May pass: "cannot tell".** Anything else, among them a plain `InvalidKeyException` (the cipher refuses the key
 *   for a reason it does not say is permanent), any other `GeneralSecurityException`, a `ProviderException` or other
 *   `RuntimeException` of a locked or busy Keystore, and a file that cannot be read now. Thrown as an [IOException]
 *   (without the device's message, which could name anything); the stored file is KEPT: the core keeps the user's state,
 *   the app says it cannot start and offers "Try again", and the token is there when the Keystore answers again.
 *
 * Writing: only for the "never readable" kinds of the key (it cannot be recovered or was permanently invalidated) is the
 * key deleted from the Keystore and a new one made, so that a login can store its token; the token sealed under the old
 * key could never be read again anyway. A key that is gone is simply made anew. Any other failure of a write, a plain
 * `InvalidKeyException` among them, is an [IOException] and leaves the key and the stored file as they were.
 */
class KeystoreTokenStore(private val file: File, private val logger: CoreLogger) : TokenStore {
    private val mutex = Mutex()
    private val atomic = AtomicFile(file)

    override suspend fun read(): String? = mutex.withLock {
        withContext(Dispatchers.IO) {
            val bytes = try {
                atomic.readFully()
            } catch (_: FileNotFoundException) {
                // Neither the file nor its backup: no token.
                return@withContext null
            }
            if (bytes.size <= IV_BYTES) return@withContext lost("The stored refresh token is cut short")
            try {
                val key = existingKey() ?: return@withContext lost("The key of the stored refresh token is gone")
                storage("read") {
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
                    String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
                }
            } catch (e: NeverReadable) {
                lost(e.reason)
            }
        }
    }

    /** A token that can never be read again: removed, and there is none. Holding [mutex], on the IO dispatcher. */
    private fun lost(reason: String): String? {
        logger.log("$reason; it can never be read again and is removed.")
        atomic.delete()
        return null
    }

    override suspend fun write(refreshToken: String): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            val cipher = storage("write") { Cipher.getInstance(TRANSFORMATION) }
            try {
                // The Keystore chooses the IV: a key that is not allowed to take a caller's IV cannot be misused.
                storage("write") { cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey()) }
            } catch (e: NeverReadable) {
                // The key can never be used again: replaced, so that the login can keep its token.
                logger.log("${e.reason}; the key is replaced.")
                storage("replace the key") {
                    keyStore().deleteEntry(ALIAS)
                    cipher.init(Cipher.ENCRYPT_MODE, newKey())
                }
            }
            storage("write") {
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
            // AtomicFile keeps a backup next to the file while it writes: both must be gone.
            if (file.exists() || File(file.path + ".bak").exists()) throw IOException("The stored refresh token could not be removed.")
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

    /**
     * Turns the Keystore's and the cipher's exceptions into an [IOException] without their message (never logged), and
     * only the ones that mean "never readable again" (`AEADBadTagException`, `KeyPermanentlyInvalidatedException`,
     * `UnrecoverableKeyException`) into [NeverReadable]. A plain `InvalidKeyException` is NOT one of them: it may pass.
     */
    private inline fun <T> storage(what: String, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: AEADBadTagException) {
        throw NeverReadable("The stored refresh token does not match its key (${e.javaClass.simpleName})")
    } catch (e: KeyPermanentlyInvalidatedException) {
        // A subclass of InvalidKeyException: caught by name, before the plain one falls to GeneralSecurityException.
        throw NeverReadable("The key of the stored refresh token was invalidated (${e.javaClass.simpleName})")
    } catch (e: UnrecoverableKeyException) {
        throw NeverReadable("The key of the stored refresh token cannot be recovered (${e.javaClass.simpleName})")
    } catch (e: GeneralSecurityException) {
        throw IOException("The refresh token store could not $what (${e.javaClass.simpleName}).")
    } catch (e: RuntimeException) {
        // The Keystore throws ProviderException and friends for a locked or broken keystore.
        throw IOException("The refresh token store could not $what (${e.javaClass.simpleName}).")
    }

    /** A token that can never be read again (see the class). */
    private class NeverReadable(val reason: String) : IOException(reason)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "smoke-detector.refresh-token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
