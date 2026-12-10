package org.smokedetector.screens

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.text

// The registration (HLD §6.2; FR-ACC-01, FR-ACC-02, FR-ACC-03, LEG-03), ported from web/src/app/register.test.tsx, one
// test for each test there and in the same order: the three consents are given to the texts this build of the app
// shows, and each is sent with the version of its text.
//
// Changed in meaning (LEG-03, the contract's note "Consent texts"): when the versions in force are newer than the app's,
// the web page offers to load the page again; an app cannot reload its texts, so it says to update the app and offers
// no button. The UI's part, to check by hand: the password field hides what is typed and has the autofill hint "new
// password" and the hint "At least 10 characters."; the e-mail field has the keyboard for addresses; each checkbox row
// ticks its box and TalkBack reads its text and its error; the focus goes to the first field with a problem.

class RegisterTest {
    private val anna = "anna@example.org"
    private val password = "correct horse battery"
    private val zone = "Europe/Vienna"

    private fun Device.givenTheTextsAreInForce(versions: Map<String, String> = mapOf("age18" to "draft-2", "art9" to "draft-2", "privacy" to "draft-2")) {
        server.on("GET", "/legal/consents") { json(buildJsonObject { versions.forEach { (key, value) -> put(key, value) } }) }
    }

    private val sent get() = json("""{"status":"verification_sent"}""", 202)

    private suspend fun Device.registerScreen(language: Language = Language.En): Pair<AppModel, RegisterModel> {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        app.open(Route.Register)
        val register = RegisterModel(services, app, scope, language, zone)
        register.load().join()

        return app to register
    }

    private fun RegisterModel.fillIn(name: String = "Anna", email: String = anna, password: String = this@RegisterTest.password, consents: Boolean = true) {
        setDisplayName(name)
        setEmail(email)
        setPassword(password)
        if (consents) ConsentKey.entries.forEach { setConsent(it, true) }
    }

    @Test
    fun `FR-ACC-01 registers with name, address, password and the three consents, and says to look into the inbox`() = screensTest {
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") { sent }
        val (app, register) = registerScreen()

        register.fillIn()
        register.submit().join()

        val inbox = register.state.value.inbox
        // Whether or not the address had an account already: the same words (the server's rule).
        assertEquals(text(StringKey.InboxSentTo, anna), inbox?.sentTo)
        // Sending again is not the first thing to do about an empty inbox: it is not on the screen yet.
        assertFalse(inbox!!.nothingArrivedOpen)
        assertEquals(Route.Register, app.route.value)
        val expected = buildJsonObject {
            put("email", anna)
            put("password", password)
            put("displayName", "Anna")
            put("avatar", "avatar-01")
            put("locale", "en")
            put("timeZone", zone)
            putJsonObject("consents") {
                for (key in listOf("age18", "art9", "privacy")) {
                    putJsonObject(key) {
                        put("accepted", true)
                        put("version", "draft-2")
                    }
                }
            }
        }
        assertEquals(listOf(expected), server.requests("POST", "/auth/register").map { it.json })
    }

    @Test
    fun `FR-ACC-02 shows the three consents, each with its text, and none is ticked for the user`() = screensTest {
        givenTheTextsAreInForce()
        val (_, register) = registerScreen()

        val state = register.state.value
        assertEquals(ConsentVersions.Ready, state.versions)
        assertEquals(listOf(ConsentKey.Age18, ConsentKey.Art9, ConsentKey.Privacy), ConsentKey.entries)
        assertEquals(listOf(StringKey.ConsentAge18, StringKey.ConsentArt9, StringKey.ConsentPrivacy), ConsentKey.entries.map { it.text })
        assertEquals(ConsentKey.entries.associateWith { false }, state.consents)
    }

    @Test
    fun `FR-ACC-02 without all three consents nothing is sent, and each missing one says so`() = screensTest {
        givenTheTextsAreInForce()
        val (_, register) = registerScreen()
        register.fillIn(consents = false)
        register.setConsent(ConsentKey.Age18, true)

        register.submit().join()

        assertEquals(setOf(ConsentKey.Art9, ConsentKey.Privacy), register.state.value.missingConsents)
        assertNull(register.state.value.inbox)
        // No request went out: an unexpected one would fail this test.
        assertTrue(server.requests("POST", "/auth/register").isEmpty())

        register.setConsent(ConsentKey.Art9, true)
        assertEquals(setOf(ConsentKey.Privacy), register.state.value.missingConsents)
    }

