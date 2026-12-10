package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor

// The start of the app (HLD §6.2 "The shell"; NFR-05), ported from web/src/app/start.test.tsx, one test for each test
// there and in the same order. Who is signed in is found out before any screen is shown, and a screen that needs a
// user is shown to a user only.
//
// The web's addresses become Route values; "the home screen" is Route.Home (the dashboard comes with slice 2).
// Dropped: "an address that does not exist says so and leads back" (an app has no addresses, and it opens no links
// yet). For the UI, to check by hand: "Loading…" is announced by TalkBack.

class StartTest {
    @Test
    fun `NFR-05 shows that it is loading until it knows whether somebody is signed in`() = screensTest {
        val me = givenSomebodyIsSignedIn()
        val answer = Gate()
        server.on("POST", "/auth/refresh") {
            answer.await()
            sessionAnswer(tokenFor(me.id), "refresh-2")
        }
        val app = app()

        val started = app.start()
        eventually { server.requests("POST", "/auth/refresh").isNotEmpty() }

        assertEquals(Route.Loading, app.route.value)
        answer.open()
        started.join()
        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `FR-ACC-04 sends somebody who is not signed in to the login`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()

        app.start().join()

        assertEquals(Route.Login, app.route.value)
    }

    @Test
    fun `FR-ACC-04 shows the home screen to somebody who is signed in, also at the login and the registration`() = screensTest {
        // Adapted: the web opens the addresses /, /login and /register; here the routes are opened once signed in.
        givenSomebodyIsSignedIn()
        val app = app()
        app.start().join()
        assertEquals(Route.Home, app.route.value)

        for (route in listOf(Route.Login, Route.Register, Route.ForgotPassword)) {
            app.open(route)

            assertEquals(Route.Home, app.route.value, "$route")
        }
    }

    @Test
    fun `FR-ACC-04 logging out ends the session on the server and leads to the login`() = screensTest {
        givenSomebodyIsSignedIn()
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()
        app.start().join()

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertEquals(1, server.requests("POST", "/auth/logout").size)
        assertEquals(SessionStatus.SignedOut, services.session.status())
    }

    @Test
    fun `FR-ACC-04 a session that ends while the app is open leads to the login`() = screensTest {
        givenSomebodyIsSignedIn()
        val app = app()
        app.start().join()
        assertEquals(Route.Home, app.route.value)

        // The refresh token was revoked on another device: the next renewal is refused (the contract's
        // `invalid_refresh_token`; the web test answers `unauthorized`, which the native core keeps the token for).
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        services.session.refresh()

        eventually { app.route.value == Route.Login }
    }

    @Test
    fun `without a connection at the start it says so and tries again when asked`() = screensTest {
        givenNoConnection()
        val app = app()

        app.start().join()

        assertEquals(Route.CannotStart(text(StringKey.ProblemNoConnection)), app.route.value)

        givenSomebodyIsSignedIn()
        app.tryAgain().join()

        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `FR-I18N-01 signed out, the app speaks the language of the device`() = screensTest {
        // Adapted from the two FR-I18N-01 tests of the web ("speaks German when German is asked for", "says English to
        // the browser"): before an account is known the system picks values or values-de; the model names no language.
        // To check by hand: a phone set to German shows "Anmelden", "E-Mail-Adresse", "Passwort".
        givenNobodyIsSignedIn()
        val app = app()

        app.start().join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.language.value)
    }

    @Test
    fun `the back button goes back through the screens for guests and then leaves the app`() = screensTest {
        // New: the web leaves this to the browser's history.
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.Register)
        assertEquals(Route.Register, app.route.value)

        assertEquals(true, app.back())
        assertEquals(Route.Login, app.route.value)
        assertEquals(false, app.back())
        assertEquals(Route.Login, app.route.value)
    }

    @Test
    fun `nobody signed in is never led to the screens of an account`() = screensTest {
        // New: the guard of the web's routes for the signed-out side, as a Route.
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        for (route in listOf(Route.Home, Route.Onboarding)) {
            app.open(route)

            assertEquals(Route.Login, app.route.value, "$route")
        }
        // Nothing was asked of the server: no account to load.
        assertEquals(emptyList<Any>(), server.received.toList())
    }
}

