package org.smokedetector.app.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.DeviceFlags
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.BadgeKey
import org.smokedetector.screens.LastAccountStore
import org.smokedetector.screens.LastProductStore
import org.smokedetector.screens.PushMemory
import org.smokedetector.screens.ShownBadgesStore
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
 * What the app keeps per account besides its logbook, under keys that start with the account id and a dot (the
 * product logged last, [PrefsLastProductStore], and the badges shown, [PrefsShownBadgesStore]). [forget] removes every
 * such key, so a key added later is forgotten too. Never throws. Called at a logout and at the deletion of the account.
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

/**
 * The badges this device has shown to each account ([ShownBadgesStore], FR-GAME-06), in the per-account file under
 * `<userId>.shown-badges` (the badges' wire keys, nothing else), so that [PrefsAccountDeviceData.forget] forgets them
 * with the rest at a logout and at the deletion of the account. A store that cannot be read counts as "nothing shown";
 * one that cannot be written changes nothing (never throws).
 */
class PrefsShownBadgesStore(context: Context) : ShownBadgesStore {
    private val prefs = context.getSharedPreferences(ACCOUNT_FILE, Context.MODE_PRIVATE)

    override suspend fun shown(userId: String): Set<BadgeKey> = withContext(Dispatchers.IO) {
        val stored = runCatching { prefs.getStringSet("$userId$SHOWN_BADGES", null) }.getOrNull().orEmpty()
        BadgeKey.entries.filter { it.wire in stored }.toSet()
    }

    override suspend fun remember(userId: String, badges: Set<BadgeKey>) {
        if (badges.isEmpty()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val before = prefs.getStringSet("$userId$SHOWN_BADGES", null).orEmpty()
                // A new set: the one SharedPreferences hands out must not be changed.
                prefs.edit(commit = true) { putStringSet("$userId$SHOWN_BADGES", before + badges.map { it.wire }) }
            }
        }
    }
}

/**
 * What the device keeps for notifications ([PushMemory]): the id of this installation (a UUID the push device makes
 * once) and the id of the account that turned notifications on here. In a file of its own, NOT per account.
 *
 * - **A logout** forgets nothing here by itself: [org.smokedetector.screens.PushDevice] removes the device and sets the
 *   owner to nobody when the account that logs out is the owner; the device id stays.
 * - **Deleting the account** likewise sets the owner to nobody when it was that account; the device id stays.
 * - **Nothing** ever forgets the device id but clearing the app's data (or uninstalling it); it is the same
 *   installation for whoever signs in, and says nothing about a person. It is never in a backup (`allowBackup` off).
 *
 * A failed write throws [IOException] (the push device then counts the step as failed).
 */
class PrefsPushMemory(context: Context) : PushMemory {
    private val prefs = context.getSharedPreferences(PUSH_FILE, Context.MODE_PRIVATE)

    override suspend fun deviceId(): String? = withContext(Dispatchers.IO) { prefs.getString(PUSH_DEVICE_ID, null) }

    override suspend fun setDeviceId(id: String) = withContext(Dispatchers.IO) {
        prefs.commitOrThrow { putString(PUSH_DEVICE_ID, id) }
    }

    override suspend fun owner(): String? = withContext(Dispatchers.IO) { prefs.getString(PUSH_OWNER, null) }

    override suspend fun setOwner(userId: String?) = withContext(Dispatchers.IO) {
        prefs.commitOrThrow { if (userId == null) remove(PUSH_OWNER) else putString(PUSH_OWNER, userId) }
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
private const val SHOWN_BADGES = ".shown-badges"
private const val PUSH_FILE = "smoke-detector-push"
private const val PUSH_DEVICE_ID = "device-id"
private const val PUSH_OWNER = "owner"
