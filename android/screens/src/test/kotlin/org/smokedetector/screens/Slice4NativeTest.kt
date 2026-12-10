package org.smokedetector.screens

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.DEVICE_ID
import org.smokedetector.screens.testing.DeviceCalls
import org.smokedetector.screens.testing.ErasableLogbooks
import org.smokedetector.screens.testing.FeedEntryData
import org.smokedetector.screens.testing.MemoryShownBadges
import org.smokedetector.screens.testing.Push
import org.smokedetector.screens.testing.appOver
import org.smokedetector.screens.testing.badgeJson
import org.smokedetector.screens.testing.feedEntry
import org.smokedetector.screens.testing.feedOf
import org.smokedetector.screens.testing.givenFeed
import org.smokedetector.screens.testing.givenProgress
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.logIn
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.ownEntry
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.progressOf
import org.smokedetector.screens.testing.registration
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.whereHeld

// Slice 4: tests only the app has (no web test is their source).
//
// Privacy (HLD §4.10 to §4.13, FR-FRND-03, FR-ACC-07, FR-ACC-08): a model does not even HOLD what may not be shown. Each state is walked
// by reflection (`whereHeld`, over `leavesOf`) and its `toString()` is searched for sentinels: values that occur nowhere
// else in the test (a time in 2031, a user id, a member a later server might add, the bytes of the export, a password).
//
// Notifications on the device: the native counterparts of what the browser does by itself (a question closed without
// an answer, a token FCM renews, a permission taken back in the system's settings), the deletion of the account, and
// where a tapped notification leads (by its type alone, never with an id).

class Slice4NativeTest {
    // --- privacy ---

    @Test
    fun `FR-FRND-03 the feed holds nothing of a friend beyond what it shows - no user id, no time, no member a later server adds`() = screensTest {
        val app = signedIn()
        val extra = mapOf("createdAt" to JsonPrimitive("2031-05-06T07:08:09Z"), "count" to JsonPrimitive(98765))
        server.givenFeed(
            listOf(
                feedEntry(1).copy(extra = extra),
                FeedEntryData(2, type = "duel_won", level = null, opponent = CAROL, extra = extra),
                ownEntry(3).copy(reactions = listOf(BOB to "cheer")),
            ),
        )

        val state = feedOf(app).state.value

        assertEquals(3, state.entries.size)
        for (sentinel in listOf("2031", "98765", BOB.userId, CAROL.userId)) {
            assertEquals(emptyList<String>(), whereHeld(state, sentinel), sentinel)
        }
    }

    @Test
    fun `FR-SOC-02 who reacted is held on the user's own entries only, also when a server sends it on a friend's`() = screensTest {
        val app = signedIn()
        server.givenFeed(listOf(feedEntry(1).copy(reactions = listOf(CAROL to "strong"))))

        val entry = feedOf(app).state.value.entries.single()

        assertEquals(emptyList<ReactedBy>(), entry.reactedBy)
        assertEquals(emptyList<String>(), whereHeld(entry, "Carol"))
    }

    @Test
    fun `FR-GAME-08 a badge is held with its day only, never the time it was stored`() = screensTest {
        val app = signedIn()
        server.givenProgress(listOf(badgeJson("first_check_in", "2026-11-22T10:17:43Z")))

        val state = progressOf(app, MemoryShownBadges()).state.value

        assertEquals(text(StringKey.ProgressScreenEarnedOn, DayMonthAndYear("2026-11-22")), state.badges.badges[0].earned)
        for (sentinel in listOf("10:17", "17:43", "2026-11-22T")) {
            assertEquals(emptyList<String>(), whereHeld(state, sentinel), sentinel)
        }
    }

    @Test
    fun `FR-ACC-07 an export the screen did not hand over is dropped when the screen goes, and is never printed`() = screensTest {
        val secret = "the-logs-of-the-export"
        val app = signedIn()
        server.givenSettings()
        server.on("GET", "/me/export") { json(parse("""{"logs":[{"note":"$secret"}]}""")) }
        val data = settingsOf(app).data

        data.download().join()
        assertEquals(emptyList<String>(), whereHeld(data.state.value, secret).filter { it == "toString()" })
        assertFalse(data.state.value.export.toString().contains(secret))
        data.close()

        assertNull(data.state.value.export)
        assertEquals(emptyList<String>(), whereHeld(data.state.value, secret))
    }

