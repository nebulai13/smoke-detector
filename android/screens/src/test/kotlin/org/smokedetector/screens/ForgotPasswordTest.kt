package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest

// Asking for a password reset (HLD §6.2; FR-ACC-05), ported from the first part of web/src/app/password.test.tsx
// ("asking for a password reset"), in the same order.
//
// Dropped: the second part, "the page behind the reset link" (11 tests: setting the password with the token, a session
// ended by the reset, the checks of the new password, dead and mangled links, a link without a token, the token out of
// the address bar, and its focus test). The app handles no mail links in this step: the link of the mail opens the web
// page, where the new password is set (android/README.md). Dropped as the UI's: "NFR-09: after asking for the link, the
// focus is on the heading" (to check by hand).

class ForgotPasswordTest {
    private val anna = "anna@example.org"

    private suspend fun Device.forgotScreen(): Pair<AppModel, ForgotPasswordModel> {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        app.open(Route.ForgotPassword)

        return app to ForgotPasswordModel(services, app, scope)
    }

    @Test
    fun `FR-ACC-05 asks for the link and answers the same whether or not the address has an account`() = screensTest {
        server.on("POST", "/auth/password-reset/request") { json("""{"status":"reset_requested"}""", 202) }
        val (app, forgot) = forgotScreen()

        forgot.setEmail(anna)
        forgot.submit().join()

        // Not "we have sent": the mail is queued, and for an address without an account there is none.
        assertTrue(forgot.state.value.sent)
        assertEquals(listOf(parse("""{"email":"$anna"}""")), server.requests("POST", "/auth/password-reset/request").map { it.json })

        // Asking again is offered all the same, behind "Nothing arrived?", and the address is still there.
        forgot.toggleNothingArrived()
        assertTrue(forgot.state.value.nothingArrivedOpen)
        forgot.askAgain()
        assertFalse(forgot.state.value.sent)
        assertEquals(anna, forgot.state.value.email)

        forgot.backToLogin()
        assertEquals(Route.Login, app.route.value)
    }

    @Test
    fun `FR-ACC-05 too many requests say how long to wait`() = screensTest {
        server.on("POST", "/auth/password-reset/request") { problemRetryAfter(429, "rate_limited", "3600") }
        val (_, forgot) = forgotScreen()

        forgot.setEmail(anna)
        forgot.submit().join()

        assertEquals(plural(PluralKey.ProblemRateLimited, 60), forgot.state.value.message)
        assertFalse(forgot.state.value.sent)
    }

    @Test
    fun `FR-ACC-03 behind Nothing arrived the confirmation link can be asked for instead`() = screensTest {
        // New: the web screen has this (a registration that is not confirmed gets no reset mail), its tests do not.
        server.on("POST", "/auth/password-reset/request") { json("""{"status":"reset_requested"}""", 202) }
        server.on("POST", "/auth/resend-verification") { json("""{"status":"verification_sent"}""", 202) }
        val (_, forgot) = forgotScreen()
        forgot.setEmail(anna)
        forgot.submit().join()
        forgot.toggleNothingArrived()

        forgot.resendConfirmation().join()

        assertTrue(forgot.state.value.resent)
        assertEquals(listOf(parse("""{"email":"$anna"}""")), server.requests("POST", "/auth/resend-verification").map { it.json })
    }
}
