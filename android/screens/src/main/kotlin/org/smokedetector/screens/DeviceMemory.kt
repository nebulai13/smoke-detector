package org.smokedetector.screens

import org.smokedetector.core.logging.Logbook

// What the screens keep on the device besides the session's tokens (those are the core's `TokenStore` and
// `DeviceFlags`). Interfaces only: :app implements them (DataStore, Room); the tests use ones in memory.

/**
 * The account last signed in on this device (FR-LOG-02, NFR-03; HLD §6.2 "Starting without a connection"; the web's
 * `app/lastAccount.ts`): its id and nothing else, no name, no address.
 *
 * Written when a signed-in start knows the account (the account gate), so another account that signs in replaces it.
 * Removed whenever the session ends on this device (a logout, a refused renewal, a logout still owed at the start,
 * `Session.end`). A start without a connection keeps it. A store that cannot be read counts as "none": the app then
 * says it has no connection, as without a remembered account.
 */
public interface LastAccountStore {
    public suspend fun read(): String?

    public suspend fun write(userId: String)

    public suspend fun clear()
}

/** The logbook of each account on this device (`logbookStoreName(userId)`; Room in :app). The same one per user. */
public fun interface Logbooks {
    public suspend fun logbookFor(userId: String): Logbook

    // slice 4: deleting the account (DeleteAccountModel). A default, so that the logbooks of the earlier slices' tests
    // stay what they are; :app's Room logbooks must override it.

    /**
     * Erases the logbook of [userId] for good (FR-ACC-08, NFR-03): not only emptied, its database files deleted
     * (`SQLiteDatabase.deleteDatabase` of `logbookStoreName(userId)`, with its `-wal` and `-shm`), after the store this
     * process holds for it was closed. From its first step on, [logbookFor] of that account opens nothing again in this
     * process (it throws), so neither the dashboard's sync nor the background sync can make the database again. Throws
     * when the files cannot be deleted; the deletion of the account goes on all the same.
     *
     * The default (for logbooks that cannot do better, such as the in-memory ones of the earlier tests) empties the
     * logbook and then throws [UnsupportedOperationException]: what it held is gone, but it was not erased for good.
     */
    public suspend fun erase(userId: String) {
        logbookFor(userId).clear()
        throw UnsupportedOperationException("This logbook store cannot be erased for good.")
    }
}

/**
 * Everything else the app keeps per account on the device (the web's `forgetAccountOnDevice`): the product logged last,
 * the badges shown, and what later slices add. One function forgets it all, so a logout forgets every new key too.
 */
public fun interface AccountDeviceData {
    /** Forgets what this device keeps for the account. Never throws. */
    public suspend fun forget(userId: String)
}

/** The device storage of the screens, in one place. */
public class DeviceMemory(
    public val lastAccount: LastAccountStore,
    public val logbooks: Logbooks,
    public val accountData: AccountDeviceData,
)
