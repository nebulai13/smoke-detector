package org.smokedetector.screens

import kotlinx.coroutines.delay
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.TODAY
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.text

// Tests of the dashboard that the web suite has no counterpart for (slice 2): what the app does where a phone differs
// from a browser tab (android/README.md, "Slice 2").

class DashboardNativeTest {
    @Test
    fun `FR-LOG-02 the logs of the offline start are sent when the dashboard of the same account opens`() = dashboardTest {
        // Moved here from OfflineStartTest ("…the app opens and the logs wait for it"): the start of the app sends
        // nothing, the dashboard's first sync does.
        val me = member()
        device.lastAccount.userId = me.id
        device.givenNoConnection()
        val app = device.app()
        app.start().join()
        assertEquals(Route.OfflineStart(), app.route.value)
        app.offlineStart.value!!.log().join()

        val account = givenSomebodyWithADashboard(me)
        val sync = givenLogsAreAccepted(account)
        app.tryAgain().join()
        assertEquals(1, device.logbooks.pendingOf(me.id))
        val opened = openApp(account, app)

        assertEquals(listOf("cigarette"), sync.items.map { it["productType"].toString().trim('"') })
        assertEquals(0, device.logbooks.pendingOf(me.id))
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        assertNull(opened.state.waiting)
    }

    @Test
    fun `FR-LOG-04 when the date may have changed, the day is asked again, and a new date of the server brings its own days and nudges`() = dashboardTest {
        // The UI calls dayMayHaveChanged on ACTION_DATE_CHANGED and when the screen resumes. What "today" and
        // "yesterday" are is the server's word: the new date comes from its answer.
        val opened = open(nudges = listOf(BOB))
        assertEquals(listOf("from=2026-11-30&to=2026-12-01"), opened.account.daysAsked)

        opened.account.setDashboard(day(date = "2026-12-03", count = 0, remaining = 5))
        opened.account.earlierDays = listOf(day(date = TODAY, count = 3, remaining = 2))
        opened.account.nudgesFail = true
        opened.dashboard.dayMayHaveChanged().join()

        assertEquals(text(StringKey.DashboardCount, 0, 5), opened.state.count)
        assertEquals(listOf("from=2026-11-30&to=2026-12-01", "from=2026-12-01&to=2026-12-02"), opened.account.daysAsked)
        // 2 December is yesterday now, and its nudges were of that day.
        assertEquals(
            listOf(OpenDay(TODAY, yesterday = true, text = text(StringKey.DashboardOpenYesterday, 3, 5), checkInLabel = text(StringKey.DashboardCheckInYesterday))),
            opened.state.openDays,
        )
        assertEquals(emptyList<Text>(), opened.state.nudges)
        assertEquals(true, opened.state.canCheckIn)
    }

    @Test
    fun `FR-LOG-04 a date change the server does not see yet changes nothing - the device's clock decides nothing`() = dashboardTest {
        val opened = open(nudges = listOf(BOB))
        val before = opened.account.dashboardRequests.get()

        // The device says the date changed (its clock, or its zone); the server's today is still 2 December.
        opened.dashboard.dayMayHaveChanged().join()

        assertEquals(before + 1, opened.account.dashboardRequests.get())
        assertEquals(TODAY, opened.state.today!!.date)
        assertEquals(listOf("from=2026-11-30&to=2026-12-01"), opened.account.daysAsked)
        assertEquals(listOf(text(StringKey.DashboardNudgedBy, "Bob")), opened.state.nudges)
    }

    @Test
    fun `NFR-03 a dashboard that is closed sends nothing more and asks nothing more`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        val before = opened.account.dashboardRequests.get()

        opened.dashboard.close()
        val sync = givenLogsAreAccepted(opened.account)
        triggers.connectionBack.emit(Unit)
        triggers.cameToFront.emit(Unit)
        delay(150)

        assertEquals(0, sync.items.size)
        assertEquals(before, opened.account.dashboardRequests.get())
        // The log is not lost: it waits for the next dashboard of this account.
        assertEquals(1, device.logbooks.pendingOf(opened.account.me.id))
    }

    @Test
    fun `FR-PLAN-01 a dashboard that says there is no plan leads to the onboarding`() = dashboardTest {
        // Moved here from OnboardingTest ("an account that turns out to have no plan when the dashboard is asked
        // for"), which calls AppModel.accountHasNoPlan itself: here the dashboard's 409 plan_required does.
        val account = givenSomebodyWithADashboard()
        server.on("GET", "/me/dashboard") { org.smokedetector.screens.testing.problem(409, "plan_required") }

        val opened = openApp(account)

        assertEquals(Route.Onboarding, opened.app.route.value)
    }
}
