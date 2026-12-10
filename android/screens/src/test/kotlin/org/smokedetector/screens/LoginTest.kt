package org.smokedetector.screens

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.problemWithDetail
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor

// The login screen (HLD §6.2; FR-ACC-03, FR-ACC-04, NFR-05), ported from web/src/app/login.test.tsx, one test for each
// test there and in the same order.
//
// Dropped, because they are the UI's (to check by hand, android/README.md):
// - "NFR-05: the fields say what they are": keyboard type e-mail, autofill hints username and password, the password
//   hidden, one heading.
// - "NFR-09: each screen has a title of its own and takes the focus to its heading": TalkBack's pane title, and the
//   focus at the heading when the screen opens.
// Adapted: "NFR-09: a problem that belongs to no field is where the screen reader is next": the model's part is that
// the button is usable again (`busy` false) and the alert is set; moving the focus to the alert is the UI's.

class LoginTest {
    private val anna = "anna@example.org"
    private val password = "correct horse battery"

    private suspend fun Device.loginScreen(): Pair<AppModel, LoginModel> {
        givenNobodyIsSignedIn()
        // Whoever gets a session in these tests has an account with a plan and lands at the home screen.
        givenAnAccount()
        val app = app()
        app.start().join()
        assertEquals(Route.Login, app.route.value)

        return app to LoginModel(services, app, scope)
    }

    private fun LoginModel.fillIn(email: String = anna, password: String = this@LoginTest.password) {
        setEmail(email)
        setPassword(password)
    }

    @Test
    fun `FR-ACC-04 logs in with address and password, asks for the refresh token in the body, and shows the home screen`() = screensTest {
        // Adapted: `refreshIn: body` instead of `cookie` (the core's rule for a native app).
        val me = givenAnAccount()
        server.on("POST", "/auth/login") { sessionAnswer(tokenFor(me.id), "refresh-1") }
        val (app, login) = loginScreen()
        givenAnAccount(me)

        login.fillIn()
        login.submit().join()

        eventually { app.route.value == Route.Home }
        val body = server.requests("POST", "/auth/login").single().json as JsonObject
        // The password as it was typed, nothing trimmed.
        assertEquals(JsonPrimitive(anna), body["email"])
        assertEquals(JsonPrimitive(password), body["password"])
        assertEquals(JsonPrimitive("body"), body["refreshIn"])
        assertEquals(SessionStatus.SignedIn, services.session.status())
    }

    @Test
    fun `FR-ACC-04 a login that does not succeed says the same for every reason and offers the confirmation link again`() = screensTest {
        server.on("POST", "/auth/login") { problem(401, "invalid_credentials") }
        val (app, login) = loginScreen()

        login.fillIn()
        login.submit().join()

        // An unknown address, a wrong password, a registration that is not confirmed: one answer (the server's rule).
        val state = login.state.value
        assertEquals(text(StringKey.ProblemInvalidCredentials), state.message)
        assertEquals(Route.Login, app.route.value)
        // What was typed stays, so that a typo can be corrected.
        assertEquals(anna, state.email)
        assertTrue(state.offerResend)
    }

    @Test
    fun `FR-ACC-04 the message of the last try is gone when the next one is stopped at a field`() = screensTest {
        server.on("POST", "/auth/login") { problem(401, "invalid_credentials") }
        val (_, login) = loginScreen()
        login.fillIn()
        login.submit().join()
        assertEquals(text(StringKey.ProblemInvalidCredentials), login.state.value.message)

        login.setPassword("")
        login.submit().join()

        assertEquals(text(StringKey.FieldPasswordRequired), login.state.value.passwordError)
        assertNull(login.state.value.message)
        assertEquals(1, server.requests("POST", "/auth/login").size)
    }

    @Test
    fun `FR-ACC-03 the confirmation link is asked for again for the address that was typed, and the answer tells nothing`() = screensTest {
        server.on("POST", "/auth/login") { problem(401, "invalid_credentials") }
        server.on("POST", "/auth/resend-verification") { json("""{"status":"verification_sent"}""", 202) }
        val (_, login) = loginScreen()
        login.fillIn()
        login.submit().join()

        login.resendLink().join()

        assertTrue(login.state.value.resent)
        assertEquals(listOf(parse("""{"email":"$anna"}""")), server.requests("POST", "/auth/resend-verification").map { it.json })
    }

