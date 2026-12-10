package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.fullMeJson
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.html
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text

// What the final audit of slice 4 (the built settings, 2026-12-10) found: J3 to J6. The order of events is decided by
// holding an answer of the fake server and releasing it, never by sleeping.
//
// J6 (decided now): the export is SAVED to a place the user picks (the system's "save as" picker), not shared from a
// cache file. The model's part: `handedOver()` only once the UI reports the file was written; a picker that was cancelled
// or a write that failed (`handOverFailed()`, which exists) keeps the export ready to try again without a second
// download, and says nothing that is not so.

class SettingsFourthAuditTest {
    // --- J3. A save whose screen closed before the answer still reaches the app ---

    @Test
    fun `FR-ACC-09 a profile the server took after its screen was closed still changes the app`() = screensTest {
        val me = member(locale = Language.En)
        val app = signedIn(me)
        server.givenSettings()
        val answer = Gate()
        server.on("PATCH", "/me") {
            answer.await()
            json(meJson(me.copy(locale = Language.De)))
        }
        val settings = settingsOf(app)
        settings.profile.chooseLanguage(Language.De)

        val saving = settings.profile.save()
        eventually { server.requests("PATCH", "/me").size == 1 }
        // The user pressed back before the answer.
        settings.close()
        answer.open()
        saving.join()

        eventually { app.language.value == Language.De }
        assertEquals(Language.De, app.account.value?.locale)
        // Nothing is shown on the closed screen.
        assertNull(settings.profile.state.value.status)
    }

    @Test
    fun `FR-PLAN-01 a plan the server took after its screen was closed is the account's plan`() = screensTest {
        val me = member()
        val app = signedIn(me)
        server.givenSettings()
        val answer = Gate()
        server.on("PUT", "/me/plan") {
            answer.await()
            json(fullMeJson(me.copy(plan = me.plan!!.copy(taperSpeed = TaperSpeed.Fast))))
        }
        val settings = settingsOf(app)
        settings.plan.choosePace(TaperSpeed.Fast)

        val saving = settings.plan.save()
        eventually { server.requests("PUT", "/me/plan").size == 1 }
        settings.close()
        answer.open()
        saving.join()

        eventually { app.account.value?.plan?.taperSpeed == TaperSpeed.Fast }
        assertNull(settings.plan.state.value.status)
    }

    // --- J4. A form follows what it has not edited, and keeps what it has ---

    @Test
    fun `FR-PLAN-01 unsaved edits of the plan stay when a profile save brings a plan whose derived numbers moved`() = screensTest {
        val me = member()
        val app = signedIn(me)
        server.givenSettings()
        val plan = me.plan!!
        // Same goal, target, pace and product: only the baseline, the limit and the day a change counts from moved.
        server.on("PATCH", "/me") { json(fullMeJson(me.copy(displayName = "Kim B.", plan = plan.copy(baseline = 6.9, dailyLimit = 4, pendingFrom = "2026-12-09")))) }
        val settings = settingsOf(app)
        settings.plan.typeTarget("3")
        settings.plan.choosePace(TaperSpeed.Fast)

        settings.profile.typeName("Kim B.")
        settings.profile.save().join()

        assertEquals(text(StringKey.SettingsProfileSaved), settings.profile.state.value.status)
        assertEquals("3", settings.plan.state.value.target)
        assertEquals(TaperSpeed.Fast, settings.plan.state.value.taperSpeed)
    }

    @Test
    fun `FR-ACC-09 a name changed elsewhere that a plan save brought is not sent back by a later profile save`() = screensTest {
        val me = member(displayName = "Kim")
        val app = signedIn(me)
        server.givenSettings()
        val renamed = me.copy(displayName = "Kim B.")
        server.on("PUT", "/me/plan") { json(fullMeJson(renamed.copy(plan = me.plan!!.copy(taperSpeed = TaperSpeed.Fast)))) }
        server.on("PATCH", "/me") { json(fullMeJson(renamed.copy(avatar = "avatar-07", plan = me.plan!!.copy(taperSpeed = TaperSpeed.Fast)))) }
        val settings = settingsOf(app)
        settings.plan.choosePace(TaperSpeed.Fast)
        settings.plan.save().join()
        assertEquals("Kim B.", app.account.value?.displayName)

        settings.profile.chooseAvatar("avatar-07")
        settings.profile.save().join()

        assertEquals(listOf(parse("""{"avatar":"avatar-07"}""")), server.requests("PATCH", "/me").map { it.json })
    }

    // --- J5. The export is the bytes the server sent ---

    @Test
    fun `FR-ACC-07 the export is handed over as the very bytes the server sent`() = screensTest {
        val body = "{ \"b\" : 1.0,\"a\":1e3,\n  \"s\":\"\\u00e9\\n\\\"x\\\"\" , \"n\":[ 0.50 ,-0E1] }"
        val app = signedIn()
        server.givenSettings()
        server.on("GET", "/me/export") { json(body) }
        val data = settingsOf(app).data

        data.download().join()

        assertArrayEquals(body.toByteArray(Charsets.UTF_8), data.state.value.export!!.bytes)
    }

    @Test
    fun `FR-ACC-07 an answer that is not JSON at all is no export`() = screensTest {
        val app = signedIn()
        server.givenSettings()
        server.on("GET", "/me/export") { html("<html><body>Log in to the hotel Wi-Fi</body></html>", 200) }
        val data = settingsOf(app).data

        data.download().join()

        assertNull(data.state.value.export)
        assertNotNull(data.state.value.message)
        assertNull(data.state.value.status)
    }

    // --- J6. The export is saved where the user picks; a cancelled picker keeps it ---

    @Test
    fun `FR-ACC-07 a picker that was cancelled keeps the export ready to save again, without a second download and without a false word`() = screensTest {
        val app = signedIn()
        server.givenSettings()
        server.on("GET", "/me/export") { json(parse("""{"account":{}}""")) }
        val data = settingsOf(app).data
        data.download().join()
        // Ready, and nothing claims it was saved before the UI says so.
        assertNotNull(data.state.value.export)
        assertNull(data.state.value.status)

        data.handOverFailed()

        assertNotNull(data.state.value.export)
        assertNull(data.state.value.status)
        assertNotEquals(text(StringKey.SettingsDataHandedOver), data.state.value.message)

        data.handedOver()

        assertNull(data.state.value.export)
        assertEquals(text(StringKey.SettingsDataHandedOver), data.state.value.status)
        assertEquals(1, server.requests("GET", "/me/export").size)
    }
}
