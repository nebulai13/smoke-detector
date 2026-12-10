package org.smokedetector.screens

import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.SettingsServer
import org.smokedetector.screens.testing.TestZone
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.notificationsJson
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsJson
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text

// Settings (SRS FR-ACC-07, FR-ACC-09, FR-GAME-09, FR-SOC-01, FR-NOTIF-03; HLD §6.2 "The settings screen"), ported from
// web/src/app/settings.test.tsx: one test for each test there, in the same order, on the models of the regions with the
// fake server. Every region is saved by itself and says what the server answered.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - A region of the page is a model of `SettingsModel`; what the web reads in a field is read in the region's state.
//   Labels, headings and hints are the UI's static words, checked in strings.xml where the web test reads them.
// - "The language changes the app at once": `AppModel.language` (and the account the app holds) after the server took
//   it; the UI applies it (the menu in German is the UI's).
// - The time zones: the device's is `DeviceZone` (the web's `Intl...resolvedOptions().timeZone`), the list the device's
//   zones (the web's `Intl.supportedValuesOf`).
// - A refused field "is invalid and has the focus": the region names the field's words; the focus is the UI's.
// - The export: fetched and HANDED OVER, not downloaded: the model holds the bytes once (`DataState.export`) for the UI
//   to hand to the share sheet, and drops them at `handedOver()`; the status says it was handed over (app-only words).

class SettingsTest {
    private class Screen(val app: AppModel, val model: SettingsModel, val server: SettingsServer, val me: Me) {
        val profile: ProfileState get() = model.profile.state.value
        val privacy: PrivacyState get() = model.privacy.state.value
        val notifications: NotificationSettingsState get() = model.notifications.state.value
        val data: DataState get() = model.data.state.value
    }

    private suspend fun Device.open(
        me: Me = member(),
        settings: JsonObject = settingsJson(),
        notifications: JsonObject = notificationsJson(),
        zone: TestZone = TestZone(),
        prepare: SettingsServer.() -> Unit = {},
    ): Screen {
        val app = signedIn(me)
        val settingsServer = server.givenSettings(settings, notifications).apply(prepare)

        return Screen(app, settingsOf(app, zone), settingsServer, me)
    }

    private fun Device.patches() = server.requests("PATCH", "/me").map { it.json }

    @Test
    fun `the main menu leads to the settings`() = screensTest {
        val app = signedIn()
        server.givenSettings()

        app.openMain(MainTab.More)
        app.more().open(Route.Settings)

        assertEquals(Route.Settings, app.route.value)
        assertEquals("Settings", say(text(StringKey.SettingsTitle)))
    }

