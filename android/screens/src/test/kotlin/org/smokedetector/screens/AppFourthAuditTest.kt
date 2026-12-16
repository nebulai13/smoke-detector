package org.smokedetector.screens

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.Services
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.DEVICE_ID
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.DeviceCalls
import org.smokedetector.screens.testing.ErasableLogbooks
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.Push
import org.smokedetector.screens.testing.appOver
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.logIn
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.tokenFor
import java.util.concurrent.CopyOnWriteArrayList

// What the final audit of slice 4 (the built app model, push and deletion, 2026-12-10) found: J1, J2 and J7. The order
// of events is decided by holding an answer of the fake server or a call of a fake and releasing it, never by sleeping.

class AppFourthAuditTest {
    /** Every route [app] publishes from now on, in order (collected in the publishing thread). */
    private fun Device.routesOf(app: AppModel): List<Route> {
        val seen = CopyOnWriteArrayList<Route>()
        scope.launch(Dispatchers.Unconfined) { app.route.collect { seen += it } }

        return seen
    }

    // --- J1. A tapped notification never throws the user out of a state ---

    @Test
    fun `FR-NOTIF-02 a notification tapped while the start is still loading the account opens its screen once the account is loaded`() = screensTest {
        val me = member()
        tokens.token = "refresh-1"
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(me.id), "refresh-2") }
        val account = Gate()
        server.on("GET", "/me") {
            account.await()
            json(meJson(me))
        }
        val app = app()
        val routes = routesOf(app)

        val starting = app.start()
        eventually { server.requests("GET", "/me").size == 1 }
        app.openFromPush("reaction")
        account.open()
        starting.join()

        assertEquals(Route.Feed, app.route.value)
        // The login never flashed for somebody who turned out to be signed in.
        assertFalse(Route.Login in routes, routes.toString())
        assertTrue(app.back())
        assertEquals(Route.More, app.route.value)
        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `FR-NOTIF-02 a notification tapped while the start finds nobody signed in leads to the login, and the next login opens "Today"`() = screensTest {
        val me = member()
        tokens.token = "refresh-1"
        val renewal = Gate()
        server.on("POST", "/auth/refresh") {
            renewal.await()
            problem(401, "invalid_refresh_token")
        }
        val app = app()

        val starting = app.start()
        eventually { server.requests("POST", "/auth/refresh").size == 1 }
        app.openFromPush("badge_earned")
        renewal.open()
        starting.join()
        assertEquals(Route.Login, app.route.value)

        // The target was dropped: it was nobody's.
        givenAnAccount(me)
        logIn(app, me)
        eventually { app.route.value != Route.Loading && app.route.value != Route.Login }
        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `FR-NOTIF-02 a notification tapped at the offline start changes nothing`() = screensTest {
        val me = member()
        lastAccount.userId = me.id
        givenNoConnection()
        val app = app()
        app.start().join()
        assertTrue(app.route.value is Route.OfflineStart, app.route.value.toString())

        app.openFromPush("duel_invitation")

        assertTrue(app.route.value is Route.OfflineStart, app.route.value.toString())
        assertTrue(app.offlineStart.value != null)
    }

    @Test
    fun `FR-NOTIF-02 a notification tapped at "cannot start" changes nothing`() = screensTest {
        givenNoConnection()
        val app = app()
        app.start().join()
        assertTrue(app.route.value is Route.CannotStart, app.route.value.toString())
        val before = app.route.value

        app.openFromPush("reaction")

        assertEquals(before, app.route.value)
    }

    // --- J2. A session that ends by itself ends the phone's push registration ---

    @Test
    fun `FR-NOTIF-01 a session that ends by itself ends the push registration on the device at once, and keeps the logs that wait`() = screensTest {
        val me = member()
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)
        signedInTo(app, me)
        logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))
        assertEquals(listOf("register"), calls.calls())

        // The server refuses the renewal: the session ends by itself, no logout of the user's.
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        services.session.refresh()

        assertEquals(Route.Login, app.route.value)
        eventually { push.tokens.deleted.get() == 1 && push.memory.owner == null }
        // No request: the session is gone, and the server deletes the device when FCM calls the token gone.
        assertEquals(listOf("register"), calls.calls())
        assertEquals(DEVICE_ID, push.memory.deviceId)
        // A session that ends by itself is no logout: the logs that wait stay (NFR-03).
        assertEquals(1, logbooks.pendingOf(me.id))
    }

    // --- J7. Deleting the account: another account signed in while the device is being cleaned ---

    /** Logbooks whose [erase] waits until [release] is completed (after completing [started]). */
    private class HeldErase(services: () -> Services) : Logbooks {
        val inner = ErasableLogbooks(services)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun logbookFor(userId: String): Logbook = inner.logbookFor(userId)

        override suspend fun erase(userId: String) {
            started.complete(Unit)
            release.await()
            inner.erase(userId)
        }
    }

    @Test
    fun `FR-ACC-08 a session that became another account's after the 204, while the device was being cleaned, is not ended`() = screensTest {
        val me = member()
        val bob = "0193a000-0000-7000-8000-00000000b0b0"
        val logbooks = HeldErase { services }
        val app = signedInTo(appOver(logbooks = logbooks), me)
        server.givenSettings()
        server.on("DELETE", "/me") { noContent() }
        val delete = settingsOf(app).delete
        delete.typePassword("correct horse battery")
        delete.confirm(true)

        val deleting = delete.delete()
        logbooks.started.await()
        // The 204 has arrived and the device is being cleaned: meanwhile the session's token becomes Bob's.
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(bob), "refresh-3") }
        services.session.refresh()
        logbooks.release.complete(Unit)
        deleting.join()

        assertEquals(listOf(me.id), logbooks.inner.erased.toList())
        assertEquals(SessionStatus.SignedIn, services.session.status())
        assertEquals(bob, services.session.userId())
        assertNull(app.deletedNote.value)
    }
}