    @Test
    fun `FR-ACC-08 the password of a deletion is never printed, and is gone from the state after the answer`() = screensTest {
        val password = "a-password-nobody-should-find"
        val app = signedIn()
        server.givenSettings()
        server.on("DELETE", "/me") { org.smokedetector.screens.testing.problem(401, "invalid_credentials") }
        val delete = settingsOf(app).delete

        delete.typePassword(password)
        delete.confirm(true)
        assertFalse(delete.state.value.toString().contains(password))
        delete.delete().join()

        assertEquals(emptyList<String>(), whereHeld(delete.state.value, password))
    }

    // --- deleting the account ---

    @Test
    fun `FR-ACC-08 a logbook that cannot be erased stops nothing of the deletion`() = screensTest {
        val logbooks = ErasableLogbooks { services }.apply { eraseFails = true }
        val me = member()
        val app = signedInTo(appOver(logbooks = logbooks), me)
        server.givenSettings()
        server.on("DELETE", "/me") { noContent() }
        val delete = settingsOf(app).delete
        delete.typePassword("correct horse battery")
        delete.confirm(true)

        delete.delete().join()

        assertEquals(listOf(me.id), logbooks.erased.toList())
        assertEquals(listOf(me.id), accountData.forgotten.toList())
        assertEquals(SessionStatus.SignedOut, services.session.status())
        assertEquals(Route.Login, app.route.value)
        assertEquals(TextIn(text(StringKey.SettingsDeleteDone), Language.En), app.deletedNote.value)
    }

    @Test
    fun `FR-ACC-08, FR-NOTIF-01 a deleted account's notifications on this device end without a request`() = screensTest {
        val me = member()
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        val app = appOver(logbooks = ErasableLogbooks { services })
        app.usePush(push.push)
        signedInTo(app, me)
        server.givenSettings()
        server.on("DELETE", "/me") { noContent() }
        val delete = settingsOf(app).delete
        delete.typePassword("correct horse battery")
        delete.confirm(true)

        delete.delete().join()

        // The server deleted the account's devices with it: nothing about devices is asked after the deletion.
        assertEquals(listOf("register"), calls.calls())
        assertEquals(1, push.tokens.deleted.get())
        assertNull(push.memory.owner)
        assertEquals(DEVICE_ID, push.memory.deviceId)
    }

    @Test
    fun `FR-ACC-08 the word about the deletion is gone once somebody signs in, and a new start of the app says nothing`() = screensTest {
        val me = member()
        val app = signedInTo(appOver(logbooks = ErasableLogbooks { services }), me)
        server.givenSettings()
        server.on("DELETE", "/me") { noContent() }
        val delete = settingsOf(app).delete
        delete.typePassword("correct horse battery")
        delete.confirm(true)
        delete.delete().join()
        assertEquals(TextIn(text(StringKey.SettingsDeleteDone), Language.En), app.deletedNote.value)

        val next = givenAnAccount(member())
        logIn(app, next)

        assertNull(app.deletedNote.value)
        assertNull(app().deletedNote.value)
    }

    // --- notifications on the device ---

    @Test
    fun `FR-NOTIF-01 a question closed without an answer turns nothing on, and the button stays`() = screensTest {
        val me = member()
        val push = Push(this).apply { permission.answer = PushPermissionState.CanAsk }
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)
        signedInTo(app, me)
        server.givenSettings()
        val model = settingsOf(app).push

        model.turnOn().join()

