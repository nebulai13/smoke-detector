package org.smokedetector.screens

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.ErasableLogbooks
import org.smokedetector.screens.testing.ForgettingShownBadges
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.MemoryShownBadges
import org.smokedetector.screens.testing.appOver
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.html
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor
import okhttp3.mockwebserver.MockResponse

// Deleting the account (SRS FR-ACC-08, NFR-03, NFR-06; HLD §6.2 "Deleting the account"), ported from
// web/src/app/delete-account.test.tsx: one test for each test there (an `it.each` is one parameterized test), in the
// same order, on `DeleteAccountModel` with the fake server. After the password is typed again, the server deletes
// everything at once and ends every session; the device then forgets the session without asking the server for a
// logout (`Session.end()`), and erases what it kept for the account.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - The field "is a password field" and autofill "current-password" are the UI's (hand checks).
// - "A word about it on the login screen" is `AppModel.deletedNote` in the account's language (the UI puts it into a
//   region that was on the screen before: "NFR-09: the word … comes into a region that was there before it" is the UI's,
//   dropped here, in the hand checks).
// - "Its keys and its waiting logs" (localStorage and IndexedDB): what `AccountDeviceData.forget` forgets (here the
//   badges shown) and the logbook ERASED for good (`Logbooks.erase`, the database files deleted).
// - "Somebody else signed in in another tab": a phone has no tabs; the session's token becomes another account's while
//   the deletion is on its way (a renewal answers with Bob's token), which is what the guard is for.
// - "No answer … Load the page again": the app's words say to open the app again (app-only key).
// - Dropped: "NFR-03: a logbook that another tab holds open is let go and removed all the same": no tabs; that the
//   dashboard's open logbook is closed before its files go is :app's `erase` (its KDoc), a hand check.

class DeleteAccountTest {
    private class Screen(val app: AppModel, val model: DeleteAccountModel, val logbooks: ErasableLogbooks, val shown: MemoryShownBadges, val me: Me) {
        val state: DeleteState get() = model.state.value
    }

    private suspend fun Device.open(me: Me = member()): Screen {
        val logbooks = ErasableLogbooks { services }
        val shown = MemoryShownBadges()
        val app = signedInTo(appOver(logbooks = logbooks, accountData = ForgettingShownBadges(shown)), me)
        server.givenSettings()
        server.on("POST", "/auth/logout") { noContent() }

        return Screen(app, settingsOf(app).delete, logbooks, shown, me)
    }

    /** `DELETE /me` answers with [answer]; what it was asked is in the server's requests. */
    private fun Device.givenDeletionAnswers(answer: () -> MockResponse) = server.on("DELETE", "/me") { answer() }

    private fun Device.deletions() = server.requests("DELETE", "/me")

    private fun Screen.fillIn(password: String = "correct horse battery") {
        model.typePassword(password)
        model.confirm(true)
    }

    @Test
    fun `FR-ACC-08 the settings say what deleting means before anything can be sent`() = screensTest {
        givenDeletionAnswers { noContent() }
        val screen = open()

        assertTrue(say(text(StringKey.SettingsDeleteAbout))!!.contains("everything stored about you is deleted at once and cannot be restored"))
        assertTrue(say(text(StringKey.SettingsDeleteAbout))!!.contains("Running duels end"))

        // Without the password and without the tick nothing is sent, and the screen says what is missing.
        screen.model.delete().join()
        assertEquals(text(StringKey.SettingsDeletePasswordRequired), screen.state.passwordError)
        assertEquals("Enter your password.", say(screen.state.passwordError))
        assertEquals(text(StringKey.SettingsDeleteConfirmRequired), screen.state.confirmError)
        assertEquals("Tick the box to confirm.", say(screen.state.confirmError))

        screen.model.typePassword("correct horse battery")
        screen.model.delete().join()
        assertNull(screen.state.passwordError)
        assertEquals(text(StringKey.SettingsDeleteConfirmRequired), screen.state.confirmError)
        assertEquals(0, deletions().size)
    }

