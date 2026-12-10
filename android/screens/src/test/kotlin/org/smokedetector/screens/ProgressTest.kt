package org.smokedetector.screens

import kotlinx.coroutines.cancel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.ForgettingShownBadges
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.HEALTH
import org.smokedetector.screens.testing.HEALTH_MILESTONES
import org.smokedetector.screens.testing.MemoryShownBadges
import org.smokedetector.screens.testing.NOW
import org.smokedetector.screens.testing.ProgressServer
import org.smokedetector.screens.testing.appOver
import org.smokedetector.screens.testing.badgeJson
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.givenProgress
import org.smokedetector.screens.testing.healthJson
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.milestoneJson
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.progressOf
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.signedInTo
import org.smokedetector.screens.testing.text
import kotlinx.serialization.json.JsonObject

// Badges and health milestones (SRS FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04; HLD §4.10, §6.2 "The progress
// screen"), ported from web/src/app/progress.test.tsx: one test for each test there, in the same order, on the screen
// model with the fake server. The device's clock is the web test's (2 December 2026, 12:00 UTC), given to the model.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - What the web reads in a region is read in the state of that region (`BadgesState`, `HealthState`); static words
//   (the headings, "A badge is awarded when …", the disclaimer, the sources) are the UI's, and their words are checked
//   in strings.xml.
// - "Remembered as shown after the render that put it on the screen" is `ProgressModel.celebrationShown()`, which the
//   UI calls once it has drawn the celebration; a visit is a model (closed when the screen goes). The web's
//   `localStorage` is the `ShownBadgesStore`.
// - "NFR-09: Try again that fails again does not drop the keyboard to the top of the page": the focus is the UI's; the
//   model's part is that the region says the failure again and its button is free.
// - "LEG-04: the disclaimer stands before the milestones": the order is the UI's (see `HealthState`); the model's part is
//   that no milestone's words speak of the user's own body.

class ProgressTest {
    private class Screen(val app: AppModel, val model: ProgressModel, val server: ProgressServer, val shown: MemoryShownBadges) {
        val badges: BadgesState get() = model.state.value.badges
        val health: HealthState get() = model.state.value.health
    }

    private suspend fun Device.open(
        badges: List<JsonObject> = emptyList(),
        health: JsonObject = HEALTH,
        language: Language = Language.En,
        prepare: ProgressServer.() -> Unit = {},
    ): Screen {
        val app = signedIn(member(locale = language))
        val progressServer = server.givenProgress(badges, health).apply(prepare)
        val shown = MemoryShownBadges()

        return Screen(app, progressOf(app, shown), progressServer, shown)
    }

    @Test
    fun `the main menu leads to the progress screen`() = screensTest {
        val app = signedIn()
        server.givenProgress()

        app.openMain(MainTab.More)
        app.more().open(Route.Progress)

        assertEquals(Route.Progress, app.route.value)
        assertEquals("Progress", say(text(StringKey.ProgressScreenTitle)))
    }

