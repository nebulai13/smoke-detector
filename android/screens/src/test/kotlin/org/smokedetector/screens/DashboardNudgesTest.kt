package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.TODAY
import org.smokedetector.screens.testing.checkInAnswer
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.event
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.words

// Who nudged the user, on the dashboard (SRS FR-SOC-03; HLD §6.2 "Nudges on the dashboard"), ported from the dashboard
// parts of web/src/app/nudges.test.tsx ("who nudged the user", all six) and web/src/app/social.audit.test.tsx ("who
// nudged the user: what the audit found", both), in the same order. Nudging a friend belongs to the friends screen (a
// later slice), and so do the other tests of those files.
//
// Adapted: the region "Nudges" is `state.nudges` (no region without a nudge: the list is empty); `visibilitychange` is
// the auto sync's `cameToFront`.

class DashboardNudgesTest {
    // --- web/src/app/nudges.test.tsx, "who nudged the user" ---

    @Test
    fun `FR-SOC-03 the dashboard says who nudged, the first one first`() = dashboardTest {
        val opened = open(nudges = listOf(CAROL, BOB))

        assertEquals(listOf(text(StringKey.DashboardNudgedBy, "Carol"), text(StringKey.DashboardNudgedBy, "Bob")), opened.state.nudges)
        assertEquals(listOf("Carol nudged you to check in.", "Bob nudged you to check in."), opened.state.nudges.map { words(it) })
    }

    @Test
    fun `FR-SOC-03 without a nudge there is nothing about nudges`() = dashboardTest {
        val opened = open(nudges = emptyList())

        assertEquals(emptyList<Text>(), opened.state.nudges)
    }

    @Test
    fun `FR-SOC-03 nudges that cannot be loaded cost nothing - the dashboard is there, without a complaint`() = dashboardTest {
        val account = givenSomebodyWithADashboard()
        server.on("GET", "/nudges") { problem(503, "service_unavailable") }

        val opened = openApp(account)

        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)
        assertEquals(emptyList<Text>(), opened.state.nudges)
        assertNull(opened.state.message)
        assertNull(opened.state.loadError)
    }

    @Test
    fun `FR-SOC-03 after the check-in the nudges are gone`() = dashboardTest {
        val opened = open(nudges = listOf(BOB))
        server.on("POST", "/days/{date}/check-in") {
            val checked = day(checkedIn = true)
            opened.account.setDashboard(checked)
            opened.account.nudges = emptyList()
            checkInAnswer(checked, listOf(event("checked_in")))
        }
        assertEquals(1, opened.state.nudges.size)

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(emptyList<Text>(), opened.state.nudges)
    }

    @Test
    fun `FR-SOC-03 a day that is checked in shows no nudge, whatever the server says`() = dashboardTest {
        val opened = open(today = day(date = TODAY, checkedIn = true), nudges = listOf(BOB))

        assertEquals(emptyList<Text>(), opened.state.nudges)
    }

    @Test
    fun `FR-SOC-03 in German`() = dashboardTest {
        val opened = open(me = member(locale = Language.De), nudges = listOf(BOB))

        assertEquals(listOf("Bob hat dich angestupst: Zeit für den Check-in."), opened.state.nudges.map { words(it, "de") })
    }

    // --- web/src/app/social.audit.test.tsx, "who nudged the user: what the audit found" ---

    @Test
    fun `FR-SOC-03 coming back to the app asks for the nudges again`() = dashboardTest {
        val opened = open(nudges = emptyList())
        assertEquals(emptyList<Text>(), opened.state.nudges)

        opened.account.nudges = listOf(BOB)
        triggers.cameToFront.emit(Unit)

        eventually { opened.state.nudges == listOf(text(StringKey.DashboardNudgedBy, "Bob")) }
    }

    @Test
    fun `FR-SOC-03 a nudge of yesterday is not shown on a new day, even when the nudges cannot be asked again`() = dashboardTest {
        val opened = open(nudges = listOf(BOB))
        assertEquals(1, opened.state.nudges.size)

        // The next day begins while the app is in the background, and the nudges do not answer.
        opened.account.setDashboard(day(date = "2026-12-03", count = 0, remaining = 5))
        opened.account.nudgesFail = true
        triggers.cameToFront.emit(Unit)

        eventually { opened.state.count == text(StringKey.DashboardCount, 0, 5) }
        // In the same change of the state as the new day, not a moment later.
        assertEquals(emptyList<Text>(), opened.state.nudges)
    }
}
