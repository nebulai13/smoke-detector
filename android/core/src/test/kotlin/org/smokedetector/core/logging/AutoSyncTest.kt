package org.smokedetector.core.logging

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

// When the outbox is sent without the user doing anything (HLD §6 "Background sync"), ported from
// web/src/core/logging/autosync.test.ts, one test for each test there and in the same order: when the connection
// comes back, when the app comes to the front, and when it starts.
//
// The browser's `online` and `visibilitychange` events become two flows the app feeds (SyncTriggers). Nothing here
// talks to a server, so these tests run on the virtual clock of runTest.
//
// The auto sync runs in the background scope of the test, and `advanceUntilIdle()` does not run background work:
// after each trigger the tests run what is due with `runCurrent()`. (The first version used `advanceUntilIdle()`, so
// two tests could not pass and one could not fail.)

@OptIn(ExperimentalCoroutinesApi::class)
class AutoSyncTest {
    private class Triggers : SyncTriggers {
        override val connectionBack = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        override val cameToFront = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    }

    /** Starts the auto sync in the background of the test, and lets it subscribe to the triggers. */
    private fun TestScope.start(triggers: SyncTriggers, sync: suspend () -> Unit, onError: ((Throwable) -> Unit)? = null): () -> Unit {
        val stop = startAutoSync(backgroundScope, triggers, sync, onError)
        runCurrent()

        return stop
    }

    @Test
    fun `NFR-03 syncs when it starts, when the connection comes back and when the app comes to the front`() = runTest {
        val triggers = Triggers()
        val syncs = AtomicInteger()
        val stop = start(triggers, { syncs.incrementAndGet() })
        runCurrent()
        assertEquals(1, syncs.get())

        triggers.connectionBack.emit(Unit)
        runCurrent()
        assertEquals(2, syncs.get())

        // Adapted: the web test also checks that the page going to the background syncs nothing. On Android the app
        // only reports coming to the front.
        triggers.cameToFront.emit(Unit)
        runCurrent()
        assertEquals(3, syncs.get())

        stop()
    }

    @Test
    fun `stops listening when it is stopped`() = runTest {
        val triggers = Triggers()
        val syncs = AtomicInteger()
        val stop = start(triggers, { syncs.incrementAndGet() })
        runCurrent()
        assertEquals(1, syncs.get())

        stop()
        triggers.connectionBack.tryEmit(Unit)
        triggers.cameToFront.tryEmit(Unit)
        runCurrent()

        assertEquals(1, syncs.get())
    }

    @Test
    fun `NFR-03 a sync that fails is reported and does not stop the next one`() = runTest {
        val triggers = Triggers()
        val failure = IllegalStateException("the server is down")
        val syncs = AtomicInteger()
        val failures = mutableListOf<Throwable>()
        val stop = start(
            triggers,
            sync = { if (syncs.incrementAndGet() == 1) throw failure },
            onError = { failures += it },
        )
        runCurrent()
        assertEquals(listOf<Throwable>(failure), failures)

        triggers.connectionBack.emit(Unit)
        runCurrent()

        assertEquals(2, syncs.get())
        assertEquals(listOf<Throwable>(failure), failures)
        stop()
    }
}
