package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor

// Starting without a connection (SRS FR-LOG-02, NFR-03; HLD §6.2; decided by the owner on 2026-12-08 in this narrow
// form), ported from web/src/app/offline-start.test.tsx, one test for each test there and in the same order: the device
// remembers which account was last signed in here, and without a connection the app offers one thing: to log a session
// for that account, and to undo a log made in this visit. Nothing stored is shown. The logs are never sent with another
// account's token.
//
// Changed: the web's start screen (the dashboard) sends the waiting logs once the connection is back; the dashboard
// comes with slice 2, so here the app opens at Route.Home and the logs wait in the account's logbook (no handler for
// `POST /logs/sync`: a request would fail the test). The test that they then go out moves to the dashboard's tests.
// Dropped: "after the connection is back the app opens at its start" (the web's offline screen can be opened at any
// address; an app has none: it always opens at its start, which "the same account" below checks).
// The UI's part, to check by hand: "Logged in this visit" and "Still no connection." are announced by TalkBack (live
// regions); after "Undo" the focus is on the big "+1" button.

class OfflineStartTest {
    private val bob = "0193a000-0000-7000-8000-00000000b0b0"

    private suspend fun Device.offline(me: Me): Pair<AppModel, OfflineStartModel> {
        lastAccount.userId = me.id
        givenNoConnection()
        val app = app()
        app.start().join()
        assertEquals(Route.OfflineStart(), app.route.value)

        return app to app.offlineStart.value!!
    }

    @Test
    fun `FR-LOG-02 a device that was signed in remembers whose it was, and nothing else about them`() = screensTest {
        val me = givenSomebodyIsSignedIn(member(displayName = "Anna Example"))
        val app = app()

        app.start().join()

        assertEquals(Route.Home, app.route.value)
        assertEquals(me.id, lastAccount.userId)
        assertTrue(lastAccount.written.all { it == me.id }, "${lastAccount.written}")
    }

    @Test
    fun `FR-LOG-02 without a connection and without a remembered account the app only says so, as before`() = screensTest {
        givenNoConnection()
        val app = app()

        app.start().join()

        assertEquals(Route.CannotStart(text(StringKey.ProblemNoConnection)), app.route.value)
        assertNull(app.offlineStart.value)
    }

