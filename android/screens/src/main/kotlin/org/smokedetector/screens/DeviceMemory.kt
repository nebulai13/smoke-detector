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
