package org.smokedetector.screens

import org.smokedetector.core.Services

// Slice 4: sending the waiting logs while the app is closed (FR-LOG-02, NFR-03, NFR-06; HLD §5.1). Declarations only:
// not built yet.

/** What a run of [syncInBackground] asks of the worker. */
public enum class BackgroundSyncResult {
    /** Done, or nothing to do (also: nothing may be sent). The worker answers `Result.success()`. */
    Done,

    /** Worth another try later (no connection, the server failed, logs still waiting). The worker answers `Result.retry()`. */
    Retry,
}

/**
 * What WorkManager runs while the app is closed (a `CoroutineWorker` of :app, unique periodic work with a network
 * constraint, plus a one-time run when the app goes to the background with logs waiting): sends the waiting logs of the
 * account last signed in, **if and only if** the stored session is that account's.
 *
 * 1. Reads the account last signed in ([LastAccountStore.read]); none (or the store cannot be read): [Done], nothing
 *    asked.
 * 2. The session as it is: signed in already (the app runs in the same process), it is used as it is (no renewal);
 *    not known yet, it is restored (`Session.restore`: a logout still owed is delivered then, and nothing is sent).
 *    Signed out: [Done], nothing sent. No connection, or the server failed: [Retry].
 * 3. `session.userId()` must be the remembered account; anything else (somebody else, or "cannot tell"): [Done],
 *    nothing sent. The logs of one account never go out with another's token.
 * 4. Sends that account's logbook ([Logbooks.logbookFor], its `sync` through the account's API). Everything sent:
 *    [Done]. The connection broke, the server failed, or something still waits: [Retry]. Logs the server refused are
 *    kept for the user to see (FR-LOG-07): [Done].
 *
 * It shows nothing, logs nothing, and changes nothing on the device but what the session and the logbook change
 * themselves (it never writes or clears the remembered account). It never throws but for cancellation.
 */
public suspend fun syncInBackground(services: Services, lastAccount: LastAccountStore, logbooks: Logbooks): BackgroundSyncResult =
    TODO("not built yet")