    @Test
    fun `FR-ACC-08 with the password and the tick the account is deleted, and the app is at the login with a word about it`() = screensTest {
        givenDeletionAnswers { noContent() }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(Route.Login, screen.app.route.value)
        assertEquals(TextIn(text(StringKey.SettingsDeleteDone), Language.En), screen.app.deletedNote.value)
        assertEquals("Your account and everything stored about you is deleted.", say(screen.app.deletedNote.value!!.text))
        // The password as typed, with the access token of the session.
        val asked = deletions().single()
        assertEquals("correct horse battery", asked.json!!.jsonObject["password"]!!.jsonPrimitive.content)
        assertEquals("Bearer ${tokenFor(screen.me.id)}", asked.header("Authorization"))
        // The server has ended every session already: no logout is sent, none is owed, and no new token is asked for.
        assertEquals(0, server.requests("POST", "/auth/logout").size)
        assertFalse(flags.owed)
        assertEquals(1, server.requests("POST", "/auth/refresh").size)
        assertEquals(SessionStatus.SignedOut, services.session.status())
        assertNull(services.session.accessToken())
        assertNull(tokens.token)
    }

    @Test
    fun `FR-ACC-08, NFR-03 what the device kept for the account is removed - its keys and its waiting logs`() = screensTest {
        givenDeletionAnswers { noContent() }
        server.on("POST", "/logs/sync") { networkError() }
        val screen = open()
        screen.shown.remember(screen.me.id, setOf(BadgeKey.FirstCheckIn))
        // A log of the account waits on this device, as logging offline leaves it.
        screen.logbooks.logbookFor(screen.me.id).log(LogInput(ProductType.Cigarette))
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(Route.Login, screen.app.route.value)
        assertEquals(listOf(screen.me.id), screen.logbooks.erased.toList())
        assertFalse(screen.logbooks.holds(screen.me.id))
        assertEquals(emptyMap<String, Set<BadgeKey>>(), screen.shown.shown.toMap())
        assertNull(lastAccount.userId)
    }

    @Test
    fun `FR-ACC-08 a wrong password deletes nothing and says so - the user stays signed in`() = screensTest {
        givenDeletionAnswers { problem(401, "invalid_credentials") }
        val screen = open()
        screen.fillIn("not my password")

        screen.model.delete().join()

        assertEquals(text(StringKey.SettingsDeleteWrongPassword), screen.state.message)
        assertEquals("That is not your password. Nothing was deleted.", say(screen.state.message))
        // A wrong password is no expired session: no new token is asked for, and the request is not sent again.
        assertEquals(1, deletions().size)
        assertEquals(1, server.requests("POST", "/auth/refresh").size)
        assertEquals(0, server.requests("POST", "/auth/logout").size)
        assertEquals(SessionStatus.SignedIn, services.session.status())
        assertEquals(Route.Home, screen.app.route.value)
        // The field is empty again for the next try, and the tick stays.
        assertEquals("", screen.state.password)
        assertTrue(screen.state.confirmed)
        assertEquals(emptyList<String>(), screen.logbooks.erased.toList())
    }

    @ParameterizedTest(name = "FR-ACC-08 too many attempts: the screen says how long the server asks to wait ({0} s), and that nothing was deleted")
    @CsvSource("900, 15, Too many attempts. Nothing was deleted. Try again in 15 minutes.", "120, 2, Too many attempts. Nothing was deleted. Try again in 2 minutes.")
    fun `FR-ACC-08 too many attempts - the screen says how long the server asks to wait, and that nothing was deleted`(seconds: Int, minutes: Int, words: String) = screensTest {
        // An audit of 2026-12-09: the wait was a fixed "quarter of an hour", whatever the server said.
        givenDeletionAnswers { problemRetryAfter(429, "rate_limited", seconds.toString()) }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(plural(PluralKey.SettingsDeleteTooMany, minutes), screen.state.message)
        assertEquals(words, say(screen.state.message))
        assertEquals(SessionStatus.SignedIn, services.session.status())
        // The password does not stay in the field after any answer.
        assertEquals("", screen.state.password)
    }

    @Test
    fun `FR-ACC-08 without an answer the screen does not claim either way`() = screensTest {
        givenDeletionAnswers { networkError() }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(text(StringKey.SettingsDeleteNoAnswer), screen.state.message)
        assertEquals("No answer from the server. Your account may or may not be deleted. Close the app and open it again to find out.", say(screen.state.message))
        // Nothing is forgotten on a guess.
        assertEquals(SessionStatus.SignedIn, services.session.status())
        assertEquals(emptyList<String>(), screen.logbooks.erased.toList())
        assertEquals("", screen.state.password)
    }

    @ParameterizedTest(name = "FR-ACC-08 an answer {0} of something between the app and the server does not claim either way")
    @ValueSource(ints = [502, 503, 504])
    fun `FR-ACC-08 an answer of something between the app and the server does not claim either way`(status: Int) = screensTest {
        // An audit of 2026-12-09: a proxy that gave up waiting says nothing about what the server did meanwhile.
        givenDeletionAnswers { html("<html><body>Gateway</body></html>", status) }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(text(StringKey.SettingsDeleteNoAnswer), screen.state.message)
        assertEquals(SessionStatus.SignedIn, services.session.status())
    }