    @Test
    fun `FR-ACC-04 too many attempts say how long to wait`() = screensTest {
        server.on("POST", "/auth/login") { problemRetryAfter(429, "rate_limited", "540") }
        val (_, login) = loginScreen()

        login.fillIn()
        login.submit().join()

        assertEquals(plural(PluralKey.ProblemRateLimited, 9), login.state.value.message)
        // Up to a quarter of an hour it is this device that guessed too often: nothing else to offer.
        assertFalse(login.state.value.offerReset)
    }

    @Test
    fun `FR-ACC-04 a wait of more than a quarter of an hour means the address is locked for everybody, and the reset is offered`() = screensTest {
        server.on("POST", "/auth/login") { problemRetryAfter(429, "rate_limited", "901") }
        val (app, login) = loginScreen()

        login.fillIn()
        login.submit().join()

        // Somebody guessed from many places. A password reset clears that count (the contract's note).
        assertEquals(text(StringKey.LoginLockedForEverybody, 16), login.state.value.message)
        assertTrue(login.state.value.offerReset)
        login.forgotPassword()
        assertEquals(Route.ForgotPassword, app.route.value)
    }

    @Test
    fun `NFR-09 after a problem that belongs to no field the button can be used again`() = screensTest {
        server.on("POST", "/auth/login") { problem(401, "invalid_credentials") }
        val (_, login) = loginScreen()

        login.fillIn()
        login.submit().join()

        // The UI moves the focus to the alert (the button was disabled while the answer was on its way).
        assertEquals(text(StringKey.ProblemInvalidCredentials), login.state.value.message)
        assertFalse(login.state.value.busy)
    }

    @Test
    fun `a connection that fails says so, and the form can be sent again`() = screensTest {
        var attempts = 0
        val me = givenAnAccount()
        server.on("POST", "/auth/login") {
            attempts += 1
            if (attempts == 1) networkError() else sessionAnswer(tokenFor(me.id), "refresh-1")
        }
        val (app, login) = loginScreen()
        givenAnAccount(me)

        login.fillIn()
        login.submit().join()
        assertEquals(text(StringKey.ProblemNoConnection), login.state.value.message)

        login.submit().join()
        eventually { app.route.value == Route.Home }
    }

    @Test
    fun `a server that is down says so without any detail`() = screensTest {
        server.on("POST", "/auth/login") { problemWithDetail(503, "service_unavailable", "The database cannot be reached.") }
        val (_, login) = loginScreen()

        login.fillIn()
        login.submit().join()

        val message = login.state.value.message
        assertEquals(text(StringKey.ProblemServer), message)
        assertFalse(message.toString().contains("database"))
    }

    @Test
    fun `what the server says about a field is shown at that field, in the words of the app`() = screensTest {
        server.on("POST", "/auth/login") { invalid("email" to "invalid_format") }
        val (_, login) = loginScreen()

        login.fillIn(email = "anna@example")
        login.submit().join()

        // The focus at the field is the UI's.
        assertEquals(text(StringKey.FieldEmailInvalidFormat), login.state.value.emailError)
        // Never the developer's text of the server.
        assertFalse(login.state.value.toString().contains("The server says"))
    }

    @Test
    fun `nothing is sent twice while the answer is on its way`() = screensTest {
        val answer = Gate()
        val me = givenAnAccount()
        server.on("POST", "/auth/login") {
            answer.await()
            sessionAnswer(tokenFor(me.id), "refresh-1")
        }
        val (app, login) = loginScreen()
        givenAnAccount(me)
        login.fillIn()

        val first = login.submit()
        eventually { server.requests("POST", "/auth/login").isNotEmpty() }
        assertTrue(login.state.value.busy)
        login.submit().join()
        answer.open()
        first.join()

        eventually { app.route.value == Route.Home }
        assertEquals(1, server.requests("POST", "/auth/login").size)
    }

    @Test
    fun `leads to the registration`() = screensTest {
        val (app, login) = loginScreen()

        login.createAccount()

        assertEquals(Route.Register, app.route.value)
    }

    @Test
    fun `leads to the password reset`() = screensTest {
        val (app, login) = loginScreen()

        login.forgotPassword()

        assertEquals(Route.ForgotPassword, app.route.value)
    }
}
