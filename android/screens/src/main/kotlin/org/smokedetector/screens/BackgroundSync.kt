package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import org.smokedetector.core.Services
import org.smokedetector.core.api.WrongAccountError
import org.smokedetector.core.logging.SyncStatus
import org.smokedetector.core.session.SessionStatus

// Slice 4: sending the waiting logs while the app is closed (FR-LOG-02, NFR-03, NFR-06; HLD §5.1).

/** What a run of [syncInBackground] asks of the worker. */
public enum class BackgroundSyncResult {
    /** Done, or nothing to do (also: nothing may be sent). The worker answers `Result.success()`. */
    Done,

    /** Worth another try later (no connection, the server failed, logs still waiting). The worker answers `Result.retry()`. */
    Retry,
}

/**
 * What WorkManager runs while the app is closed (a `CoroutineWorker` of :app, unique one-time work with a network
 * constraint, enqueued when the app goes to the background with logs waiting; no periodic work): sends the waiting logs of the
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
public suspend fun syncInBackground(services: Services, lastAccount: LastAccountStore, logbooks: Logbooks): BackgroundSyncResult {
    // 1. Whose logs: the account last signed in. A store that cannot be read counts as none.
    val remembered = try {
        lastAccount.read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } ?: return BackgroundSyncResult.Done

    // 2. The session as it is; restored only when it is not known yet (an owed logout is delivered then).
    val session = services.session
    when (session.status()) {
        SessionStatus.SignedIn -> Unit
        SessionStatus.SignedOut -> return BackgroundSyncResult.Done
        SessionStatus.Unknown -> {
            val status = try {
                session.restore()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No connection, the server failed, or the device storage cannot tell: later.
                return BackgroundSyncResult.Retry
            }
            if (status != SessionStatus.SignedIn) return BackgroundSyncResult.Done
        }
    }

    // 3. Only with that account's own session: the logs of one account never go out with another's token.
    if (session.userId() != remembered) return BackgroundSyncResult.Done

    // 4. Its logbook, through its own API (the logbook's).
    return try {
        val logbook = logbooks.logbookFor(remembered)
        val outcome = logbook.sync()
        when {
            outcome.status == SyncStatus.Offline -> BackgroundSyncResult.Retry
            logbook.pending() > 0 -> BackgroundSyncResult.Retry
            // Refused logs are kept in the logbook for the user (FR-LOG-07): nothing more to send.
            else -> BackgroundSyncResult.Done
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: WrongAccountError) {
        // The session became somebody else's meanwhile: nothing may be sent.
        BackgroundSyncResult.Done
    } catch (_: Exception) {
        // The server failed, the connection broke, or the logbook cannot be opened now: later.
        BackgroundSyncResult.Retry
    }
}
