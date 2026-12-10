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
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.EntryData
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.KIM
import org.smokedetector.screens.testing.LeagueData
import org.smokedetector.screens.testing.XpRow
import org.smokedetector.screens.testing.givenLeagues
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.leaguesOf
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.queryParameter
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf
import org.smokedetector.screens.testing.xpLeague

// What the audit of the leagues screen found (3 December 2026), ported from web/src/app/leagues.audit.test.tsx, one
// test for each test there, in the same order.
//
// Adapted: the two NFR-09 tests about the live region. The region itself (one element, polite, in the page from the
// start) is the UI's; the model's part is that the dates and "no league in this period" are the one value
// `announcement`, empty while loading.

class LeaguesAuditTest {
    private val league = LeagueData(entries = listOf(EntryData(KIM, you = true, rank = 1, reductionPercent = 50), EntryData(BOB, standing = "behind")))

    private suspend fun Device.open(answers: Map<String, Any>, language: Language = Language.En): LeaguesModel {
        val app = signedIn(member(locale = language))
        server.givenLeagues(answers)

        return leaguesOf(app)
    }

    @Test
    fun `FR-COMP-06 a period says its year, and both years when it crosses one`() = screensTest {
        val model = open(mapOf(
            "current" to league.copy(period = "2027-W01", startsOn = "2027-01-04", endsOn = "2027-01-10"),
            "2026-W53" to league.copy(period = "2026-W53", startsOn = "2026-12-28", endsOn = "2027-01-03", final = true),
        ))
        assertEquals("4 January to 10 January 2027", wordsOf(model.state.value.announcement))

        model.before().join()

        assertEquals("28 December 2026 to 3 January 2027", wordsOf(model.state.value.announcement))
    }

    @Test
    fun `FR-COMP-08 a period that is over and has no final result is not called running`() = screensTest {
        // The server calls a league final only when a result is stored for the user.
        val model = open(mapOf(
            "current" to league,
            "2026-W46" to league.copy(period = "2026-W46", startsOn = "2026-11-09", endsOn = "2026-11-15", final = false),
        ))
        assertEquals(text(StringKey.LeaguesRunning), model.state.value.note)

        model.before().join()

        assertEquals("9 November to 15 November 2026", wordsOf(model.state.value.announcement))
        assertEquals(
            "This period is over. There is no final result for you: it is still being worked out, or you were not in it.",
            wordsOf(model.state.value.note),
        )
    }

    @Test
    fun `FR-I18N-01 the years in German`() = screensTest {
        val model = open(mapOf("current" to league.copy(period = "2026-W53", startsOn = "2026-12-28", endsOn = "2027-01-03")), Language.De)

        assertEquals("28. Dezember 2026 bis 3. Januar 2027", wordsOf(model.state.value.announcement, "de"))
    }

    @Test
    fun `NFR-09 which period is shown is said in the announcement, empty while the league is on its way`() = screensTest {
        val app = signedIn()
        val gate = Gate()
        server.on("GET", "/leagues") {
            gate.await()
            json(league.json())
        }
        val model = app.leagues(scope)

        val starting = model.start()
        assertTrue(model.state.value.loading)
        assertNull(model.state.value.announcement)
        gate.open()
        starting.join()

        assertFalse(model.state.value.loading)
        assertEquals("16 November to 22 November 2026", wordsOf(model.state.value.announcement))
    }

    @Test
    fun `NFR-09 a period without a league is said in the same announcement`() = screensTest {
        val model = open(mapOf("current" to league))
        assertNotNull(model.state.value.announcement)

        model.before().join()

        assertEquals(text(StringKey.LeaguesNotFound), model.state.value.announcement)
    }

    @Test
    fun `FR-COMP-08 a rank or a percentage of a friend in a running league is not shown, even if the server sent one`() = screensTest {
        val model = open(mapOf("current" to league.copy(entries = listOf(
            EntryData(KIM, you = true, rank = 2, reductionPercent = 50),
            EntryData(BOB, standing = "ahead", rank = 1, reductionPercent = 77),
        ))))

        val bob = model.state.value.rows[1]
        assertEquals(text(StringKey.LeaguesAhead), bob.result)
        assertNull(bob.rank)
        assertFalse(bob.toString().contains("77"), bob.toString())
        assertFalse(wordsOf(bob.result)!!.contains("%"))
    }