    @Test
    fun `LEG-03 when the texts in force are newer than the ones of this app, it offers no form but says to update the app`() = screensTest {
        givenTheTextsAreInForce(mapOf("age18" to "draft-2", "art9" to "a-newer-version", "privacy" to "draft-2"))

        val (_, register) = registerScreen()

        assertEquals(ConsentVersions.Outdated, register.state.value.versions)
    }

    @Test
    fun `LEG-03 texts that changed between the look and the registration lead to the same answer`() = screensTest {
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") { invalid("consents.privacy.version" to "outdated_version") }
        val (_, register) = registerScreen()

        register.fillIn()
        register.submit().join()

        assertEquals(ConsentVersions.Outdated, register.state.value.versions)
        assertNull(register.state.value.inbox)
    }

    @Test
    fun `the versions cannot be read - it says so and tries again when asked`() = screensTest {
        server.on("GET", "/legal/consents") { problem(503, "service_unavailable") }
        val (_, register) = registerScreen()

        assertEquals(ConsentVersions.Failed(text(StringKey.ProblemServer)), register.state.value.versions)

        givenTheTextsAreInForce()
        register.load().join()

        assertEquals(ConsentVersions.Ready, register.state.value.versions)
    }

    @Test
    fun `FR-ACC-01 a password under ten characters is said at the field before anything is sent`() = screensTest {
        givenTheTextsAreInForce()
        val (_, register) = registerScreen()

        register.fillIn(password = "too short")
        register.submit().join()

        assertEquals(text(StringKey.CommonPasswordTooShort), register.state.value.passwordError)
        assertTrue(server.requests("POST", "/auth/register").isEmpty())
    }

    @Test
    fun `FR-ACC-01 the length of a password is counted in characters, not in UTF-16 units`() = screensTest {
        // New (the contract counts code points): nine emoji are 18 UTF-16 units and still too short.
        givenTheTextsAreInForce()
        val (_, register) = registerScreen()

        register.fillIn(password = "😀".repeat(9))
        register.submit().join()

        assertEquals(text(StringKey.CommonPasswordTooShort), register.state.value.passwordError)
        assertTrue(server.requests("POST", "/auth/register").isEmpty())
    }

    @Test
    fun `FR-ACC-01 what the server says about each field is shown at that field, in the words of the app`() = screensTest {
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") {
            invalid("displayName" to "too_short", "email" to "invalid_format", "password" to "too_long")
        }
        val (_, register) = registerScreen()

        register.fillIn()
        register.submit().join()

        val state = register.state.value
        assertEquals(text(StringKey.FieldDisplayNameTooShort), state.displayNameError)
        assertEquals(text(StringKey.FieldEmailInvalidFormat), state.emailError)
        assertEquals(text(StringKey.FieldPasswordTooLong), state.passwordError)
        assertFalse(state.toString().contains("The server says"))
        // What was typed stays.
        assertEquals("Anna", state.displayName)
    }

    @Test
    fun `FR-ACC-01 too many registrations say how long to wait`() = screensTest {
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") { problemRetryAfter(429, "rate_limited", "90") }
        val (_, register) = registerScreen()

        register.fillIn()
        register.submit().join()

        assertEquals(plural(PluralKey.ProblemRateLimited, 2), register.state.value.message)
    }

    @Test
    fun `FR-ACC-03 from the inbox screen the link can be asked for again`() = screensTest {
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") { sent }
        server.on("POST", "/auth/resend-verification") { sent }
        val (_, register) = registerScreen()
        register.fillIn()
        register.submit().join()

        // What it costs is said behind "Nothing arrived?" (static words of the UI), before it is done.
        register.toggleNothingArrived()
        assertTrue(register.state.value.inbox!!.nothingArrivedOpen)
        register.resend().join()

        assertTrue(register.state.value.inbox!!.resent)
        assertEquals(listOf(parse("""{"email":"$anna"}""")), server.requests("POST", "/auth/resend-verification").map { it.json })
    }

    @Test
    fun `FR-I18N-01 registers in the language the app speaks`() = screensTest {
        // Adapted: the language is the device's, given to the model; the German labels are the UI's.
        givenTheTextsAreInForce()
        server.on("POST", "/auth/register") { sent }
        val (_, register) = registerScreen(Language.De)

        register.fillIn()
        register.submit().join()

        assertTrue(register.state.value.inbox != null)
        val body = server.requests("POST", "/auth/register").single().json as JsonObject
        assertEquals(JsonPrimitive("de"), body["locale"])
    }

    @Test
    fun `leads to the login for somebody who has an account`() = screensTest {
        givenTheTextsAreInForce()
        val (app, register) = registerScreen()

        register.haveAccount()

        assertEquals(Route.Login, app.route.value)
    }
}