        assertEquals(PushStatus.Off, model.state.value.status)
        assertEquals(text(StringKey.PushNotAnswered), model.state.value.message)
        assertEquals(emptyList<String>(), calls.calls())
        assertNull(push.memory.owner)
    }

    @Test
    fun `FR-NOTIF-01 a token FCM renews is registered again for the account that turned notifications on`() = screensTest {
        val me = member()
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)
        signedInTo(app, me)
        assertEquals(listOf("register"), calls.calls())

        push.tokens.token = "fcm-token-2"
        push.push.tokenChanged().join()

        assertEquals(listOf("register" to registration(DEVICE_ID, "fcm-token-1"), "register" to registration(DEVICE_ID, "fcm-token-2")), calls.seen.toList())
    }

    @Test
    fun `LEG-03 a renewed token is registered for nobody who did not turn notifications on`() = screensTest {
        val push = Push(this, PushPermissionState.Granted, DEVICE_ID, null)
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)
        signedInTo(app, member())

        push.tokens.token = "fcm-token-2"
        push.push.tokenChanged().join()

        assertEquals(emptyList<String>(), calls.calls())
    }

    @Test
    fun `FR-NOTIF-01 a permission taken back in the system's settings removes the device at the next start`() = screensTest {
        val me = member()
        val push = Push(this, PushPermissionState.Denied, DEVICE_ID, me.id)
        val calls = DeviceCalls(server)
        val app = app()
        app.usePush(push.push)

        signedInTo(app, me)

        assertEquals(listOf("remove" to org.smokedetector.screens.testing.deviceReference(DEVICE_ID)), calls.seen.toList())
        assertEquals(1, push.tokens.deleted.get())
        assertNull(push.memory.owner)
        assertEquals(0, push.permission.asked.get())
    }

    // --- where a tapped notification leads ---

    @ParameterizedTest(name = "FR-NOTIF-02 a notification of type {0} leads to {1}")
    @CsvSource(
        "check_in_reminder, Home", "streak_at_risk, Home", "nudge, Home", "duel_invitation, Duels", "duel_started, Duels",
        "duel_result, Duels", "league_overtaken, Leagues", "reaction, Feed", "badge_earned, Progress", "constructor, Home",
        "toString, Home", "some_new_type, Home", "'', Home",
    )
    fun `FR-NOTIF-02 a tapped notification leads to the screen of its type`(type: String, screen: String) {
        assertEquals(screen, routeOfPush(type).toString())
    }

    @Test
    fun `FR-NOTIF-02 a notification without a type leads to "Today"`() {
        assertEquals(Route.Home, routeOfPush(null))
    }

    @Test
    fun `FR-NOTIF-02 a tapped notification opens its screen where the menu has it, and the back button leads home`() = screensTest {
        val app = signedIn()

        app.openFromPush("reaction")
        assertEquals(Route.Feed, app.route.value)
        assertEquals(MainTab.More, app.mainTab.value)
        assertTrue(app.back())
        assertEquals(Route.More, app.route.value)
        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)

        app.openFromPush("duel_invitation")
        assertEquals(Route.Duels, app.route.value)
        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)

        app.openFromPush("nudge")
        assertEquals(Route.Home, app.route.value)
        assertFalse(app.back())
    }

    @Test
    fun `FR-NOTIF-02 a tapped notification leads a signed-out user to the login`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.openFromPush("badge_earned")

        assertEquals(Route.Login, app.route.value)
    }

    // --- "More" ---

    @Test
    fun `a screen behind "More" stands above "More" also when it is opened from another entry of the menu`() = screensTest {
        val app = signedIn()
        app.openMain(MainTab.Duels)

        app.open(Route.Settings)

        assertEquals(Route.Settings, app.route.value)
        assertEquals(MainTab.More, app.mainTab.value)
        assertTrue(app.back())
        assertEquals(Route.More, app.route.value)
    }

    @Test
    fun `FR-ACC-09 a saved time zone is the account's from then on`() = screensTest {
        val me = member().copy(timeZone = "Europe/Vienna")
        val app = signedIn(me)
        server.givenSettings()
        server.on("PATCH", "/me") { json(org.smokedetector.screens.testing.meJson(me.copy(timeZone = "Asia/Tokyo"))) }
        app.open(Route.Settings)
        val profile = settingsOf(app).profile

        profile.chooseZone("Asia/Tokyo")
        profile.save().join()

        assertEquals("Asia/Tokyo", app.account.value?.timeZone)
        // Unlike a plan saved in the onboarding, a saved profile leads nowhere: the settings stay.
        assertEquals(Route.Settings, app.route.value)
        assertEquals(me.plan, app.account.value?.plan)
        assertEquals(buildJsonObject { put("timeZone", "Asia/Tokyo") }, server.received.last().json)
    }
}