    @Test
    fun `FR-COMP-08 an own entry without a day says so, running and final`() = screensTest {
        val own = EntryData(KIM, you = true, smokeFreeDays = null, checkIns = null, countedDays = null)
        val model = open(mapOf(
            "current" to league.copy(entries = listOf(own, EntryData(BOB))),
            "2026-W46" to league.copy(period = "2026-W46", startsOn = "2026-11-09", endsOn = "2026-11-15", final = true, entries = listOf(EntryData(BOB, rank = 1, reductionPercent = 10), own)),
        ))
        assertEquals("No day counts yet", wordsOf(model.state.value.rows[0].result))
        assertTrue(model.state.value.rows[0].you)
        assertEquals("compared once you have a final day", wordsOf(model.state.value.rows[1].result))

        model.before().join()

        assertEquals("No day counted", wordsOf(model.state.value.rows[1].result))
        assertTrue(model.state.value.rows[1].you)
    }

    @Test
    fun `FR-COMP-06 alone in a league, the way to the friends is offered`() = screensTest {
        val app = signedIn()
        server.givenLeagues(mapOf("current" to league.copy(entries = listOf(EntryData(KIM, you = true, rank = 1, reductionPercent = 50)))))
        val model = leaguesOf(app)

        assertTrue(model.state.value.alone)
        assertEquals("Nobody to compare with yet.", wordsOf(text(StringKey.LeaguesAlone)))
        // "Add friends" is the main menu's way there.
        app.openMain(MainTab.Friends)
        assertEquals(Route.Friends, app.route.value)
    }

    @Test
    fun `FR-COMP-06 with a friend in the league nothing is said about adding friends`() = screensTest {
        val model = open(mapOf("current" to league))

        assertFalse(model.state.value.alone)
    }

    @ParameterizedTest(name = "FR-COMP-06 without a plan the league says what is missing ({0})")
    @CsvSource(
        "en, 'Set up your plan first: a league needs it.'",
        "de, 'Richte zuerst deinen Plan ein: Eine Liga braucht ihn.'",
    )
    fun `FR-COMP-06 without a plan the league says what is missing`(language: String, words: String) = screensTest {
        val model = open(mapOf("current" to problem(409, "plan_required")), if (language == "de") Language.De else Language.En)

        assertEquals(text(StringKey.LeaguesProblemPlanRequired), model.state.value.loadError)
        assertEquals(words, wordsOf(model.state.value.loadError, language))
    }

    @Test
    fun `FR-COMP-07 the XP of the week cannot be loaded - it says so, and tries the XP again when asked`() = screensTest {
        val model = open(mapOf("current" to league))
        val fail = java.util.concurrent.atomic.AtomicBoolean(true)
        server.on("GET", "/leagues/xp") { if (fail.get()) problem(503, "service_unavailable") else xpLeague(XpRow(1, KIM, true, 140)) }

        model.show(LeagueKind.Xp).join()

        assertEquals(text(StringKey.ProblemServer), model.state.value.loadError)
        assertEquals(emptyList<StandingRow>(), model.state.value.rows)

        fail.set(false)
        model.retry().join()

        assertEquals(listOf(text(StringKey.LeaguesRank, 1)), model.state.value.rows.map { it.rank })
        assertEquals("140 XP", wordsOf(model.state.value.rows.single().result))
        assertTrue(model.state.value.rows.single().you)
        assertNull(model.state.value.loadError)
    }

    @Test
    fun `FR-COMP-06 a late failure of an earlier click does not replace the league that was asked for last`() = screensTest {
        val app = signedIn()
        val gate = Gate()
        server.on("GET", "/leagues") { request ->
            when (request.queryParameter("type")) {
                "month" -> {
                    gate.await()
                    problem(503, "service_unavailable")
                }
                "quarter" -> json(league.copy(type = "quarter", period = "2026-Q4", startsOn = "2026-10-01", endsOn = "2026-12-31").json())
                else -> json(league.json())
            }
        }
        val model = leaguesOf(app)

        val month = model.show(LeagueKind.Month)
        model.show(LeagueKind.Quarter).join()
        gate.open()
        month.join()

        assertNull(model.state.value.loadError)
        assertEquals("1 October to 31 December 2026", wordsOf(model.state.value.announcement))
    }
}
