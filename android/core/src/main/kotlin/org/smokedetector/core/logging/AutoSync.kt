package org.smokedetector.core.logging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * The moments the app tells the auto sync about. On Android they come from `:app` later: a connectivity callback
 * (`ConnectivityManager.NetworkCallback.onAvailable`) and the process lifecycle (`ON_START`). WorkManager's periodic
 * sync (HLD §6) is a separate trigger of the app, not part of this.
 */
public interface SyncTriggers {
    /** Emits when the connection comes back (the web core's `online` event). */
    public val connectionBack: Flow<Unit>

    /** Emits when the app comes to the front (the web core's `visibilitychange` to `visible`). */
    public val cameToFront: Flow<Unit>
}

/**
 * Sends the outbox without the user doing anything (HLD §6 "Background sync", NFR-03), ported from
 * `web/src/core/logging/autosync.ts`: once at once, then every time one of the [triggers] emits.
 *
 * Runs in [scope] (and on its dispatcher). A sync that fails goes to [onError] (dropped quietly without one: the next
 * trigger tries again); a failure never stops the triggers, and neither does an [onError] that throws. Returns the
 * function that stops it.
 *
 * Structured: everything runs in one job, a child of [scope], so it ends with [scope] too. The triggers are listened
 * to from the moment this returns (their collectors start at once, not when the dispatcher gets to them), so a moment
 * that comes right after the start is not missed. Each sync runs in a coroutine of its own, so a slow sync does not
 * hold back the triggers; overlapping syncs are the logbook's business (its overlapping calls are one sync). Stopping
 * cancels the waiting for a sync in progress, not the logbook's run itself.
 */
public fun startAutoSync(
    scope: CoroutineScope,
    triggers: SyncTriggers,
    sync: suspend () -> Unit,
    onError: ((Throwable) -> Unit)? = null,
): () -> Unit {
    // Each sync is a child of the coroutine that starts it (the outer one at the start, a collector later): never of
    // the outer one once its body has returned, because a job that is completing takes no new children.
    fun CoroutineScope.startSync() {
        launch {
            try {
                sync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                try {
                    onError?.invoke(e)
                } catch (_: Throwable) {
                    // A failing error handler must not stop the auto sync either.
                }
            }
        }
    }
    val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        launch(start = CoroutineStart.UNDISPATCHED) { triggers.connectionBack.collect { startSync() } }
        launch(start = CoroutineStart.UNDISPATCHED) { triggers.cameToFront.collect { startSync() } }
        startSync()
    }

    return { job.cancel() }
}
