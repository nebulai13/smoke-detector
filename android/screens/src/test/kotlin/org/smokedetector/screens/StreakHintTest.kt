package org.smokedetector.screens

import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Home
import org.smokedetector.screens.testing.Opened
import org.smokedetector.screens.testing.TWO_DAYS_AGO
import org.smokedetector.screens.testing.YESTERDAY
import org.smokedetector.screens.testing.checkInAnswer
import org.smokedetector.screens.testing.checkInDate
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.event
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.progress
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.words

// A check-in of an earlier day whose streak a later open day has ended (SRS FR-GAME-06; decided by the owner on
// 2026-12-09), ported from web/src/app/streak-hint.test.tsx, one test for each there, in the same order: the server
// leaves the streak out of what the day celebrates, and the celebration says which day is still open and that checking
// it in keeps the streak. "Yesterday" is the day before the server's today, never the device's.
//
// Adapted: "in the region that is read out" is the celebration's last line (the UI's status region reads all of them).

class StreakHintTest {
    private val noStreak = listOf(event("checked_in"), event("under_limit_day", 4))
    private val withStreak = noStreak + event("streak_extended", 4)

    private suspend fun Home.checkInTheDayBeforeYesterday(events: List<JsonObject>, yesterdayCheckedIn: Boolean = false, me: Me = member()): Opened {
        val opened = open(
            me = me,
            earlierDays = listOf(day(date = TWO_DAYS_AGO, count = 2, remaining = 3), day(date = YESTERDAY, count = 1, remaining = 4, checkedIn = yesterdayCheckedIn)),
        )
        server.on("POST", "/days/{date}/check-in") { request ->
            checkInAnswer(
                day(date = request.checkInDate(), count = 2, remaining = 3, checkedIn = true),
                events,
                progress(checkInStreak = Streak(if (events == noStreak) 0 else 4, 9)),
            )
        }
        opened.dashboard.checkIn(TWO_DAYS_AGO).join()

        return opened
    }

    @Test
    fun `FR-GAME-06 says that yesterday is still open and that checking it in keeps the streak`() = dashboardTest {
        val opened = checkInTheDayBeforeYesterday(noStreak)

        val celebration = opened.state.celebration!!
        assertEquals(
            listOf(text(StringKey.EventCheckedIn), plural(PluralKey.EventUnderLimitDay, 4), text(StringKey.DashboardStreakEndedYesterday)),
            celebration.lines,
        )
        assertEquals(
            "Yesterday is not checked in yet, and that ended your check-in streak. Check in yesterday while it is open, and the streak goes on.",
            words(celebration.lines.last()),
        )
        assertFalse(DayEventType.StreakExtended in celebration.events)
        // The way to do it is still there.
        assertEquals(listOf(text(StringKey.DashboardCheckInYesterday)), opened.state.openDays.map { it.checkInLabel })
    }

    @Test
    fun `FR-GAME-06 says nothing of the kind when the day celebrates its streak`() = dashboardTest {
        val opened = checkInTheDayBeforeYesterday(withStreak)

        val lines = opened.state.celebration!!.lines
        assertTrue(plural(PluralKey.EventStreakExtended, 4) in lines, "$lines")
        assertEquals("Check-in streak: 4 days.", words(lines.last()))
        assertFalse(text(StringKey.DashboardStreakEndedYesterday) in lines)
    }

    @Test
    fun `FR-GAME-06 says nothing of the kind when no later day is open and not checked in`() = dashboardTest {
        // No streak in the answer for another reason (an app from before, a server that says less): nothing to point at.
        val opened = checkInTheDayBeforeYesterday(noStreak, yesterdayCheckedIn = true)

        assertEquals(listOf(text(StringKey.EventCheckedIn), plural(PluralKey.EventUnderLimitDay, 4)), opened.state.celebration!!.lines)
    }

    @Test
    fun `FR-ACC-09 in German`() = dashboardTest {
        val opened = checkInTheDayBeforeYesterday(noStreak, me = member(locale = Language.De))

        assertEquals(
            "Für gestern fehlt noch der Check-in, und das hat deine Check-in-Serie beendet. Hol ihn nach, solange der Tag offen ist, dann läuft die Serie weiter.",
            words(opened.state.celebration!!.lines.last(), "de"),
        )
    }
}
