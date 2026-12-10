package org.smokedetector.screens

import kotlinx.coroutines.delay
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.StorageBroken
import org.smokedetector.screens.testing.TODAY
import org.smokedetector.screens.testing.YESTERDAY
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor
import org.smokedetector.screens.testing.words

// What an audit of the dashboard found on 2026-12-02 (HLD §6.2 "Changed after an audit"), ported from
// web/src/app/dashboard.audit.test.tsx: one test for each test there that a screen model can check, in the same order.
//
// Dropped (the UI's, in the hand checks of android/README.md): "NFR-09: the count is read out when it changes, as a
// whole" (a live region; the model gives the count as one text), "NFR-09: taking a log back leaves the focus on the big
// button", "NFR-09: the question before logging out keeps the keyboard inside, and gives the focus back" (a dialog: the
// model's part, that staying keeps the session, is in DashboardTest).
// Adapted: "Escape closes the list" is `closeProducts` (the back button, or Escape on a keyboard), the focus is the UI's;
// "somebody else signed in in another tab" is the session's token becoming another account's (a phone has no tabs);
// "a browser that keeps no data" is a logbook the device cannot open (storage broken or full), with words of the app.

class DashboardAuditTest {
    @Test
    fun `FR-LOG-01 the tap counts before the server has answered`() = dashboardTest {
        val opened = open()
        val gate = Gate()
        val sync = givenLogsAreAccepted(opened.account, gate)

        val logging = opened.dashboard.log()

        // The answer is held back until the gate opens.
        eventually { opened.state.count == text(StringKey.DashboardCount, 4, 5) }
        assertEquals(0, sync.items.size)
        gate.open()
        logging.join()
        assertEquals(1, sync.items.size)
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
    }

    @Test
    fun `NFR-09 choosing another product closes the list, and the back button closes it too`() = dashboardTest {
        val opened = open()
        givenLogsAreAccepted(opened.account)

        opened.dashboard.toggleProducts()
        opened.dashboard.closeProducts()

        assertFalse(opened.state.productsOpen)
        assertEquals(emptyList<ProductType>(), opened.state.otherProducts)
        assertEquals(ProductType.Cigarette, opened.state.product)

        opened.dashboard.toggleProducts()
        opened.dashboard.log(ProductType.Vape).join()

        assertFalse(opened.state.productsOpen)
        assertEquals(ProductType.Vape, opened.state.product)
    }

    @Test
    fun `NFR-03 when the session's token becomes somebody else's, it never carries this account's logs`() = dashboardTest {
        val anna = member()
        val bob = member(displayName = "Bob")
        val opened = open(me = anna)
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)

        // The session's next access token is Bob's (on a phone: another account signed in on this device).
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(bob.id), "refresh-3") }
        val sync = givenLogsAreAccepted(opened.account)
        device.services.session.refresh()
        triggers.connectionBack.emit(Unit)

        // Nothing of Anna went out, and her log still waits in her logbook.
        delay(100)
        assertEquals(0, sync.items.size)
        assertEquals(1, device.logbooks.pendingOf(anna.id))

        // Anna is back: her log goes out, with her token.
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(anna.id), "refresh-4") }
        device.services.session.refresh()
        triggers.connectionBack.emit(Unit)

        eventually { sync.items.size == 1 }
        assertEquals("Bearer ${tokenFor(anna.id)}", sync.authorizations[0])
    }

    @Test
    fun `NFR-03 a device that cannot keep the logs says so when a log is made, and logging out still works`() = dashboardTest {
        val broken = DeviceMemory(device.lastAccount, Logbooks { throw StorageBroken("open the logbook") }, device.accountData)
        val account = givenSomebodyWithADashboard()
        val opened = openApp(account, AppModel(device.services, broken, device.scope, device.connectionBack))
        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)

        opened.dashboard.log().join()

        assertEquals(text(StringKey.DashboardCannotKeepLogs), opened.state.message)
        // Not counted: what cannot be kept is not shown as logged.
        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)

        server.on("POST", "/auth/logout") { noContent() }
        opened.dashboard.logOut().join()

        assertEquals(Route.Login, opened.app.route.value)
    }

    @Test
    fun `FR-LOG-07 a reason this version does not know is said in general words, not shown raw`() = dashboardTest {
        val opened = open()
        givenLogsAreRefused("something_new")

        opened.dashboard.log().join()

        eventually { opened.state.rejections.isNotEmpty() }
        assertEquals(text(StringKey.RejectionUnknown), opened.state.rejections.single().text)
        assertEquals("A log was not counted.", words(opened.state.rejections.single().text))
    }

    @Test
    fun `FR-LOG-04 an earlier day that became final meanwhile is taken out of "Still open"`() = dashboardTest {
        val opened = open(earlierDays = listOf(day(date = YESTERDAY, count = 6, remaining = 0)))
        server.on("POST", "/days/{date}/check-in") { problem(409, "day_finalized") }
        assertEquals(listOf(YESTERDAY), opened.state.openDays.map { it.date })

        opened.dashboard.checkIn(YESTERDAY).join()

        assertEquals(text(StringKey.DashboardDayClosed), opened.state.message)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)
    }

    @ParameterizedTest(name = "FR-LOG-04 {0} is said as what it is, not as \"try again\"")
    @ValueSource(strings = ["day_in_future", "day_before_start"])
    fun `FR-LOG-04 a day that cannot be checked in is said as what it is, not as "try again"`(type: String) = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { problem(409, type) }

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(text(StringKey.DashboardCannotCheckIn), opened.state.message)
        assertEquals("This day cannot be checked in.", words(opened.state.message))
        assertTrue(opened.state.canCheckIn)
    }

    @Test
    fun `FR-PLAN-01 a check-in that says there is no plan leads to the onboarding`() = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { problem(409, "plan_required") }

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(Route.Onboarding, opened.app.route.value)
    }
}