    @Test
    fun `FR-LOG-02 with a remembered account it offers to log, and shows nothing that is stored`() = screensTest {
        val me = member(displayName = "Anna Example")
        // Two logs were waiting from before.
        logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))
        logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))

        val (app, offline) = offline(me)

        // Not even the product the account logged last (it says what somebody smokes): the first product is offered,
        // and the others can be chosen. No name, no count of today, no number of logs waiting from before, no Undo.
        assertEquals(OfflineStartState(), offline.state.value)
        assertEquals(ProductType.entries, offline.state.value.products)
        assertNull(app.account.value)
    }

    @Test
    fun `FR-LOG-02 a log made there waits on the device, is counted for this visit only, and can be undone`() = screensTest {
        val me = member()
        logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))
        val (_, offline) = offline(me)

        offline.log().join()

        assertEquals(plural(PluralKey.OfflineLogged, 1), offline.state.value.status)
        assertEquals(2, logbooks.pendingOf(me.id))

        offline.log().join()
        assertEquals(plural(PluralKey.OfflineLogged, 2), offline.state.value.status)

        // Undo takes back the last one of this visit, and never one from before.
        offline.undo().join()
        assertEquals(plural(PluralKey.OfflineLogged, 1), offline.state.value.status)
        offline.undo().join()
        assertFalse(offline.state.value.canUndo)
        assertNull(offline.state.value.status)
        assertEquals(1, logbooks.pendingOf(me.id))
        offline.undo().join()
        assertEquals(1, logbooks.pendingOf(me.id))
    }

    @Test
    fun `FR-LOG-02 another product can be chosen for the log, and nothing remembers the choice`() = screensTest {
        val me = member()
        val (_, offline) = offline(me)

        offline.chooseProduct(ProductType.Vape)
        assertEquals(ProductType.Vape, offline.state.value.product)
        offline.log().join()

        assertEquals(plural(PluralKey.OfflineLogged, 1), offline.state.value.status)
        assertEquals(1, logbooks.pendingOf(me.id))
        // The next start of the app offers the first product again.
        val again = app()
        again.start().join()
        assertEquals(ProductType.Cigarette, again.offlineStart.value!!.state.value.product)
    }

    @Test
    fun `NFR-09 trying again while there is still no connection says so`() = screensTest {
        val (app, _) = offline(member())

        app.tryAgain().join()

        assertEquals(Route.OfflineStart(retrying = false, stillOffline = true), app.route.value)
    }

    @Test
    fun `FR-LOG-02 when the device says the connection is back, the app tries by itself`() = screensTest {
        // Adapted: the browser's `online` event becomes the flow :app feeds from Android's connectivity callback.
        val me = member()
        val (app, _) = offline(me)

        givenSomebodyIsSignedIn(me)
        connectionBack.emit(Unit)

        eventually { app.route.value == Route.Home }
    }

    @Test
    fun `FR-LOG-02 when the connection is back and the session is the same account's, the app opens and the logs wait for it`() = screensTest {
        val me = member()
        val (app, offline) = offline(me)
        offline.log().join()

        givenSomebodyIsSignedIn(me)
        app.tryAgain().join()

        assertEquals(Route.Home, app.route.value)
        assertEquals(me.id, app.account.value?.id)
        assertNull(app.offlineStart.value)
        // Sent by the start screen of the account (slice 2), not by the start of the app.
        assertEquals(1, logbooks.pendingOf(me.id))
    }

    @Test
    fun `NFR-03 when the server says the session is over, the login comes, the device forgets whose it was, and nothing is sent`() = screensTest {
        val me = member()
        val (app, offline) = offline(me)
        offline.log().join()

        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        app.tryAgain().join()

        assertEquals(Route.Login, app.route.value)
        assertNull(lastAccount.userId)
        // The log is not lost: it waits for that account's next login on this device.
        assertEquals(1, logbooks.pendingOf(me.id))
    }

    @Test
    fun `NFR-03 when the session turns out to be somebody else's, their app opens and the logs are not sent as theirs`() = screensTest {
        val me = member()
        val (app, offline) = offline(me)
        offline.log().join()

        givenAnAccount(member(id = bob, displayName = "Bob"))
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(bob), "refresh-2") }
        app.tryAgain().join()

        assertEquals(Route.Home, app.route.value)
        assertEquals(bob, app.account.value?.id)
        assertEquals(bob, lastAccount.userId)
        assertEquals(1, logbooks.pendingOf(me.id))
        assertEquals(0, logbooks.pendingOf(bob))
    }

    @Test
    fun `NFR-03 logging out makes the device forget whose it was`() = screensTest {
        val me = givenSomebodyIsSignedIn()
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()
        app.start().join()
        assertEquals(me.id, lastAccount.userId)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertNull(lastAccount.userId)
    }

    @Test
    fun `NFR-03 while a logout is still owed to the server, nothing can be logged without a connection`() = screensTest {
        // Should the two ever be there together: the logout wins. The refresh is never asked (no handler).
        lastAccount.userId = member().id
        tokens.token = "refresh-1"
        flags.owed = true
        server.on("POST", "/auth/logout") { networkError() }
        val app = app()

        app.start().join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.offlineStart.value)
    }

    @Test
    fun `FR-ACC-09 in the language of the device - the account's is not known without a connection`() = screensTest {
        // Adapted: the German words are checked by the strings tests; here, that the app names no language.
        val (app, _) = offline(member(locale = Language.De))

        assertNull(app.language.value)
    }
}