    @Test
    fun `FR-GAME-08 nobody who is signed out sees the badges`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.Progress)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.progress(scope, MemoryShownBadges()) { NOW } }
    }

    // --- badges ---

    @Test
    fun `FR-GAME-08 all seventeen badges are there, by name, and before the first one none is earned`() = screensTest {
        val screen = open()

        assertEquals(
            listOf(
                "First check-in", "First smoke-free day", "7-day check-in streak", "30-day check-in streak", "100-day check-in streak",
                "365-day check-in streak", "7 days under the limit", "30 days under the limit", "Limit halved", "Target reached",
                "First duel won", "Five duels won", "League champion of the week", "League champion of the month",
                "League champion of the quarter", "League champion of the half-year", "Cheerleader",
            ),
            screen.badges.badges.map { say(it.name) },
        )
        assertEquals(BadgeKey.entries.toList(), screen.badges.badges.map { it.key })
        assertEquals("0 of 17 earned", say(screen.badges.count))
        for (badge in screen.badges.badges) {
            assertEquals("Not yet", say(badge.earned))
            assertFalse(badge.isEarned)
        }
    }

    @Test
    fun `FR-GAME-08 a badge the user holds says when it was earned, in the time zone of the account`() = screensTest {
        // 23:30 UTC on 30 November is 1 December in Vienna.
        val screen = open(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z"), badgeJson("check_in_streak_7", "2026-11-30T23:30:00Z")))

        val badges = screen.badges.badges
        assertEquals("2 of 17 earned", say(screen.badges.count))
        assertEquals(text(StringKey.ProgressScreenEarnedOn, DayMonthAndYear("2026-11-22")), badges[0].earned)
        assertEquals("Earned on 22 November 2026", say(badges[0].earned))
        assertTrue(badges[0].isEarned)
        assertEquals("Earned on 1 December 2026", say(badges[2].earned))
        assertEquals("Not yet", say(badges[1].earned))
    }

    @Test
    fun `FR-GAME-08 it says when a badge is awarded, so that nobody waits for one right after a check-in (found with the real server)`() = screensTest {
        // Adapted: the sentence stands under the heading of the region, always (the UI's static words).
        open()

        assertEquals(
            "A badge is awarded when what earns it is final: a day 48 hours after it ended, a duel when it is decided, a league when its ranks are stored.",
            say(text(StringKey.ProgressScreenWhenAwarded)),
        )
    }

    @Test
    fun `FR-GAME-08 every badge says what it is for`() = screensTest {
        val screen = open()

        val badges = screen.badges.badges
        assertEquals("Your first day checked in.", say(badges[0].about))
        assertEquals("A checked-in day kept at half of your first limit, or less.", say(badges[8].about))
        assertEquals("50 reactions sent to friends.", say(badges[16].about))
    }

    @Test
    fun `FR-GAME-08 a badge this version does not know is left out, and not counted`() = screensTest {
        val screen = open(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z"), badgeJson("moon_landing", "2026-11-23T10:00:00Z")))

        assertEquals(17, screen.badges.badges.size)
        assertEquals("1 of 17 earned", say(screen.badges.count))
    }

    @Test
    fun `FR-GAME-06 a badge that was not shown before is celebrated and marked as new`() = screensTest {
        val screen = open(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z")))

        assertEquals(listOf(text(StringKey.ProgressScreenNewBadge, text(StringKey.BadgeFirstCheckIn))), screen.badges.celebration)
        assertEquals(listOf("New badge: First check-in"), screen.badges.celebration.map { say(it) })
        assertEquals("New badge", say(text(StringKey.ProgressScreenNewBadgeLabel)))
        assertTrue(screen.badges.badges[0].isNew)
        assertFalse(screen.badges.badges[1].isNew)
    }

    @Test
    fun `FR-GAME-06 on the next visit a badge that was shown is not celebrated again, and a new one is`() = screensTest {
        val app = signedIn()
        val progressServer = server.givenProgress(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z")))
        val shown = MemoryShownBadges()

        val first = progressOf(app, shown)
        assertEquals(1, first.state.value.badges.celebration.size)
        first.celebrationShown().join()
        first.close()

        val second = progressOf(app, shown)
        assertEquals(emptyList<Text>(), second.state.value.badges.celebration)
        second.close()

        progressServer.badges = listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z"), badgeJson("first_duel_won", "2026-12-01T10:00:00Z"))
        val third = progressOf(app, shown)
        assertEquals(listOf("New badge: First duel won"), third.state.value.badges.celebration.map { say(it) })
    }

    @Test
    fun `FR-GAME-06 on a device that has shown nothing yet, only the badges of the last 14 days are new`() = screensTest {
        val screen = open(
            listOf(
                badgeJson("first_check_in", "2026-10-01T10:00:00Z"),
                badgeJson("check_in_streak_7", "2026-11-18T11:59:00Z"),
                badgeJson("first_duel_won", "2026-11-18T12:01:00Z"),
            ),
        )

        assertEquals(listOf("New badge: First duel won"), screen.badges.celebration.map { say(it) })
        assertFalse(screen.badges.badges[0].isNew)
        assertFalse(screen.badges.badges[2].isNew)
        assertTrue(screen.badges.badges[10].isNew)
    }

    @Test
    fun `FR-GAME-06 a badge whose answer arrived after the user left the screen was not shown, and is celebrated at the next visit`() = screensTest {
        val app = signedIn()
        val gate = Gate()
        val progressServer = server.givenProgress(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z"))).apply { holdBadges = gate }
        val shown = MemoryShownBadges()

        val left = app.progress(scope, shown) { NOW }
        val loading = left.start()
        eventually { progressServer.badgeRequests.get() == 1 }
        left.close()
        loading.join()
        gate.open()

        assertEquals(0, shown.writes.get())
        progressServer.holdBadges = null
        val next = progressOf(app, shown)
        assertEquals(listOf("New badge: First check-in"), next.state.value.badges.celebration.map { say(it) })
    }

    @Test
    fun `FR-ACC-04 logging out leaves nothing about the account's badges on the device`() = screensTest {
        val me = member()
        val shown = MemoryShownBadges()
        val app = signedInTo(appOver(accountData = ForgettingShownBadges(shown)), me)
        server.givenProgress(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z")))
        server.on("POST", "/auth/logout") { noContent() }
        val model = progressOf(app, shown)
        model.celebrationShown().join()
        assertEquals(setOf(BadgeKey.FirstCheckIn), shown.shown[me.id])

        model.close()
        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertEquals(emptyMap<String, Set<BadgeKey>>(), shown.shown.toMap())
    }

    @Test
    fun `NFR-09 "Try again" that fails again does not drop the keyboard to the top of the page`() = screensTest {
        // Adapted: the focus is the UI's. The model's part: the region says the failure again, and its button is free.
        val screen = open { badgesAnswer = problem(503, "service_unavailable") }
        assertEquals(text(StringKey.ProblemServer), screen.badges.loadError)

        screen.model.retryBadges().join()

        assertEquals(text(StringKey.ProblemServer), screen.badges.loadError)
        assertEquals("The badges could not be loaded.", say(text(StringKey.ProgressScreenBadgesFailed)))
        assertFalse(screen.badges.working)
        assertEquals(2, screen.server.badgeRequests.get())
        assertEquals(1, screen.server.healthRequests.get())
    }

    @Test
    fun `FR-GAME-06 what was shown is remembered for each account by itself`() = screensTest {
        val shown = MemoryShownBadges()
        for (me in listOf(member(), member())) {
            val device = Device(server)
            try {
                val app = device.signedIn(me)
                server.givenProgress(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z")))
                val model = device.progressOf(app, shown)

                assertEquals(1, model.state.value.badges.celebration.size, "the celebration of ${me.id}")
                model.celebrationShown().join()
            } finally {
                device.scope.cancel()
            }
        }
        assertEquals(2, shown.shown.size)
    }

    @Test
    fun `FR-GAME-08 badges that cannot be loaded say so, and the health milestones are there all the same`() = screensTest {
        val screen = open { badgesAnswer = problem(503, "service_unavailable") }

        assertNotNull(screen.badges.loadError)
        assertTrue(screen.health.loaded)
        assertEquals(8, screen.health.milestones.size)

        // From now on the badges answer.
        screen.server.badgesAnswer = null
        screen.model.retryBadges().join()

        assertTrue(screen.badges.loaded)
        assertNull(screen.badges.loadError)
        assertEquals(1, screen.server.healthRequests.get())
    }

    // --- health milestones ---

    @Test
    fun `FR-GAME-09 all eight are there, the reached ones as reached and the others with the day they are due`() = screensTest {
        val screen = open()

        val list = screen.health.milestones
        assertEquals(
            listOf("After 20 minutes", "After 12 hours", "After 2 weeks", "After 30 days", "After 1 year", "After 5 years", "After 10 years", "After 15 years"),
            list.map { say(it.heading) },
        )
        assertEquals("Heart rate and blood pressure drop.", say(list[0].summary))
        assertEquals("Time reached", say(list[0].line))
        assertTrue(list[0].reached)
        assertEquals("Time reached", say(list[1].line))
        assertEquals("Circulation improves and lung function increases. Time span: 2 weeks to 3 months.", say(list[2].summary))
        assertEquals("This time is reached on 15 December 2026, if no session is logged before then.", say(list[2].line))
        assertFalse(list[2].reached)
        assertEquals("This time is reached on 27 November 2041, if no session is logged before then.", say(list[7].line))
    }

    @Test
    fun `FR-GAME-09 it says from when it counts, in the time zone of the account`() = screensTest {
        val screen = open()

        assertEquals(text(StringKey.ProgressScreenSince, DayMonthAndYear("2026-12-01"), "08:00"), screen.health.since)
        assertEquals("Counted from 1 December 2026, 08:00.", say(screen.health.since))
    }

    @Test
    fun `LEG-04 the source and the disclaimer are on the screen`() = screensTest {
        // Adapted: both are the UI's static words, always there (also while loading and after a failure).
        open()

        assertEquals("This is general information, not medical advice. It says nothing about your own health.", say(text(StringKey.ProgressScreenDisclaimer)))
        assertTrue(say(text(StringKey.ProgressScreenSources))!!.startsWith("Sources: "))
        assertTrue(say(text(StringKey.ProgressScreenSources))!!.contains("World Health Organization"))
    }

    @Test
    fun `LEG-04 the disclaimer stands before the milestones, and they are told as what studies found, not as the user's own body`() = screensTest {
        val screen = open()

        val words = screen.health.milestones.flatMap { listOf(say(it.heading), say(it.summary), say(it.line)) } +
            say(text(StringKey.ProgressScreenLead)) + say(screen.health.since)
        assertEquals("What studies found for people who stopped smoking, by the time since the last cigarette:", say(text(StringKey.ProgressScreenLead)))
        for (sentence in words) {
            assertFalse(Regex("your (heart|blood|lung|circulation|risk)", RegexOption.IGNORE_CASE).containsMatchIn(sentence!!), sentence)
        }
    }

    @Test
    fun `FR-GAME-09 for somebody who only vapes it says that the evidence differs`() = screensTest {
        val screen = open(health = healthJson("2026-12-01T07:00:00Z", true, HEALTH_MILESTONES))

        assertEquals(text(StringKey.ProgressScreenVaping), screen.health.vapingNote)
        assertEquals("These milestones were worked out for smoking. For vaping the evidence base differs.", say(screen.health.vapingNote))
    }

    @Test
    fun `FR-GAME-09 for somebody who smokes nothing is said about vaping`() = screensTest {
        val screen = open()

        assertNull(screen.health.vapingNote)
    }

    @Test
    fun `FR-GAME-09 without a logged session there is nothing to count from, and no milestone is shown`() = screensTest {
        val screen = open(health = healthJson(null, false, emptyList()))

        assertEquals("Nothing to count from yet. The milestones start with your first logged session.", say(screen.health.nothingYet))
        assertEquals(emptyList<MilestoneView>(), screen.health.milestones)
        assertNull(screen.health.since)
        assertTrue(screen.health.loaded)
    }

    @Test
    fun `FR-GAME-09 a milestone this version does not know is left out`() = screensTest {
        val screen = open(health = healthJson("2026-12-01T07:00:00Z", false, HEALTH_MILESTONES + milestoneJson("new_lungs", "2050-01-01T00:00:00Z", false)))

        assertEquals(8, screen.health.milestones.size)
        assertEquals(HealthMilestoneKey.entries.toList(), screen.health.milestones.map { it.key })
    }

    @Test
    fun `FR-GAME-09 milestones that cannot be loaded say so, and the badges are there all the same`() = screensTest {
        val screen = open { healthAnswer = problem(503, "service_unavailable") }

        assertEquals(text(StringKey.ProblemServer), screen.health.loadError)
        assertEquals("The health milestones could not be loaded.", say(text(StringKey.ProgressScreenHealthFailed)))
        assertTrue(screen.badges.loaded)
        assertEquals(17, screen.badges.badges.size)
    }

    @Test
    fun `FR-GAME-09 no health milestone is celebrated or sent anywhere from this screen`() = screensTest {
        // Adapted: the region has no action but "Try again"; nothing else is asked of the server (the fake server
        // fails the test for any other request), and nothing is celebrated.
        val screen = open()

        assertEquals(emptyList<Text>(), screen.badges.celebration)
        assertEquals(1, screen.server.healthRequests.get())
        assertEquals(0, screen.shown.writes.get())
    }

    @Test
    fun `FR-I18N-01 in German`() = screensTest {
        val screen = open(listOf(badgeJson("first_check_in", "2026-11-22T10:00:00Z")), language = Language.De)

        assertEquals("Abzeichen", say(text(StringKey.ProgressScreenBadges), "de"))
        assertEquals("1 von 17 erreicht", say(screen.badges.count, "de"))
        assertEquals("Erster Check-in", say(screen.badges.badges[0].name, "de"))
        assertEquals("Erreicht am 22. November 2026", say(screen.badges.badges[0].earned, "de"))
        assertEquals("7 Tage Check-in in Folge", say(screen.badges.badges[2].name, "de"))
        assertEquals("Gesundheits-Meilensteine", say(text(StringKey.ProgressScreenHealth), "de"))
        assertEquals("Nach 20 Minuten", say(screen.health.milestones[0].heading, "de"))
        assertEquals("Diese Zeit ist am 15. Dezember 2026 erreicht, wenn bis dahin kein Eintrag dazukommt.", say(screen.health.milestones[2].line, "de"))
        assertEquals("Das sind allgemeine Informationen, kein medizinischer Rat. Sie sagen nichts über deine eigene Gesundheit.", say(text(StringKey.ProgressScreenDisclaimer), "de"))
    }
}