    @Test
    fun `FR-ACC-09 nobody who is signed out sees the settings`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.Settings)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.settings(scope, TestZone()) }
    }

    // --- profile ---

    @Test
    fun `FR-ACC-09 the profile shows the account as it is, and the email address as something that cannot be changed here`() = screensTest {
        val screen = open(member(displayName = "Kim").copy(avatar = "avatar-03", email = "kim@example.org", timeZone = "Europe/Vienna"))

        val profile = screen.profile
        assertEquals("Kim", profile.displayName)
        assertEquals((1..12).map { "avatar-" + it.toString().padStart(2, '0') }, profile.avatars)
        assertEquals("avatar-03", profile.avatar)
        assertEquals("Avatar 3", say(text(StringKey.SettingsProfileAvatarNumber, 3)))
        assertEquals(Language.En, profile.language)
        assertEquals("Europe/Vienna", profile.timeZone)
        // Shown as text, with the hint; the model has no action that changes it.
        assertEquals("kim@example.org", profile.email)
        assertEquals("It cannot be changed here.", say(text(StringKey.SettingsProfileEmailHint)))
    }

    @Test
    fun `FR-ACC-09 only what was changed is sent, and the screen shows the account the server answered with`() = screensTest {
        val me = member(displayName = "Kim")
        val screen = open(me)
        // The server trims the name.
        server.on("PATCH", "/me") { json(meJson(me.copy(displayName = "Kim B.", avatar = "avatar-07"))) }

        screen.model.profile.typeName(" Kim B. ")
        screen.model.profile.chooseAvatar("avatar-07")
        screen.model.profile.save().join()

        assertEquals(text(StringKey.SettingsProfileSaved), screen.profile.status)
        assertEquals("Profile saved.", say(screen.profile.status))
        assertEquals(listOf(parse("""{"displayName":" Kim B. ","avatar":"avatar-07"}""")), patches())
        assertEquals("Kim B.", screen.profile.displayName)
        assertEquals("avatar-07", screen.profile.avatar)
        assertEquals("Kim B.", screen.app.account.value?.displayName)
    }

    @Test
    fun `FR-ACC-09 with nothing changed nothing is sent, and it says so`() = screensTest {
        val screen = open()
        // No handler for PATCH /me: asking would fail the test.

        screen.model.profile.save().join()

        assertEquals(text(StringKey.SettingsProfileUnchanged), screen.profile.status)
        assertEquals("Nothing was changed.", say(screen.profile.status))
        assertNull(screen.profile.message)
    }

    @Test
    fun `FR-ACC-09, FR-I18N-01 a changed language changes the app at once`() = screensTest {
        val me = member(locale = Language.En)
        val screen = open(me)
        server.on("PATCH", "/me") { json(meJson(me.copy(locale = Language.De))) }
        assertEquals(Language.En, screen.app.language.value)

        screen.model.profile.chooseLanguage(Language.De)
        screen.model.profile.save().join()

        assertEquals(Language.De, screen.app.language.value)
        assertEquals(Language.De, screen.app.account.value?.locale)
        assertEquals(listOf(parse("""{"locale":"de"}""")), patches())
        assertEquals("Einstellungen", say(text(StringKey.SettingsTitle), "de"))
    }

    @Test
    fun `FR-ACC-09 the language is not changed before the server took it`() = screensTest {
        val screen = open(member(locale = Language.En))
        server.on("PATCH", "/me") { networkError() }

        screen.model.profile.chooseLanguage(Language.De)
        screen.model.profile.save().join()

        assertNotNull(screen.profile.message)
        assertEquals(Language.En, screen.app.language.value)
        // What the user chose is still chosen: the next try sends it again.
        assertEquals(Language.De, screen.profile.language)
    }

    @Test
    fun `FR-ACC-09 the time zone can be changed, and the one of this device is offered`() = screensTest {
        val me = member().copy(timeZone = "Europe/Vienna")
        val screen = open(me, zone = TestZone("America/New_York"))
        server.on("PATCH", "/me") { json(meJson(me.copy(timeZone = "America/New_York"))) }

        assertEquals(text(StringKey.SettingsProfileUseDeviceZone, "America/New_York"), screen.profile.deviceZoneOffer)
        assertEquals("Use this device’s time zone (America/New_York)", say(screen.profile.deviceZoneOffer))
        screen.model.profile.useDeviceZone()
        assertEquals("America/New_York", screen.profile.timeZone)
        screen.model.profile.save().join()

        assertEquals("Profile saved.", say(screen.profile.status))
        assertEquals(listOf(parse("""{"timeZone":"America/New_York"}""")), patches())
        assertEquals("America/New_York", screen.app.account.value?.timeZone)
        // The same zone now: nothing to offer.
        assertNull(screen.profile.deviceZoneOffer)
    }

    @Test
    fun `FR-ACC-09 a time zone of the account that this browser does not list is in the list all the same`() = screensTest {
        val screen = open(member().copy(timeZone = "Mars/Olympus_Mons"))

        assertEquals("Mars/Olympus_Mons", screen.profile.timeZone)
        assertTrue("Mars/Olympus_Mons" in screen.profile.zones)
        assertTrue("Europe/Vienna" in screen.profile.zones)
    }

    @Test
    fun `FR-ACC-09 an empty name is caught before it is sent`() = screensTest {
        val screen = open()

        screen.model.profile.typeName("")
        screen.model.profile.save().join()

        assertEquals(text(StringKey.SettingsProfileNameRequired), screen.profile.nameError)
        assertEquals("Please enter a display name.", say(screen.profile.nameError))
        assertEquals(emptyList<Any>(), patches())
    }

    @Test
    fun `FR-ACC-09 a name the server refuses is said at the field`() = screensTest {
        val screen = open()
        server.on("PATCH", "/me") { invalid("displayName" to "too_short") }

        screen.model.profile.typeName("K")
        screen.model.profile.save().join()

        assertEquals(text(StringKey.FieldDisplayNameTooShort), screen.profile.nameError)
        assertNull(screen.profile.status)
    }

    // --- what friends see ---

    @Test
    fun `FR-GAME-09, FR-SOC-01 the settings are shown as the server has them`() = screensTest {
        val screen = open(settings = settingsJson("private", false))

        assertEquals(listOf("from_two_weeks", "private", "all"), MilestoneSharing.entries.map { it.wire })
        assertTrue(screen.privacy.loaded)
        assertEquals(MilestoneSharing.Private, screen.privacy.sharing)
        assertFalse(screen.privacy.showInFeed)
        assertEquals("Show my achievements in my friends’ feed", say(text(StringKey.SettingsPrivacyFeed)))
    }

    @Test
    fun `FR-GAME-09 each choice says what friends see with it`() = screensTest {
        val screen = open()

        assertEquals(MilestoneSharing.FromTwoWeeks, screen.privacy.sharing)
        assertEquals("From two weeks on", say(text(MilestoneSharing.FromTwoWeeks.label)))
        assertEquals(
            listOf(
                "Friends see the milestones from two weeks on, not the two short ones.",
                "Friends see none of your health milestones.",
                "Friends also see the two short ones (20 minutes, 12 hours).",
            ),
            MilestoneSharing.entries.map { say(text(it.hint)) },
        )
    }

    @Test
    fun `FR-GAME-09, FR-SOC-01 both settings are sent together, and it says that they count at once`() = screensTest {
        val screen = open()
        server.on("PUT", "/me/settings") { json(settingsJson("all", false)) }

        screen.model.privacy.chooseSharing(MilestoneSharing.All)
        screen.model.privacy.showInFeed(false)
        screen.model.privacy.save().join()

        assertEquals("Saved. It counts from now on.", say(screen.privacy.status))
        assertEquals(listOf(parse("""{"milestoneSharing":"all","showInFriendsFeed":false}""")), server.requests("PUT", "/me/settings").map { it.json })
        assertEquals(MilestoneSharing.All, screen.privacy.sharing)
        assertFalse(screen.privacy.showInFeed)
    }

    @Test
    fun `FR-GAME-09 settings that could not be saved are not shown as saved, and the choice stays for the next try`() = screensTest {
        val screen = open()
        server.on("PUT", "/me/settings") { problem(503, "service_unavailable") }

        screen.model.privacy.chooseSharing(MilestoneSharing.Private)
        screen.model.privacy.save().join()

        assertEquals(text(StringKey.SettingsNotSaved), screen.privacy.message)
        assertEquals("Not saved: what was set before still counts.", say(screen.privacy.message))
        assertEquals(text(StringKey.ProblemServer), screen.privacy.reason)
        assertNull(screen.privacy.status)
        assertEquals(MilestoneSharing.Private, screen.privacy.sharing)
    }

    @Test
    fun `FR-GAME-09 a sharing value this version does not know is not replaced by a guess - nothing is chosen, and saving asks for a choice`() = screensTest {
        val screen = open(settings = settingsJson("friends_of_friends", true))
        // No handler for PUT /me/settings: asking would fail the test.

        assertNull(screen.privacy.sharing)
        assertEquals(text(StringKey.SettingsPrivacyUnknown), screen.privacy.unknownNote)
        screen.model.privacy.save().join()

        assertEquals(text(StringKey.SettingsPrivacyChoose), screen.privacy.message)
        assertEquals("Please choose what friends see of your health milestones.", say(screen.privacy.message))
    }

    @Test
    fun `FR-GAME-09 settings that cannot be loaded say so and offer no form that would overwrite them`() = screensTest {
        val screen = open { settingsAnswer = problem(503, "service_unavailable") }

        assertEquals(text(StringKey.ProblemServer), screen.privacy.loadError)
        assertEquals("These settings could not be loaded.", say(text(StringKey.SettingsFailed)))
        assertFalse(screen.privacy.loaded)
        assertNull(screen.privacy.sharing)
        // The other regions are there.
        assertEquals("Kim", screen.profile.displayName)
        assertTrue(screen.notifications.loaded)

        screen.server.settingsAnswer = null
        screen.model.privacy.retry().join()

        assertTrue(screen.privacy.loaded)
        assertNull(screen.privacy.loadError)
        assertEquals(MilestoneSharing.FromTwoWeeks, screen.privacy.sharing)
    }

    // --- notifications ---

    @Test
    fun `FR-NOTIF-03 every kind has its switch, and the times are shown`() = screensTest {
        val screen = open(notifications = notificationsJson(leagues = false, reminderTime = "19:45"))

        assertEquals(
            listOf(
                "Daily check-in reminder", "Streak at risk", "Duels: invitation, start and result", "Overtaken in a league",
                "Reactions to your entries", "Nudges from friends", "Badges",
            ),
            NotificationKind.entries.map { say(text(it.label)) },
        )
        assertEquals(NotificationKind.entries.toSet(), screen.notifications.on.keys)
        assertEquals(false, screen.notifications.on[NotificationKind.Leagues])
        assertEquals(true, screen.notifications.on[NotificationKind.Badges])
        assertEquals("19:45", screen.notifications.reminderTime)
        assertEquals("22:00", screen.notifications.quietFrom)
        assertEquals("08:00", screen.notifications.quietUntil)
    }

    @Test
    fun `FR-NOTIF-03 everything is sent together, as the contract asks`() = screensTest {
        val screen = open()
        val saved = notificationsJson(nudges = false, reminderTime = "07:15")
        server.on("PUT", "/me/notification-settings") { json(saved) }

        screen.model.notifications.turn(NotificationKind.Nudges, false)
        screen.model.notifications.chooseReminderTime("07:15")
        screen.model.notifications.save().join()

        assertEquals("Saved.", say(screen.notifications.status))
        assertEquals(listOf<Any?>(saved), server.requests("PUT", "/me/notification-settings").map { it.json })
    }

    @Test
    fun `FR-NOTIF-03 the reminder time is offered in steps of a quarter of an hour`() = screensTest {
        val screen = open()

        assertEquals(96, screen.notifications.times.size)
        assertEquals(listOf("00:00", "00:15", "00:30"), screen.notifications.times.take(3))
        assertEquals("23:45", screen.notifications.times.last())
    }

    @Test
    fun `FR-NOTIF-03 quiet hours that begin and end at the same time are said to be none`() = screensTest {
        val screen = open()
        assertNull(screen.notifications.noQuietHours)

        screen.model.notifications.chooseQuietUntil("22:00")

        assertEquals(text(StringKey.SettingsNotificationsNoQuietHours), screen.notifications.noQuietHours)
        assertEquals("The same time twice: no quiet hours.", say(screen.notifications.noQuietHours))
    }

    @Test
    fun `FR-NOTIF-03 it says that the reminder comes at its time also in the quiet hours`() = screensTest {
        // Adapted: the sentence stands under the times, always (the UI's static words).
        open()

        assertEquals(
            "Quiet hours hold back everything except the check-in reminder: it comes at the time you chose.",
            say(text(StringKey.SettingsNotificationsQuietNote)),
        )
    }

    @Test
    fun `FR-NOTIF-03 a time the server refuses is said, and nothing is shown as saved`() = screensTest {
        val screen = open()
        server.on("PUT", "/me/notification-settings") { invalid("reminderTime" to "invalid_format") }

        screen.model.notifications.save().join()

        assertNotNull(screen.notifications.fieldErrors["reminderTime"])
        assertNull(screen.notifications.status)
    }

    // --- the export ---

    @Test
    fun `FR-ACC-07 the data is fetched and handed over as a JSON file`() = screensTest {
        val screen = open()
        val document = parse("""{"exportedAt":"2026-12-02T10:00:00Z","account":{"displayName":"Kim"}}""")
        server.on("GET", "/me/export") { json(document) }

        screen.model.data.download().join()

        val export = screen.data.export!!
        assertEquals(document, parse(String(export.bytes, Charsets.UTF_8)))
        assertEquals("smoke-detector-data.json", export.fileName)
        assertEquals("application/json", export.mimeType)
        assertNull(screen.data.status)

        screen.model.data.handedOver()

        assertNull(screen.data.export)
        assertEquals(text(StringKey.SettingsDataHandedOver), screen.data.status)
        assertEquals("Your data was handed over as a file.", say(screen.data.status))
    }

    @Test
    fun `FR-ACC-07 at the limit of exports it says when the next one is possible`() = screensTest {
        val screen = open()
        server.on("GET", "/me/export") { problemRetryAfter(429, "rate_limited", "1800") }

        screen.model.data.download().join()

        assertEquals(plural(PluralKey.SettingsDataLimit, 30), screen.data.message)
        assertTrue(say(screen.data.message)!!.contains("30 minutes"), say(screen.data.message))
        assertNull(screen.data.status)
        assertNull(screen.data.export)
    }

    @Test
    fun `FR-ACC-07 it says what the file holds and that it is the user's to keep safe`() = screensTest {
        // Adapted: the UI's static words.
        open()

        assertEquals("Everything we store about you, as one JSON file. It holds your logs: keep it somewhere safe.", say(text(StringKey.SettingsDataAbout)))
    }

    @Test
    fun `FR-I18N-01 in German`() = screensTest {
        val screen = open(member(locale = Language.De))

        assertEquals("Profil", say(text(StringKey.SettingsProfileTitle), "de"))
        assertEquals("Was Freunde sehen", say(text(StringKey.SettingsPrivacyTitle), "de"))
        assertEquals("Meine Erfolge im Feed meiner Freunde zeigen", say(text(StringKey.SettingsPrivacyFeed), "de"))
        assertTrue(screen.privacy.showInFeed)
        assertEquals("Benachrichtigungen", say(text(StringKey.SettingsNotificationsTitle), "de"))
        assertEquals("Tägliche Check-in-Erinnerung", say(text(NotificationKind.CheckInReminder.label), "de"))
        assertEquals(true, screen.notifications.on[NotificationKind.CheckInReminder])
        assertEquals("Deine Daten", say(text(StringKey.SettingsDataTitle), "de"))
        assertEquals(Language.De, screen.app.language.value)
    }
}
