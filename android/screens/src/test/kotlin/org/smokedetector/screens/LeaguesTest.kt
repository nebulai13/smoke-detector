package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.smokedetector.screens.testing.AwardData
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.EntryData
import org.smokedetector.screens.testing.FINAL_LEAGUE
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.KIM
import org.smokedetector.screens.testing.LeagueData
import org.smokedetector.screens.testing.LeaguesServer
import org.smokedetector.screens.testing.RUNNING_LEAGUE
import org.smokedetector.screens.testing.XpRow
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.givenLeagues
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.leaguesOf
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.queryParameter
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf
import org.smokedetector.screens.testing.xpLeague

// The leagues screen (SRS FR-COMP-06 to FR-COMP-08; HLD §4.9, §6.2 "The leagues screen"), ported from
// web/src/app/leagues.test.tsx: one test for each test there (an `it.each` is one parameterized test), in the same
// order. A row of "Standings" is read as `StandingRow` (rank, name or "You", facts, result) and its words; the toggles'
// `aria-pressed` is `LeaguesState.kind`; the dates are `announcement`.

class LeaguesTest {
    private class Screen(val app: AppModel, val model: LeaguesModel, val leagues: LeaguesServer) {
        val state: LeaguesState get() = model.state.value
    }

    private suspend fun Device.open(answers: Map<String, Any> = mapOf("current" to RUNNING_LEAGUE), me: Me = member()): Screen {
        val app = signedIn(me)
        val leagues = server.givenLeagues(answers)

        return Screen(app, leaguesOf(app), leagues)
    }

    /** A row as the web reads it: "2. You … 50 % less" (the facts in the middle left out). */
    private fun StandingRow.line(language: String = "en"): String = listOfNotNull(
        rank?.let { wordsOf(it, language) },
        name ?: wordsOf(text(StringKey.LeaguesYou), language),
        wordsOf(result, language),
    ).joinToString(" ")

    @Test
    fun `the main menu leads to the leagues, and the week is shown first`() = screensTest {
        val app = signedIn()
        val leagues = server.givenLeagues()

        app.openMain(MainTab.Leagues)
        assertEquals(Route.Leagues, app.route.value)
        assertEquals(MainTab.Leagues, app.mainTab.value)
        val model = leaguesOf(app)

        assertEquals(listOf("type=week&period=current"), leagues.asked)
        assertEquals(LeagueKind.Week, model.state.value.kind)
        assertEquals("current", model.state.value.period)
        assertEquals(4, model.state.value.rows.size)
    }

