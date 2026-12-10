package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.DAVE
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.DuelData
import org.smokedetector.screens.testing.DuelsServer
import org.smokedetector.screens.testing.ERIN
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.SideData
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.duel
import org.smokedetector.screens.testing.duelDetail
import org.smokedetector.screens.testing.duelReference
import org.smokedetector.screens.testing.duelsOf
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.givenDuels
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.running
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf

// The duels screen (SRS FR-COMP-01 to FR-COMP-05, FR-COMP-09; HLD §4.8, §6.2 "The duels screen"), ported from
// web/src/app/duels.test.tsx: one test for each test there (an `it.each` is one parameterized test), in the same order,
// on the screen model with the fake server. Of the other side the model holds what the server gives and nothing it
// could work out: never a count, and while a duel runs never the friend's percentage, smoke-free days or check-ins
// (see also SocialPrivacyTest).
//
// Adapted: the texts are read as keys and words (`wordsOf`), the table of days is `DuelsState.days`, `aria-expanded` is
// whether the table is there, the select and the radios are `chooseOpponent` and `choosePeriod`, the link "To your
// friends" is the UI's (`AppModel.openMain`). "The focus is back on the button" (the days) is the UI's.

class DuelsTest {
    private class Screen(val app: AppModel, val model: DuelsModel, val duels: DuelsServer) {
        val state: DuelsState get() = model.state.value
    }

    private suspend fun Device.open(duels: List<DuelData> = emptyList(), friends: List<PublicUser> = listOf(BOB, CAROL)): Screen {
        val app = signedIn()
        val server = server.givenDuels(duels, friends)

        return Screen(app, duelsOf(app), server)
    }

    @Test
    fun `the main menu leads to the duels`() = screensTest {
        val app = signedIn()
        server.givenDuels()

        app.openMain(MainTab.Duels)

        assertEquals(Route.Duels, app.route.value)
        assertEquals(MainTab.Duels, app.mainTab.value)
        assertEquals("Duels", wordsOf(text(StringKey.DuelsTitle)))
    }

