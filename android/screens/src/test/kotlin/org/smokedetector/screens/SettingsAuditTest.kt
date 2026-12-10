package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.ForgettingShownBadges
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.MemoryShownBadges
import org.smokedetector.screens.testing.appOver
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsJson
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.whereHeld

// What the audit of the settings screen found (3 December 2026), ported from web/src/app/settings.audit.test.tsx: one
// test for each, in the same order.
//
// Adapted: "the switch is read out with what switching it off does" is the description the UI gives the switch, from
// [StringKey.SettingsPrivacyFeedHint] (a hand check); here its words. "Nothing of the export is written to the device's
// storage or to the console": nothing of it is in the state once handed over, in any printed state, or in anything the
// device keeps; the share sheet's side is the UI's (a cache file deleted afterwards, android/README.md). "Logging out
// from the dashboard leaves no key of the account": what the app keeps per account is forgotten (`AccountDeviceData`),
// here with the badges shown of slice 4.

class SettingsAuditTest {
    @Test
    fun `FR-GAME-09 once a choice is made, nothing asks for a choice any more`() = screensTest {
        val app = signedIn()
        server.givenSettings(settingsJson("friends_of_friends", true))
        val privacy = settingsOf(app).privacy
        privacy.save().join()
        assertEquals(text(StringKey.SettingsPrivacyChoose), privacy.state.value.message)

        privacy.chooseSharing(MilestoneSharing.Private)

        assertNull(privacy.state.value.message)
        assertNull(privacy.state.value.unknownNote)
        assertEquals(MilestoneSharing.Private, privacy.state.value.sharing)
    }

    @Test
    fun `NFR-09 the switch for the friends' feed is read out with what switching it off does`() = screensTest {
        val app = signedIn()
        server.givenSettings()
        settingsOf(app)

        assertTrue(say(text(StringKey.SettingsPrivacyFeedHint))!!.contains("do not appear in your friends’ feed"))
    }

    @Test
    fun `FR-ACC-09 choices not saved yet in another part are still there after the language was changed`() = screensTest {
        val me = member(locale = Language.En)
        val app = signedIn(me)
        server.givenSettings()
        server.on("PATCH", "/me") { json(meJson(me.copy(locale = Language.De))) }
        val settings = settingsOf(app)
        settings.privacy.chooseSharing(MilestoneSharing.Private)

        settings.profile.chooseLanguage(Language.De)
        settings.profile.save().join()

        assertEquals(Language.De, app.language.value)
        assertEquals(MilestoneSharing.Private, settings.privacy.state.value.sharing)
    }

    // --- the export ---

    @Test
    fun `FR-ACC-07 an export that fails says so, hands over nothing, and can be asked for again`() = screensTest {
        val app = signedIn()
        server.givenSettings()
        var fail = true
        server.on("GET", "/me/export") { if (fail) problem(503, "service_unavailable") else json(parse("""{"account":{}}""")) }
        val data = settingsOf(app).data

        data.download().join()

        assertNotNull(data.state.value.message)
        assertNull(data.state.value.export)
        assertNull(data.state.value.status)

        fail = false
        data.download().join()
        assertNotNull(data.state.value.export)
        data.handedOver()

        assertEquals(text(StringKey.SettingsDataHandedOver), data.state.value.status)
        assertNull(data.state.value.message)
    }

    @Test
    fun `FR-ACC-07 a second click while the export is on its way asks for nothing more`() = screensTest {
        val app = signedIn()
        server.givenSettings()
        val gate = Gate()
        server.on("GET", "/me/export") {
            gate.await()
            json(parse("""{"account":{}}"""))
        }
        val data = settingsOf(app).data

        val first = data.download()
        eventually { server.requests("GET", "/me/export").size == 1 }
        assertTrue(data.state.value.working)
        data.download().join()
        gate.open()
        first.join()

        assertEquals(1, server.requests("GET", "/me/export").size)
        assertNotNull(data.state.value.export)
    }

    @Test
    fun `FR-ACC-07 nothing of the export is written to the device's storage or to the console`() = screensTest {
        val secret = "a-secret-of-the-export"
        val app = signedIn()
        server.givenSettings()
        server.on("GET", "/me/export") { json(parse("""{"logs":[{"note":"$secret"}]}""")) }
        val data = settingsOf(app).data
        val printed = mutableListOf<String>()

        data.download().join()
        printed += data.state.value.toString()
        assertTrue(String(data.state.value.export!!.bytes, Charsets.UTF_8).contains(secret))
        data.handedOver()

        assertEquals(emptyList<String>(), whereHeld(data.state.value, secret))
        assertEquals(emptyList<String>(), printed.filter { it.contains(secret) })
        // What the device keeps: the refresh token, the account last signed in, and what it forgot for an account.
        assertEquals(emptyList<String>(), (tokens.written + listOfNotNull(tokens.token) + lastAccount.written + accountData.forgotten).filter { it.contains(secret) })
    }

    // --- logging out ---

    @Test
    fun `FR-ACC-04 logging out from the dashboard leaves no key of the account in the device's storage`() = screensTest {
        val me = member()
        val shown = MemoryShownBadges()
        shown.remember(me.id, setOf(BadgeKey.FirstCheckIn))
        val forgetting = ForgettingShownBadges(shown)
        val app = signedInTo(appOver(accountData = forgetting), me)
        server.on("POST", "/auth/logout") { noContent() }

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertEquals(listOf(me.id), forgetting.forgotten.toList())
        assertEquals(emptyMap<String, Set<BadgeKey>>(), shown.shown.toMap())
        assertNull(lastAccount.userId)
    }
}