    @Test
    fun `FR-ACC-08 a 500 that is not the server's own word does not claim either way`() = screensTest {
        givenDeletionAnswers { html("<html><body>Error</body></html>", 500) }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(text(StringKey.SettingsDeleteNoAnswer), screen.state.message)
    }

    @Test
    fun `FR-ACC-08 an error of the server says that nothing was deleted`() = screensTest {
        givenDeletionAnswers { problem(500, "internal_error") }
        val screen = open()
        screen.fillIn()

        screen.model.delete().join()

        assertEquals(text(StringKey.SettingsDeleteServerFailed), screen.state.message)
        assertEquals("The server could not delete the account. Nothing was deleted. Try again later.", say(screen.state.message))
    }

    @Test
    fun `FR-ACC-08 a second click while the deletion is on its way sends nothing more`() = screensTest {
        val gate = Gate()
        givenDeletionAnswers {
            gate.await()
            noContent()
        }
        val screen = open()
        screen.fillIn()

        val first = screen.model.delete()
        eventually { deletions().size == 1 }
        assertTrue(screen.state.working)
        screen.model.delete().join()
        gate.open()
        first.join()

        assertEquals(Route.Login, screen.app.route.value)
        assertEquals(1, deletions().size)
    }

    @Test
    fun `FR-ACC-08 the password is not kept anywhere on the device`() = screensTest {
        val password = "a-password-nobody-should-find"
        givenDeletionAnswers { problem(401, "invalid_credentials") }
        val screen = open()
        screen.fillIn(password)
        val printed = mutableListOf(screen.state.toString(), screen.app.account.value.toString())

        screen.model.delete().join()
        printed += screen.state.toString()

        assertEquals(emptyList<String>(), printed.filter { it.contains(password) })
        assertEquals("", screen.state.password)
        assertEquals(emptyList<String>(), (tokens.written + listOfNotNull(tokens.token) + lastAccount.written).filter { it.contains(password) })
    }

    @Test
    fun `FR-ACC-08 when somebody else signed in meanwhile, the answer does not end their session`() = screensTest {
        // An audit of 2026-12-09 (the web: another tab). While the deletion is on its way, the session's token becomes
        // Bob's: the answer must not end his session, nor leave a word about her deletion for him.
        val bob = "0193a000-0000-7000-8000-00000000b0b0"
        val gate = Gate()
        givenDeletionAnswers {
            gate.await()
            noContent()
        }
        val screen = open()
        screen.fillIn()
        val deleting = screen.model.delete()
        eventually { deletions().size == 1 }
        assertEquals("Bearer ${tokenFor(screen.me.id)}", deletions().single().header("Authorization"))

        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(bob), "refresh-3") }
        services.session.refresh()
        gate.open()
        deleting.join()

        // Her account is deleted and what the device kept for her is gone. His session is his.
        assertEquals(listOf(screen.me.id), screen.logbooks.erased.toList())
        assertEquals(emptyMap<String, Set<BadgeKey>>(), screen.shown.shown.toMap())
        assertEquals(SessionStatus.SignedIn, services.session.status())
        assertEquals(bob, services.session.userId())
        assertEquals(tokenFor(bob), services.session.accessToken())
        assertNull(screen.app.deletedNote.value)
    }

    @Test
    fun `FR-ACC-09 in German`() = screensTest {
        givenDeletionAnswers { noContent() }
        val screen = open(member(locale = Language.De))

        screen.model.delete().join()
        assertEquals("Gib dein Passwort ein.", say(screen.state.passwordError, "de"))
        assertEquals("Setze das Häkchen zur Bestätigung.", say(screen.state.confirmError, "de"))
        assertEquals("Mein Konto löschen", say(text(StringKey.SettingsDeleteSubmit), "de"))

        screen.fillIn()
        screen.model.delete().join()

        // The login speaks the device's language again: the account's language is gone with the account. The word about
        // the deletion is still in the language it was asked in.
        assertEquals(Route.Login, screen.app.route.value)
        assertNull(screen.app.language.value)
        assertEquals(TextIn(text(StringKey.SettingsDeleteDone), Language.De), screen.app.deletedNote.value)
        assertEquals("Dein Konto und alles, was über dich gespeichert war, ist gelöscht.", say(screen.app.deletedNote.value!!.text, "de"))
    }
}