    @Test
    fun `FR-COMP-06 nobody who is signed out sees the leagues`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.openMain(MainTab.Leagues)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.leagues(scope) }
    }

    @Test
    fun `FR-COMP-08 a running league shows the own rank and percentage, and of friends only ahead or behind`() = screensTest {
        val screen = open()

        assertEquals("16 November to 22 November 2026", wordsOf(screen.state.announcement))
        val rows = screen.state.rows
        assertEquals(
            listOf("Bob ahead of you", "2. You 50 % less", "Carol behind you", "Dave No day counts yet"),
            rows.map { it.line() },
        )
        // Of a friend no rank and no percentage while it runs.
        assertNull(rows[0].rank)
        assertFalse(rows[0].line().contains("%"))
        assertFalse(rows.joinToString { it.line() }.contains("null"))
        assertTrue(rows[1].you)
        assertNull(rows[1].name)
        assertEquals(listOf("1 smoke-free day", "2 check-ins", "2 days counted"), rows[0].facts.map { wordsOf(it) })
        assertEquals(emptyList<Text>(), rows[3].facts)
        assertEquals(
            "This league is still running. Of your friends you see who is ahead, over the days that are final for both of you.",
            wordsOf(screen.state.note),
        )
        assertNull(screen.state.award)
    }

    @Test
    fun `FR-COMP-08 a friend who is level is said to be level, and an own entry without a day says so`() = screensTest {
        val screen = open(mapOf("current" to RUNNING_LEAGUE.copy(entries = listOf(EntryData(KIM, you = true, rank = 1, reductionPercent = 0), EntryData(BOB, standing = "level")))))

        assertEquals("Bob level with you", screen.state.rows[1].line())
        assertEquals("0 % less", wordsOf(screen.state.rows[0].result))
    }

    @Test
    fun `FR-COMP-06 more smoked than the baseline is said without a minus sign`() = screensTest {
        val screen = open(mapOf("current" to RUNNING_LEAGUE.copy(entries = listOf(EntryData(KIM, you = true, rank = 1, reductionPercent = -8)))))

        assertEquals(text(StringKey.LeaguesMore, 8), screen.state.rows[0].result)
        assertEquals("8 % more", wordsOf(screen.state.rows[0].result))
    }

    @Test
    fun `FR-COMP-08 a final league shows the ranks, the percentages that are there, and what the user won`() = screensTest {
        val screen = open(mapOf("current" to RUNNING_LEAGUE, "2026-W46" to FINAL_LEAGUE))
        assertTrue(screen.state.canGoBefore)
        assertFalse(screen.state.canGoCurrent)

        screen.model.before().join()

        assertEquals("9 November to 15 November 2026", wordsOf(screen.state.announcement))
        assertEquals(listOf("type=week&period=current", "type=week&period=2026-W46"), screen.leagues.asked)
        assertEquals(
            listOf("1. Bob 62 % less", "2. You 50 % less", "3. Carol too few days for a percentage", "Dave No day counted"),
            screen.state.rows.map { it.line() },
        )
        assertFalse(screen.state.rows[2].line().contains("%"))
        assertEquals("You finished 2nd of 3 and earned 100 XP.", wordsOf(screen.state.award))
        assertNull(screen.state.note)
        assertTrue(screen.state.canGoCurrent)

        // And back to the running one.
        screen.model.current().join()
        assertEquals("16 November to 22 November 2026", wordsOf(screen.state.announcement))
        assertEquals("current", screen.state.period)
    }

    @ParameterizedTest(name = "FR-COMP-08 the award {0} of {1} with {2} XP is said as \"{3}\"")
    @CsvSource(
        "1, 4, 150, You finished 1st of 4 and earned 150 XP.",
        "3, 5, 50, You finished 3rd of 5 and earned 50 XP.",
        "4, 5, 0, You finished 4th of 5.",
        "1, 2, 0, You finished 1st of 2.",
        "11, 12, 0, You finished 11th of 12.",
        "22, 30, 0, You finished 22nd of 30.",
    )
    fun `FR-COMP-08 the award is said in words`(rank: Int, participants: Int, xp: Int, words: String) = screensTest {
        val screen = open(mapOf("current" to FINAL_LEAGUE.copy(award = AwardData(rank, participants, xp))))

        assertEquals(words, wordsOf(screen.state.award))
    }

    @ParameterizedTest(name = "FR-COMP-06 the {0} league is asked for by its type, and the one before by its key")
    @CsvSource(
        "Month, month, 2026-11-01, 2026-11-30, 2026-11, 2026-10",
        "Quarter, quarter, 2026-10-01, 2026-12-31, 2026-Q4, 2026-Q3",
        "HalfYear, half_year, 2026-07-01, 2026-12-31, 2026-H2, 2026-H1",
    )
    fun `FR-COMP-06 a league of another type is asked for by its type, and the one before by its key`(
        kind: LeagueKind,
        type: String,
        startsOn: String,
        endsOn: String,
        period: String,
        before: String,
    ) = screensTest {
        val app = signedIn()
        server.on("GET", "/leagues") { request ->
            json(RUNNING_LEAGUE.copy(type = request.queryParameter("type")!!, startsOn = startsOn, endsOn = endsOn, period = period).json())
        }
        val model = leaguesOf(app)

        model.show(kind).join()

        assertEquals("type=$type&period=current", server.requests("GET", "/leagues").last().query)
        assertEquals(kind, model.state.value.kind)
        assertTrue(model.state.value.canGoBefore)

        model.before().join()

        assertEquals("type=$type&period=$before", server.requests("GET", "/leagues").last().query)
    }

    @ParameterizedTest(name = "FR-COMP-06 the week before the one that starts on {0} is {1}")
    @CsvSource(
        "2026-11-16, 2026-W46",
        // The first ISO week of 2027 begins on 4 January: the week before is the 53rd of 2026.
        "2027-01-04, 2026-W53",
        // The first ISO week of 2026 begins on 29 December 2025: the week before is the 52nd of 2025.
        "2025-12-29, 2025-W52",
        "2026-01-05, 2026-W01",
    )
    fun `FR-COMP-06 the week before is worked out from the date alone`(startsOn: String, before: String) = screensTest {
        val app = signedIn()
        server.on("GET", "/leagues") { json(RUNNING_LEAGUE.copy(startsOn = startsOn).json()) }
        val model = leaguesOf(app)

        model.before().join()

        assertEquals(listOf("current", before), server.requests("GET", "/leagues").map { it.queryParameter("period") })
    }

    @Test
    fun `FR-COMP-06 a period that has not begun for the user says so, and the way back stays`() = screensTest {
        val screen = open()

        // No league before this one: the server answers `league_not_found`.
        screen.model.before().join()

        assertEquals("There is no league for you in this period.", wordsOf(screen.state.announcement))
        assertNull(screen.state.loadError)
        assertEquals(emptyList<StandingRow>(), screen.state.rows)
        assertFalse(screen.state.canGoBefore)
        assertTrue(screen.state.canGoCurrent)

        screen.model.current().join()
        assertEquals("16 November to 22 November 2026", wordsOf(screen.state.announcement))
    }

    @Test
    fun `FR-COMP-07 the XP of the week are a ranking of their own`() = screensTest {
        val screen = open()
        server.on("GET", "/leagues/xp") { xpLeague(XpRow(1, BOB, false, 1320), XpRow(2, KIM, true, 140), XpRow(2, CAROL, false, 140)) }

        screen.model.show(LeagueKind.Xp).join()

        assertEquals(listOf("1. Bob 1,320 XP", "2. You 140 XP", "2. Carol 140 XP"), screen.state.rows.map { it.line() })
        assertEquals(text(StringKey.LeaguesXp, Amount(1320)), screen.state.rows[0].result)
        assertEquals(LeagueKind.Xp, screen.state.kind)
        assertNull(screen.state.period)
        // The XP are those of the running week: there is no "one before".
        assertFalse(screen.state.canGoBefore)
        assertEquals("XP say how active somebody was, not how much they smoked.", wordsOf(screen.state.note))
    }

    @Test
    fun `the league cannot be loaded - it says so and tries again when asked`() = screensTest {
        val app = signedIn()
        server.on("GET", "/leagues") { networkError() }
        val model = leaguesOf(app)

        assertEquals(text(StringKey.ProblemNoConnection), model.state.value.loadError)
        assertEquals(emptyList<StandingRow>(), model.state.value.rows)

        server.givenLeagues()
        model.retry().join()

        assertEquals(4, model.state.value.rows.size)
        assertNull(model.state.value.loadError)
    }

    @Test
    fun `FR-COMP-06 the answer to an earlier click does not replace the league that was asked for last`() = screensTest {
        val app = signedIn()
        val gate = Gate()
        server.on("GET", "/leagues") { request ->
            when (request.queryParameter("type")) {
                "month" -> {
                    gate.await()
                    json(RUNNING_LEAGUE.copy(type = "month", period = "2026-11", startsOn = "2026-11-01", endsOn = "2026-11-30").json())
                }
                "quarter" -> json(RUNNING_LEAGUE.copy(type = "quarter", period = "2026-Q4", startsOn = "2026-10-01", endsOn = "2026-12-31").json())
                else -> json(RUNNING_LEAGUE.json())
            }
        }
        val model = leaguesOf(app)

        val month = model.show(LeagueKind.Month)
        model.show(LeagueKind.Quarter).join()
        assertEquals("1 October to 31 December 2026", wordsOf(model.state.value.announcement))
        gate.open()
        month.join()

        assertEquals("1 October to 31 December 2026", wordsOf(model.state.value.announcement))
        assertEquals(LeagueKind.Quarter, model.state.value.kind)
    }

    @Test
    fun `FR-I18N-01 the leagues in German`() = screensTest {
        val screen = open(me = member(locale = Language.De))

        assertEquals("Ligen", wordsOf(text(StringKey.LeaguesTitle), "de"))
        assertEquals("Stand", wordsOf(text(StringKey.LeaguesStandings), "de"))
        val rows = screen.state.rows
        assertEquals("Bob vor dir", rows[0].line("de"))
        assertEquals("2. Du 50 % weniger", rows[1].line("de"))
        assertEquals("Carol hinter dir", rows[2].line("de"))
        assertEquals("16. November bis 22. November 2026", wordsOf(screen.state.announcement, "de"))
        assertEquals("Woche", wordsOf(text(LeagueKind.Week.words), "de"))
    }
}
