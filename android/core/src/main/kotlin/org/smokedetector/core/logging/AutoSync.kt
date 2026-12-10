package org.smokedetector.core.logging

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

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
 */
public fun startAutoSync(
    scope: CoroutineScope,
    triggers: SyncTriggers,
    sync: suspend () -> Unit,
    onError: ((Throwable) -> Unit)? = null,
): () -> Unit = TODO("not built yet")