    @Test
    fun `FR-COMP-01 nobody who is signed out sees the duels`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.openMain(MainTab.Duels)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.duels(scope) }
    }

    @Test
    fun `FR-COMP-01 without a duel it says so, and only the form to start one is there`() = screensTest {
        val screen = open()

        assertEquals("No duel yet. Challenge a friend: who reduces more wins.", wordsOf(screen.state.none))
        assertEquals(emptyList<ChallengeView>(), screen.state.incoming)
        assertEquals(emptyList<ChallengeView>(), screen.state.outgoing)
        assertEquals(emptyList<RunningDuelView>(), screen.state.running)
        assertEquals(emptyList<FinishedDuelView>(), screen.state.finished)
        assertNotNull(screen.state.newDuel)
    }

    @Test
    fun `FR-COMP-01 a friend is challenged for one of the four periods`() = screensTest {
        val screen = open()
        server.on("POST", "/duels") {
            val proposed = DuelData(1, challenger = true, opponent = CAROL, periodDays = 30)
            screen.duels.duels = listOf(proposed)
            json(proposed.json().toString(), 201)
        }
        val form = screen.state.newDuel!!
        assertEquals(listOf(Challengeable(BOB.userId, "Bob"), Challengeable(CAROL.userId, "Carol")), form.friends)
        assertEquals(BOB.userId, form.opponentId)
        assertEquals(listOf(7, 30, 90, 180), DuelPeriod.entries.map { it.days })
        assertEquals(DuelPeriod.OneWeek, form.period)
        assertEquals(listOf("1 week", "1 month", "3 months", "6 months"), DuelPeriod.entries.map { wordsOf(text(it.words)) })

        screen.model.chooseOpponent(CAROL.userId)
        screen.model.choosePeriod(DuelPeriod.OneMonth)
        screen.model.challenge().join()

        assertEquals("Carol is challenged and has 72 hours to answer.", wordsOf(screen.state.status))
        assertEquals(listOf(parse("""{"opponentId":"${CAROL.userId}","periodDays":30}""")), server.bodies("/duels"))
        val waiting = screen.state.outgoing.single()
        assertEquals("Waiting for Carol.", wordsOf(waiting.line))
        assertEquals("1 month", wordsOf(waiting.period))
        assertEquals(listOf("Take back the challenge to Carol"), waiting.actions.map { wordsOf(it) })
    }

    @Test
    fun `FR-COMP-01 without friends there is nobody to challenge, and the way to the friends`() = screensTest {
        val screen = open(friends = emptyList())

        val form = screen.state.newDuel!!
        assertEquals("You need a friend to duel with.", wordsOf(form.noFriends))
        assertEquals(emptyList<Challengeable>(), form.friends)
        assertNull(form.opponentId)
        assertEquals("To your friends", wordsOf(text(StringKey.DuelsToFriends)))
        // Nothing can be challenged (no handler: a request would fail the test).
        screen.model.challenge().join()
        assertEquals(0, server.requests("POST", "/duels").size)
        // The link leads to the friends screen.
        screen.app.openMain(MainTab.Friends)
        assertEquals(Route.Friends, screen.app.route.value)
    }

    @ParameterizedTest(name = "FR-COMP-05 {0} {1} is said in the words of the app")
    @CsvSource(
        "409, duel_exists, You two have an open duel already.",
        "409, duel_limit_reached, You have 5 open duels already. One has to end first.",
        "404, friend_not_found, You two are not friends any more.",
    )
    fun `FR-COMP-05 a refused challenge is said in the words of the app`(status: Int, type: String, words: String) = screensTest {
        val screen = open()
        server.on("POST", "/duels") { problem(status, type) }

        screen.model.challenge().join()

        assertEquals(words, wordsOf(screen.state.message))
        assertNull(screen.state.status)
    }

    @Test
    fun `FR-COMP-02 a challenge is accepted, and the duel starts tomorrow`() = screensTest {
        val screen = open(listOf(duel(1)))
        server.on("POST", "/duels/accept") {
            val active = DuelData(1, status = "active", startsOn = "2026-12-03", endsOn = "2026-12-09", provisional = true)
            screen.duels.duels = listOf(active)
            json(active.json())
        }
        val challenge = screen.state.incoming.single()
        assertEquals("Bob challenges you to a duel over 1 week.", wordsOf(challenge.line))
        assertEquals("You can answer until 4 December.", wordsOf(challenge.answerUntil))
        assertEquals(listOf("Accept the duel with Bob", "Decline the duel with Bob"), challenge.actions.map { wordsOf(it) })

        screen.model.accept(duelId(1)).join()

        assertEquals("The duel with Bob is on. It starts on 3 December.", wordsOf(screen.state.status))
        assertEquals(listOf(duelReference(1)), server.bodies("/duels/accept"))
        assertEquals(emptyList<ChallengeView>(), screen.state.incoming)
        assertEquals("Against Bob", wordsOf(screen.state.running.single().against))
    }

    @Test
    fun `FR-COMP-01 a challenge is declined`() = screensTest {
        val screen = open(listOf(duel(1)))
        server.on("POST", "/duels/decline") { noContent() }

        screen.model.decline(duelId(1)).join()

        assertEquals(emptyList<ChallengeView>(), screen.state.incoming)
        assertEquals(listOf(duelReference(1)), server.bodies("/duels/decline"))
        assertEquals(text(StringKey.DuelsDeclined, "Bob"), screen.state.status)
    }

    @Test
    fun `FR-COMP-01 an own challenge is taken back`() = screensTest {
        val screen = open(listOf(DuelData(1, challenger = true)))
        server.on("POST", "/duels/cancel") { noContent() }

        screen.model.withdraw(duelId(1)).join()

        assertEquals(emptyList<ChallengeView>(), screen.state.outgoing)
        assertEquals(listOf(duelReference(1)), server.bodies("/duels/cancel"))
        assertEquals(text(StringKey.DuelsWithdrawn, "Bob"), screen.state.status)
    }

    @ParameterizedTest(name = "FR-COMP-05 accepting that is refused with {0} says why and loads the duels again")
    @CsvSource(
        "duel_not_open, This challenge is not open any more.",
        "duel_limit_reached, You have 5 open duels already. One has to end first.",
    )
    fun `FR-COMP-05 accepting that is refused says why and loads the duels again`(type: String, words: String) = screensTest {
        val screen = open(listOf(duel(1)))
        server.on("POST", "/duels/accept") { problem(409, type) }
        screen.duels.duels = emptyList()

        screen.model.accept(duelId(1)).join()

        assertEquals(words, wordsOf(screen.state.message))
        assertEquals(emptyList<ChallengeView>(), screen.state.incoming)
    }

    @Test
    fun `FR-COMP-09 a running duel shows the own reduction, who is ahead, and of the friend no percentage`() = screensTest {
        val screen = open(listOf(
            running(1),
            running(2).copy(opponent = CAROL, standing = "behind"),
            running(3).copy(opponent = DAVE, standing = "level"),
            running(4).copy(opponent = ERIN, standing = null, mine = null, theirs = null),
        ))

        val items = screen.state.running
        assertEquals("Against Bob", wordsOf(items[0].against))
        assertEquals("1 week, 30 November to 6 December 2026", wordsOf(items[0].dates))
        assertEquals("You: 40 % less", wordsOf(items[0].own))
        assertEquals("You are ahead.", wordsOf(items[0].standing))
        // Of Bob: days, never a percentage.
        assertEquals("Bob: 1 day counted", wordsOf(items[0].theirCounted))
        assertEquals(text(StringKey.DuelsCountedOne, "Bob", 1), items[0].theirCounted)
        assertFalse(items[0].toString().contains("null"), items[0].toString())
        assertEquals("Carol is ahead.", wordsOf(items[1].standing))
        assertEquals("You two are level.", wordsOf(items[2].standing))
        assertEquals("No day counts yet.", wordsOf(items[3].standing))
        assertNull(items[3].own)
        assertNull(items[3].theirCounted)
        // What moves is said to move (the UI's note of the list).
        assertEquals("Open days can still change. Of your friend only final days count.", wordsOf(text(StringKey.DuelsRunningNote)))
    }

    @Test
    fun `FR-COMP-09 more smoked than the baseline is said without a minus sign and without blame`() = screensTest {
        val screen = open(listOf(running(1).copy(mine = SideData(-12, 0, 2, 2))))

        val own = screen.state.running.single().own
        assertEquals(text(StringKey.DuelsYouMore, 12), own)
        assertEquals("You: 12 % more", wordsOf(own))
        assertFalse(wordsOf(own)!!.contains("-12"))
    }

    @Test
    fun `FR-COMP-09 the days of a duel are shown as levels, on request`() = screensTest {
        val screen = open(listOf(running(1)))
        server.on("POST", "/duels/show") {
            duelDetail(running(1), Triple(1, "smoke_free", "under"), Triple(2, "well_under", null), Triple(3, null, null))
        }
        val item = screen.state.running.single()
        assertEquals("Show the days of the duel with Bob", wordsOf(item.showDays))
        assertNull(screen.state.days[duelId(1)])

        screen.model.toggleDays(duelId(1)).join()

        val days = screen.state.days[duelId(1)]!!
        assertEquals(listOf(duelReference(1)), server.bodies("/duels/show"))
        assertEquals("The days of the duel with Bob", wordsOf(days.caption))
        assertEquals("Bob", days.opponent)
        assertEquals(listOf("Day", "You"), listOf(wordsOf(text(StringKey.DuelsDay)), wordsOf(text(StringKey.DuelsYou))))
        assertEquals(listOf(1, 2, 3), days.rows.map { it.day })
        assertEquals(listOf("Smoke-free", "Under"), listOf(wordsOf(days.rows[0].mine), wordsOf(days.rows[0].theirs)))
        assertEquals(listOf("Well under", "Not final yet"), listOf(wordsOf(days.rows[1].mine), wordsOf(days.rows[1].theirs)))
        assertEquals(listOf("Still open", "Not final yet"), listOf(wordsOf(days.rows[2].mine), wordsOf(days.rows[2].theirs)))
        assertEquals(emptySet<String>(), screen.state.loadingDays)

        screen.model.toggleDays(duelId(1)).join()
        assertNull(screen.state.days[duelId(1)])
        assertEquals(1, server.requests("POST", "/duels/show").size)
    }

    @Test
    fun `FR-COMP-09 a day at or over the baseline has a neutral name`() = screensTest {
        val screen = open(listOf(running(1)))
        server.on("POST", "/duels/show") { duelDetail(running(1), Triple(1, "not_under", "not_under")) }

        screen.model.toggleDays(duelId(1)).join()

        val row = screen.state.days[duelId(1)]!!.rows.single()
        assertEquals(listOf("Not under", "Not under"), listOf(wordsOf(row.mine), wordsOf(row.theirs)))
    }

    @ParameterizedTest(name = "FR-COMP-04 a decided duel that was {0} shows both results and the XP")
    @CsvSource(
        "won, 55, 30, 100, You won against Bob., You: 55 % less, Bob: 30 % less, +100 XP",
        "lost, 30, 55, 20, Bob won this one., You: 30 % less, Bob: 55 % less, +20 XP",
        "draw, 30, 30, 20, A draw with Bob., You: 30 % less, Bob: 30 % less, +20 XP",
    )
    fun `FR-COMP-04 a decided duel shows both results and the XP`(
        outcome: String,
        mine: Int,
        theirs: Int,
        xp: Int,
        words: String,
        own: String,
        their: String,
        reward: String,
    ) = screensTest {
        val screen = open(listOf(DuelData(
            1,
            status = "completed",
            challenger = true,
            startsOn = "2026-11-16",
            endsOn = "2026-11-22",
            mine = SideData(mine, 2, 7, 7),
            theirs = SideData(theirs, 1, 6, 7),
            outcome = outcome,
            xp = xp,
        )))

        val item = screen.state.finished.single()
        assertEquals(words, wordsOf(item.ending))
        // The duels' sentences have a non-breaking space before the sign, as the web's.
        assertEquals(own, wordsOf(item.own)?.replace(' ', ' '))
        assertEquals(their, wordsOf(item.theirs)?.replace(' ', ' '))
        assertEquals(reward, wordsOf(item.xp))
        assertEquals(text(StringKey.DuelsXp, Amount(xp)), item.xp)
        assertEquals("Show the days of the duel with Bob", wordsOf(item.showDays))
    }

    @Test
    fun `FR-COMP-03 a duel that was won without a reduction shows no reward to celebrate`() = screensTest {
        val screen = open(listOf(DuelData(1, status = "completed", mine = SideData(0, 0, 7, 7), theirs = SideData(-5, 0, 7, 7), outcome = "won", xp = 0)))

        val item = screen.state.finished.single()
        assertNull(item.xp)
        assertEquals("Bob: 5 % more", wordsOf(item.theirs))
    }

    @ParameterizedTest(name = "FR-COMP-01 a duel that is {0} (own challenge: {1}) is listed as finished with what happened")
    @CsvSource(
        "declined, false, ''",
        "declined, true, Bob declined your challenge.",
        "expired, true, Your challenge to Bob ran out without an answer.",
        "expired, false, Bob’s challenge ran out without an answer.",
        "cancelled, true, This duel ended because you two are not friends any more.",
        "forfeited, true, This duel ended because the other account was deleted.",
    )
    fun `FR-COMP-01 a duel that is over is listed as finished with what happened`(status: String, challenger: Boolean, words: String) = screensTest {
        val opponent = if (status == "cancelled" || status == "forfeited") null else BOB
        val screen = open(listOf(DuelData(1, status = status, challenger = challenger, opponent = opponent)))

        if (status == "declined" && !challenger) {
            // What the user declined themself is nothing to list.
            assertEquals(emptyList<FinishedDuelView>(), screen.state.finished)
            return@screensTest
        }
        assertEquals(words, wordsOf(screen.state.finished.single().ending))
        assertNull(screen.state.finished.single().showDays)
    }

    @Test
    fun `the duels cannot be loaded - it says so and tries again when asked`() = screensTest {
        val app = signedIn()
        val duels = server.givenDuels(listOf(running(1)))
        duels.failing = true

        val model = duelsOf(app)

        assertEquals(text(StringKey.ProblemNoConnection), model.state.value.loadError)
        assertFalse(model.state.value.loaded)

        duels.failing = false
        model.retry().join()

        assertEquals("Against Bob", wordsOf(model.state.value.running.single().against))
        assertNull(model.state.value.loadError)
    }

    @Test
    fun `FR-I18N-01 the duels in German`() = screensTest {
        val app = signedIn(member(locale = Language.De))
        server.givenDuels(listOf(running(1), DuelData(2, opponent = CAROL)))

        val state = duelsOf(app).state.value

        assertEquals("Duelle", wordsOf(text(StringKey.DuelsTitle), "de"))
        assertEquals("Laufend", wordsOf(text(StringKey.DuelsRunningTitle), "de"))
        val item = state.running.single()
        assertEquals("Gegen Bob", wordsOf(item.against, "de"))
        assertEquals("1 Woche, 30. November bis 6. Dezember 2026", wordsOf(item.dates, "de"))
        assertEquals("Du: 40 % weniger", wordsOf(item.own, "de"))
        assertEquals("Du liegst vorn.", wordsOf(item.standing, "de"))
        assertEquals("Duell mit Carol annehmen", wordsOf(state.incoming.single().actions[0], "de"))
        // What is written on a button is part of its spoken name (for somebody who speaks to the device).
        assertEquals("Tage zeigen: Duell mit Bob", wordsOf(item.showDays, "de"))
        assertTrue(wordsOf(item.showDays, "de")!!.contains(wordsOf(text(StringKey.DuelsShowDays), "de")!!))
    }

    @Test
    fun `NFR-09 while one answer is on its way, no other action can be started and dropped`() = screensTest {
        val screen = open(listOf(duel(1), DuelData(2, opponent = CAROL), DuelData(3, challenger = true, opponent = DAVE)))
        val gate = Gate()
        server.on("POST", "/duels/decline") {
            gate.await()
            noContent()
        }

        val declining = screen.model.decline(duelId(1))
        eventually { screen.state.working == DuelsAction.Decline(duelId(1)) }

        assertTrue(screen.state.locked)
        // No handler answers these: a request would fail the test.
        screen.model.accept(duelId(2)).join()
        screen.model.withdraw(duelId(3)).join()
        screen.model.challenge().join()
        assertEquals(DuelsAction.Decline(duelId(1)), screen.state.working)

        gate.open()
        declining.join()

        assertFalse(screen.state.locked)
        assertEquals(listOf("Carol"), screen.state.incoming.map { wordsOf(it.line)!!.substringBefore(" ") })
    }

    @Test
    fun `FR-COMP-01 a duel over the turn of the year says both years, and a finished one says its year`() = screensTest {
        // From the audit of the dates of a duel.
        val screen = open(listOf(
            running(1).copy(periodDays = 180, startsOn = "2026-12-01", endsOn = "2027-05-29"),
            DuelData(2, status = "completed", opponent = CAROL, startsOn = "2025-11-03", endsOn = "2025-11-09", outcome = "won", xp = 100),
        ))

        assertEquals("6 months, 1 December 2026 to 29 May 2027", wordsOf(screen.state.running.single().dates))
        assertEquals("1 week, 3 November to 9 November 2025", wordsOf(screen.state.finished.single().dates))
    }

    private fun duelId(number: Int) = org.smokedetector.screens.testing.duelId(number)
}
