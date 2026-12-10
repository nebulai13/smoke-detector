package org.smokedetector.app.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.DeviceFlags
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.LastAccountStore
import org.smokedetector.screens.LastProductStore
import java.io.IOException

// The small notes of the device in SharedPreferences: they hold no token and nothing personal but an account id.
// Why not DataStore: two values and a few per-account keys, read at the start and written rarely; SharedPreferences
// with `commit()` says whether the write reached the disk, which is what the core needs to know, and costs no library.
// Every read and write runs on Dispatchers.IO (the first read of a file loads it from the disk).

/** The note of a logout still owed to the server ([DeviceFlags]). */
class PrefsDeviceFlags(context: Context) : DeviceFlags {
    private val prefs = context.getSharedPreferences(DEVICE_FILE, Context.MODE_PRIVATE)

    override suspend fun logoutOwed(): Boolean = withContext(Dispatchers.IO) { prefs.getBoolean(LOGOUT_OWED, false) }

    override suspend fun setLogoutOwed(owed: Boolean) = withContext(Dispatchers.IO) {
        prefs.commitOrThrow { putBoolean(LOGOUT_OWED, owed) }
    }
}

/** The id of the account last signed in on this device, nothing else ([LastAccountStore]). */
class PrefsLastAccountStore(context: Context) : LastAccountStore {
    private val prefs = context.getSharedPreferences(DEVICE_FILE, Context.MODE_PRIVATE)

    override suspend fun read(): String? = withContext(Dispatchers.IO) { prefs.getString(LAST_ACCOUNT, null) }

    override suspend fun write(userId: String) = withContext(Dispatchers.IO) {
        prefs.commitOrThrow { putString(LAST_ACCOUNT, userId) }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        prefs.commitOrThrow { remove(LAST_ACCOUNT) }
    }
}

/**
 * What the app keeps per account besides its logbook, under keys that start with the account id and a dot (the later
 * slices put the product logged last and the badges shown here). [forget] removes every such key, so a key added later
 * is forgotten too. Never throws.
 */
class PrefsAccountDeviceData(context: Context, private val logger: CoreLogger) : AccountDeviceData {
    private val prefs = context.getSharedPreferences(ACCOUNT_FILE, Context.MODE_PRIVATE)

    override suspend fun forget(userId: String) {
        withContext(Dispatchers.IO) {
            val prefix = "$userId."
            val ok = prefs.edit().apply { prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove) }.commit()
            if (!ok) logger.log("What the device keeps for an account could not be forgotten.")
        }
    }
}

/**
 * The product each account logged last on this device ([LastProductStore]), in the per-account file under
 * `<userId>.last-product`, so that [PrefsAccountDeviceData.forget] forgets it with the rest at a logout. A store that
 * cannot be read or written loses the choice (never throws): the plan's product is the big button again.
 */
class PrefsLastProductStore(context: Context) : LastProductStore {
    private val prefs = context.getSharedPreferences(ACCOUNT_FILE, Context.MODE_PRIVATE)

    override suspend fun read(userId: String): ProductType? = withContext(Dispatchers.IO) {
        val stored = runCatching { prefs.getString("$userId$LAST_PRODUCT", null) }.getOrNull()
        ProductType.entries.firstOrNull { it.name == stored }
    }

    override suspend fun write(userId: String, product: ProductType) {
        withContext(Dispatchers.IO) { runCatching { prefs.edit().putString("$userId$LAST_PRODUCT", product.name).commit() } }
    }
}

private fun SharedPreferences.commitOrThrow(change: SharedPreferences.Editor.() -> Unit) {
    if (!edit().apply(change).commit()) throw IOException("A note of the device could not be written.")
}

private const val DEVICE_FILE = "smoke-detector-device"
private const val ACCOUNT_FILE = "smoke-detector-account-data"
private const val LOGOUT_OWED = "logout-owed"
private const val LAST_ACCOUNT = "last-account"
private const val LAST_PRODUCT = ".last-product"
