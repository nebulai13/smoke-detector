package org.smokedetector.screens

import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.smokedetector.core.logging.DayStatus
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.TODAY
import org.smokedetector.screens.testing.TWO_DAYS_AGO
import org.smokedetector.screens.testing.YESTERDAY
import org.smokedetector.screens.testing.checkInAnswer
import org.smokedetector.screens.testing.checkInDate
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.event
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.progress
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.words
import java.util.concurrent.CopyOnWriteArrayList

// The dashboard (SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06, NFR-03; HLD §6.2 "The dashboard: counting", "The check-in",
// "The progress", "Logging out with logs waiting"), ported from web/src/app/dashboard.test.tsx: one test for each test
// there (an `it.each` is one parameterized test), in the same order, on the screen model with the fake server.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - What the web reads on the page is read in the state: the texts as keys with their arguments, and where the words
//   matter (the singular, German) also as the words of strings.xml (`words`).
// - The heading "Today", the page title and the labels of the regions are the UI's static words.
// - The browser's `online` event is the auto sync's `connectionBack`, `visibilitychange` its `cameToFront`.
// - The modal question before logging out is a state (`logoutQuestion`) with two actions.
// - "The app is opened the next time": the dashboard is closed and a new app model starts on the same device.
// - FR-I18N-01: German numbers ("12.500") are formatted by the UI.

class DashboardTest {
    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.content

    @Test
    fun `FR-LOG-05 shows today's count against the limit and what is left`() = dashboardTest {
        val opened = open()

        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)
        assertEquals(plural(PluralKey.DashboardLeft, 2), opened.state.countWords)
        assertEquals("3 of 5", words(opened.state.count))
        assertEquals("2 left for today", words(opened.state.countWords))
    }

    @Test
    fun `FR-LOG-05 with nothing left it says so without blame`() = dashboardTest {
        val opened = open(today = day(count = 5, remaining = 0))

        assertEquals(text(StringKey.DashboardCount, 5, 5), opened.state.count)
        assertEquals(text(StringKey.DashboardAtLimit), opened.state.countWords)
        assertNull(opened.state.message)
    }

    @Test
    fun `FR-LOG-06 over the limit it stays neutral and encouraging, and is no alarm`() = dashboardTest {
        val opened = open(today = day(count = 7, remaining = 0))

        assertEquals(text(StringKey.DashboardCount, 7, 5), opened.state.count)
        assertEquals(text(StringKey.DashboardOver), opened.state.countWords)
        assertEquals("Over your limit today. It happens: tomorrow is a new day.", words(opened.state.countWords))
        assertNull(opened.state.message)
    }

    @Test
    fun `FR-LOG-05 a limit of 0 (a day without) is said as such`() = dashboardTest {
        val opened = open(today = day(count = 0, limit = 0, remaining = 0))

        assertEquals(text(StringKey.DashboardCount, 0, 0), opened.state.count)
        assertEquals(text(StringKey.DashboardSmokeFree), opened.state.countWords)
    }

    @Test
    fun `FR-LOG-01 one tap logs one of the product of the plan, and the count follows`() = dashboardTest {
        val opened = open()
        val sync = givenLogsAreAccepted(opened.account)
        assertEquals(ProductType.Cigarette, opened.state.product)

        opened.dashboard.log().join()

        assertEquals(1, sync.items.size)
        val item = sync.items[0]
        assertEquals(setOf("id", "smokedAt", "productType", "count"), item.keys)
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(item.string("id")!!))
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$").matches(item.string("smokedAt")!!))
        assertEquals("cigarette", item.string("productType"))
        assertEquals("1", item.string("count"))
        assertNull(opened.state.waiting)
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        assertEquals(plural(PluralKey.DashboardLeft, 1), opened.state.countWords)
    }

    @Test
    fun `FR-LOG-01 the count shown after a log is the one the server answers with`() = dashboardTest {
        val opened = open()
        // Two more were logged on the other phone meanwhile: the server has six with this one.
        val sync = givenLogsAreAccepted(opened.account)
        opened.account.today = day(count = 5, remaining = 0)

        opened.dashboard.log().join()

        assertEquals(1, sync.items.size)
        assertEquals(text(StringKey.DashboardCount, 6, 5), opened.state.count)
        assertEquals(text(StringKey.DashboardOver), opened.state.countWords)
    }

    @Test
    fun `FR-LOG-01 two quick taps are two logs with ids of their own`() = dashboardTest {
        val opened = open()
        val sync = givenLogsAreAccepted(opened.account)

        listOf(opened.dashboard.log(), opened.dashboard.log()).joinAll()

        eventually { sync.items.size == 2 }
        assertEquals(2, sync.items.map { it.string("id") }.toSet().size)
        eventually { opened.state.count == text(StringKey.DashboardCount, 5, 5) }
    }

    @Test
    fun `FR-LOG-01 another product is two taps away, and is the one of the big button from then on`() = dashboardTest {
        val opened = open()
        val sync = givenLogsAreAccepted(opened.account)

        opened.dashboard.toggleProducts()
        opened.dashboard.log(ProductType.Vape).join()

        assertEquals(listOf("vape"), sync.items.map { it.string("productType") })
        assertEquals("1", sync.items[0].string("count"))
        // The list closes, and the big button is the vape now.
        assertFalse(opened.state.productsOpen)
        assertEquals(emptyList<ProductType>(), opened.state.otherProducts)
        assertEquals(ProductType.Vape, opened.state.product)

        // Also when the app is opened the next time, for this account.
        opened.dashboard.close()
        val again = openApp(givenSomebodyWithADashboard(opened.account.me))
        assertEquals(ProductType.Vape, again.state.product)
    }

    @Test
    fun `FR-LOG-01 the list of products offers every other product of the contract and can be closed`() = dashboardTest {
        val opened = open()
        assertFalse(opened.state.productsOpen)

        opened.dashboard.toggleProducts()

        assertTrue(opened.state.productsOpen)
        assertEquals(
            listOf(ProductType.Rolled, ProductType.Cigar, ProductType.Pipe, ProductType.Shisha, ProductType.Vape, ProductType.HeatedTobacco, ProductType.Other),
            opened.state.otherProducts,
        )
        opened.dashboard.toggleProducts()
        assertFalse(opened.state.productsOpen)
        assertEquals(emptyList<ProductType>(), opened.state.otherProducts)
    }

    @Test
    fun `FR-LOG-01 the product of one account is not the product of the next one on this device`() = dashboardTest {
        val first = open()
        givenLogsAreAccepted(first.account)
        first.dashboard.toggleProducts()
        first.dashboard.log(ProductType.Pipe).join()
        assertEquals(ProductType.Pipe, first.state.product)
        first.dashboard.close()

        val next = openApp(givenSomebodyWithADashboard(member()))

        assertEquals(ProductType.Cigarette, next.state.product)
    }

    @Test
    fun `FR-LOG-02 without a connection the log counts at once and waits to be sent`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()

        listOf(opened.dashboard.log(), opened.dashboard.log()).joinAll()

        assertEquals(text(StringKey.DashboardCount, 5, 5), opened.state.count)
        eventually { opened.state.waiting == plural(PluralKey.DashboardWaiting, 2) }
        // Waiting is nothing the user did wrong.
        assertNull(opened.state.message)

        // The connection comes back: the device says so, and the logs go out without a tap.
        val sync = givenLogsAreAccepted(opened.account)
        triggers.connectionBack.emit(Unit)

        eventually { sync.items.size == 2 }
        eventually { opened.state.waiting == null }
        assertEquals(text(StringKey.DashboardCount, 5, 5), opened.state.count)
    }

    @Test
    fun `FR-LOG-02 one waiting log is said in the singular`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()

        opened.dashboard.log().join()

        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        assertEquals("1 log waiting to be sent", words(opened.state.waiting))
    }

    @Test
    fun `NFR-03 a log that could not be sent goes out when the app is opened the next time`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        opened.dashboard.close()

        // The next visit: the server knows three, the log of the last visit makes four.
        val account = givenSomebodyWithADashboard(opened.account.me)
        val sync = givenLogsAreAccepted(account)
        val again = openApp(account)

        assertEquals(listOf("cigarette"), sync.items.map { it.string("productType") })
        assertEquals("1", sync.items[0].string("count"))
        eventually { again.state.count == text(StringKey.DashboardCount, 4, 5) }
        assertNull(again.state.waiting)
    }

    @Test
    fun `FR-LOG-02 a server that fails keeps the log waiting, and says nothing alarming`() = dashboardTest {
        val opened = open()
        server.on("POST", "/logs/sync") { problem(503, "service_unavailable") }

        opened.dashboard.log().join()

        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        assertNull(opened.state.message)
    }

    @Test
    fun `FR-LOG-03 the log just made can be taken back`() = dashboardTest {
        val opened = open()
        val sync = givenLogsAreAccepted(opened.account)
        assertFalse(opened.state.canUndo)

        opened.dashboard.log().join()
        assertEquals(1, sync.items.size)
        assertTrue(opened.state.canUndo)
        opened.dashboard.undo().join()

        assertEquals(2, sync.items.size)
        assertEquals(mapOf("id" to sync.items[0].string("id"), "deleted" to "true"), sync.items[1].mapValues { (it.value as JsonPrimitive).content })
        eventually { opened.state.count == text(StringKey.DashboardCount, 3, 5) }
        // One log, one undo.
        assertFalse(opened.state.canUndo)
    }

    @Test
    fun `FR-LOG-03 a log whose sending failed is taken back with a deletion, because the request may have arrived`() = dashboardTest {
        // HLD §6.1: a log counts as sent from the moment its batch leaves. The tap tried to send it, so the server may
        // have it: taking it back must tell the server.
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)

        opened.dashboard.undo().join()

        eventually { opened.state.count == text(StringKey.DashboardCount, 3, 5) }
        assertFalse(opened.state.canUndo)
        val sync = givenLogsAreAccepted(opened.account)
        triggers.connectionBack.emit(Unit)
        eventually { sync.items.size == 1 }
        // The deletion alone: the log it replaces in the outbox is never sent again.
        assertEquals(setOf("id", "deleted"), sync.items[0].keys)
        assertEquals("true", sync.items[0].string("deleted"))
        eventually { opened.state.waiting == null }
        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)
    }

    @ParameterizedTest(name = "FR-LOG-07 a log the server refuses ({0}) is explained, and the count is the server''s")
    @CsvSource(
        "day_finalized, RejectionDayFinalized, 'A log was not counted: its day is already closed.'",
        "in_future, RejectionInFuture, 'A log was not counted: its time lies in the future. Is the clock of this device right?'",
        "before_start, RejectionBeforeStart, 'A log was not counted: it is from before your plan began.'",
        "day_full, RejectionDayFull, 'A log was not counted: that day is full.'",
        "not_yours, RejectionNotYours, 'A log was not counted. Please log it again.'",
    )
    fun `FR-LOG-07 a log the server refuses is explained, and the count is the server's`(reason: String, key: String, english: String) = dashboardTest {
        val opened = open()
        val sync = givenLogsAreRefused(reason)
        val before = opened.account.dashboardRequests.get()

        opened.dashboard.log().join()

        val id = sync.items.single().string("id")!!
        eventually { opened.state.rejections.isNotEmpty() }
        assertEquals(listOf(RejectionNote(id, text(StringKey.valueOf(key)))), opened.state.rejections)
        assertEquals(english, words(opened.state.rejections[0].text))
        // Nothing came back about today: the dashboard is asked again.
        eventually { opened.account.dashboardRequests.get() > before }
        eventually { opened.state.count == text(StringKey.DashboardCount, 3, 5) }
        assertNull(opened.state.waiting)
        // A refused log cannot be taken back.
        assertFalse(opened.state.canUndo)
    }

    @Test
    fun `FR-LOG-07 the explanation stays until it is dismissed, also over a restart`() = dashboardTest {
        val opened = open()
        givenLogsAreRefused("day_finalized")
        opened.dashboard.log().join()
        eventually { opened.state.rejections.size == 1 }
        opened.dashboard.close()

        val again = openApp(givenSomebodyWithADashboard(opened.account.me))
        val notice = again.state.rejections.single()
        assertEquals(text(StringKey.RejectionDayFinalized), notice.text)

        again.dashboard.dismiss(notice.id).join()

        assertEquals(emptyList<RejectionNote>(), again.state.rejections)
        again.dashboard.close()
        val third = openApp(givenSomebodyWithADashboard(opened.account.me))
        assertEquals(emptyList<RejectionNote>(), third.state.rejections)
    }

    @Test
    fun `FR-GAME-06 shows streaks, freezes, XP and level`() = dashboardTest {
        val opened = open()

        assertEquals(
            ProgressView(
                checkInStreak = plural(PluralKey.ProgressDays, 3),
                underLimitStreak = plural(PluralKey.ProgressDays, 2),
                freezes = 1,
                level = 2,
                xp = 140,
                xpIntoLevel = 40,
                xpForNextLevel = 150,
                note = null,
            ),
            opened.state.progress,
        )
        assertEquals("3 days", words(opened.state.progress!!.checkInStreak))
    }

    @Test
    fun `FR-GAME-06 a streak of one day is a day, and numbers that are not final say so`() = dashboardTest {
        val opened = open(progress = progress(checkInStreak = Streak(1, 1), provisional = true))
        val progress = opened.state.progress!!

        assertEquals(plural(PluralKey.ProgressDays, 1), progress.checkInStreak)
        assertEquals("1 day", words(progress.checkInStreak))
        assertEquals(text(StringKey.ProgressProvisional), progress.note)
        assertEquals("These numbers can still change until your last days are final.", words(progress.note))
    }

    @Test
    fun `FR-LOG-04 "Done for today" checks the day in and shows what it gives`() = dashboardTest {
        val opened = open()
        val checkedIn = CopyOnWriteArrayList<String>()
        server.on("POST", "/days/{date}/check-in") { request ->
            checkedIn += request.checkInDate()
            checkInAnswer(
                day(checkedIn = true),
                listOf(event("checked_in"), event("under_limit_day", 3), event("streak_extended", 4), event("level_up", 3)),
                progress(checkInStreak = Streak(4, 9), underLimitStreak = Streak(3, 4), provisional = true),
            )
        }
        assertTrue(opened.state.canCheckIn)

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(listOf(TODAY), checkedIn)
        val celebration = opened.state.celebration!!
        assertEquals(TODAY, celebration.date)
        // In the order to play them: the UI plays the sound and the haptics of each.
        assertEquals(listOf(DayEventType.CheckedIn, DayEventType.UnderLimitDay, DayEventType.StreakExtended, DayEventType.LevelUp), celebration.events)
        assertEquals(
            listOf(text(StringKey.EventCheckedIn), plural(PluralKey.EventUnderLimitDay, 3), plural(PluralKey.EventStreakExtended, 4), text(StringKey.EventLevelUp, 3)),
            celebration.lines,
        )
        assertEquals(
            listOf("Checked in.", "Under your limit: 3 days in a row.", "Check-in streak: 4 days.", "Level 3!"),
            celebration.lines.map { words(it) },
        )
        assertFalse(opened.state.canCheckIn)
        assertTrue(opened.state.checkedIn)
        assertEquals(plural(PluralKey.ProgressDays, 4), opened.state.progress!!.checkInStreak)
        assertEquals(text(StringKey.ProgressProvisional), opened.state.progress!!.note)
    }

    @ParameterizedTest(name = "FR-LOG-04 the check-in says {0} {1} as \"{2}\"")
    @CsvSource(
        "smoke_free_day, , 'A smoke-free day!'",
        "streak_milestone, 30, '30 days checked in. A milestone!'",
        "freeze_earned, 1, 'You earned a streak freeze.'",
        "freeze_used, 0, 'A streak freeze saved your streak.'",
        "streak_broken, 12, 'Your streak starts again today.'",
    )
    fun `FR-LOG-04 the check-in says each event in words`(type: String, value: Int?, english: String) = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { checkInAnswer(day(checkedIn = true), listOf(event(type, value))) }

        opened.dashboard.checkIn(TODAY).join()

        val celebration = opened.state.celebration!!
        assertEquals(listOf(DayEventType.entries.single { it.wire == type }), celebration.events)
        assertEquals(listOf(english), celebration.lines.map { words(it) })
    }

    @Test
    fun `FR-LOG-04 an event this version does not know is left out, not shown raw`() = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") {
            checkInAnswer(day(checkedIn = true), listOf(event("checked_in"), event("something_new", 1)))
        }

        opened.dashboard.checkIn(TODAY).join()

        val celebration = opened.state.celebration!!
        assertEquals(listOf(DayEventType.CheckedIn), celebration.events)
        assertEquals(listOf(text(StringKey.EventCheckedIn)), celebration.lines)
    }

    @Test
    fun `FR-LOG-04 a day that is checked in says so and offers no second check-in, but logging stays possible`() = dashboardTest {
        val opened = open(today = day(checkedIn = true))

        assertFalse(opened.state.canCheckIn)
        assertTrue(opened.state.checkedIn)
        assertEquals("Checked in for today.", words(text(StringKey.DashboardCheckedIn)))
        assertTrue(opened.state.canLog)
    }

    @Test
    fun `FR-LOG-04 logs that wait are sent before the day is checked in`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)

        val order = CopyOnWriteArrayList<String>()
        val sync = givenLogsAreAccepted(opened.account, onRequest = { order += "sync" })
        server.on("POST", "/days/{date}/check-in") {
            order += "check-in"
            checkInAnswer(day(count = 4, remaining = 1, checkedIn = true), listOf(event("checked_in")))
        }
        opened.dashboard.checkIn(TODAY).join()

        assertNotNull(opened.state.celebration)
        assertEquals(listOf("sync", "check-in"), order)
        assertEquals(1, sync.items.size)
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
    }

    @Test
    fun `FR-LOG-04 without a connection the day is not checked in, and it says so`() = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { networkError() }

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(text(StringKey.ProblemNoConnection), opened.state.message)
        assertTrue(opened.state.canCheckIn)
        assertFalse(opened.state.checkingIn)
        assertNull(opened.state.celebration)
    }

    @Test
    fun `FR-LOG-04 with logs that cannot be sent the day is not checked in`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)

        // No handler for the check-in: asking for it would fail the test.
        opened.dashboard.checkIn(TODAY).join()

        assertEquals(text(StringKey.ProblemNoConnection), opened.state.message)
        assertTrue(opened.state.canCheckIn)
        assertFalse(opened.state.checkingIn)
    }

    @Test
    fun `FR-LOG-04 a day that became final meanwhile says so and loads the dashboard again`() = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { problem(409, "day_finalized") }
        val before = opened.account.dashboardRequests.get()

        opened.dashboard.checkIn(TODAY).join()

        assertEquals(text(StringKey.DashboardDayClosed), opened.state.message)
        eventually { opened.account.dashboardRequests.get() > before }
    }

    @Test
    fun `FR-LOG-04 yesterday can be checked in while it is open`() = dashboardTest {
        val opened = open(earlierDays = listOf(day(date = YESTERDAY, count = 6, limit = 5, remaining = 0)))
        val checkedIn = CopyOnWriteArrayList<String>()
        server.on("POST", "/days/{date}/check-in") { request ->
            checkedIn += request.checkInDate()
            checkInAnswer(day(date = YESTERDAY, count = 6, remaining = 0, checkedIn = true), listOf(event("checked_in")), progress(checkInStreak = Streak(4, 9)))
        }
        assertEquals(
            listOf(OpenDay(YESTERDAY, yesterday = true, text = text(StringKey.DashboardOpenYesterday, 6, 5), checkInLabel = text(StringKey.DashboardCheckInYesterday))),
            opened.state.openDays,
        )
        assertEquals("Yesterday: 6 of 5", words(opened.state.openDays[0].text))

        opened.dashboard.checkIn(YESTERDAY).join()

        assertEquals(listOf(YESTERDAY), checkedIn)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)
        // Today is still to do, and the progress is the one of the answer.
        assertTrue(opened.state.canCheckIn)
        assertEquals(plural(PluralKey.ProgressDays, 4), opened.state.progress!!.checkInStreak)
    }

    @Test
    fun `FR-LOG-04 asks for the two days before today, in the dates of the user's today`() = dashboardTest {
        // The server's today is 2 December, whatever the clock of this device says.
        val opened = open()

        assertEquals(listOf("from=$TWO_DAYS_AGO&to=$YESTERDAY"), opened.account.daysAsked)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)
    }

    @Test
    fun `FR-LOG-04 only days that are open and not checked in are offered, the day before yesterday by its date`() = dashboardTest {
        val opened = open(earlierDays = listOf(day(date = TWO_DAYS_AGO, count = 2, remaining = 3), day(date = YESTERDAY, checkedIn = true)))

        assertEquals(
            listOf(
                OpenDay(
                    TWO_DAYS_AGO,
                    yesterday = false,
                    text = text(StringKey.DashboardOpenDay, DayAndMonth(TWO_DAYS_AGO), 2, 5),
                    checkInLabel = text(StringKey.DashboardCheckInDay, DayAndMonth(TWO_DAYS_AGO)),
                ),
            ),
            opened.state.openDays,
        )
        assertEquals("30 November: 2 of 5", words(opened.state.openDays[0].text))
        assertEquals("Check in 30 November", words(opened.state.openDays[0].checkInLabel))
    }

    @Test
    fun `FR-LOG-04 a final day is not offered`() = dashboardTest {
        val opened = open(earlierDays = listOf(day(date = TWO_DAYS_AGO, status = DayStatus.Final)))

        assertEquals(1, opened.account.daysAsked.size)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)
    }

    @Test
    fun `FR-LOG-04 the earlier days failing to load does not take the dashboard away`() = dashboardTest {
        val account = givenSomebodyWithADashboard()
        server.on("GET", "/days") { problem(503, "service_unavailable") }

        val opened = openApp(account)

        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)
        assertNull(opened.state.message)
        assertNull(opened.state.loadError)
    }

    @Test
    fun `the dashboard cannot be loaded - it says so, logging still works, and it tries again when asked`() = dashboardTest {
        val account = givenSomebodyWithADashboard()
        server.on("GET", "/me/dashboard") { networkError() }
        val opened = openApp(account)

        assertEquals(text(StringKey.ProblemNoConnection), opened.state.loadError)
        assertNull(opened.state.count)
        // FR-LOG-02: the one thing that must work without a connection.
        assertTrue(opened.state.canLog)
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        assertFalse(opened.state.canCheckIn)

        // The server that answers again is one server: the dashboard it gives counts the logs it accepted, whether the
        // outbox is sent before "Try again" (by itself) or after it.
        val back = givenSomebodyWithADashboard(account.me)
        val sync = givenLogsAreAccepted(back)
        opened.dashboard.retry().join()

        eventually { opened.state.count == text(StringKey.DashboardCount, 4, 5) }
        assertEquals(1, sync.items.size)
        assertNull(opened.state.loadError)
    }

    @Test
    fun `FR-LOG-02 coming back to the app loads the day again (another device may have logged)`() = dashboardTest {
        val opened = open()
        givenLogsAreAccepted(opened.account)
        opened.account.setDashboard(day(count = 5, remaining = 0))

        triggers.cameToFront.emit(Unit)

        eventually { opened.state.count == text(StringKey.DashboardCount, 5, 5) }
    }

    @Test
    fun `FR-ACC-04 logging out with nothing waiting ends the session`() = dashboardTest {
        val opened = open()
        server.on("POST", "/auth/logout") { noContent() }

        opened.dashboard.logOut().join()

        assertEquals(Route.Login, opened.app.route.value)
        assertNull(opened.state.logoutQuestion)
    }

    @Test
    fun `NFR-03 logging out sends what waits first`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        val sync = givenLogsAreAccepted(opened.account)
        server.on("POST", "/auth/logout") { noContent() }

        opened.dashboard.logOut().join()

        assertEquals(Route.Login, opened.app.route.value)
        assertEquals(1, sync.items.size)
    }

    @Test
    fun `NFR-03 logging out with logs that cannot be sent asks first, and staying keeps them`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)

        // No handler for the logout: sending it would fail the test.
        opened.dashboard.logOut().join()

        assertEquals(plural(PluralKey.LogoutLost, 1), opened.state.logoutQuestion)
        assertEquals("1 log could not be sent yet. If you log out now, it is lost.", words(opened.state.logoutQuestion))
        opened.dashboard.stayLoggedIn()

        assertNull(opened.state.logoutQuestion)
        assertEquals(Route.Home, opened.app.route.value)
        assertEquals(SessionStatus.SignedIn, device.services.session.status())
        val sync = givenLogsAreAccepted(opened.account)
        triggers.connectionBack.emit(Unit)
        eventually { sync.items.size == 1 }
    }

    @Test
    fun `NFR-03 "Log out anyway" ends the session and leaves nothing of the logs on the device`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
        server.on("POST", "/auth/logout") { noContent() }

        opened.dashboard.logOut().join()
        assertNotNull(opened.state.logoutQuestion)
        opened.dashboard.logOutAnyway().join()

        assertEquals(Route.Login, opened.app.route.value)
        assertTrue(opened.account.me.id in device.accountData.forgotten)
        opened.dashboard.close()

        // The same account logs in again on this device: nothing is sent, nothing waits.
        val account = givenSomebodyWithADashboard(opened.account.me)
        val sync = givenLogsAreAccepted(account)
        val again = openApp(account)
        delay(50)
        assertEquals(emptyList<JsonObject>(), sync.items.toList())
        assertNull(again.state.waiting)
        assertEquals(text(StringKey.DashboardCount, 3, 5), again.state.count)
    }

    @Test
    fun `FR-I18N-01 the dashboard in German, with German numbers and dates`() = dashboardTest {
        // Adapted: the words are those of values-de/strings.xml for the keys the model gives; formatting the numbers
        // (12.500 XP) is the UI's, in the hand checks.
        val opened = open(
            me = member(locale = Language.De),
            earlierDays = listOf(day(date = TWO_DAYS_AGO, count = 2, remaining = 3)),
            progress = progress(xp = 12500),
        )

        assertEquals(Language.De, opened.app.language.value)
        assertEquals("3 von 5", words(opened.state.count, "de"))
        assertEquals("Noch 2 für heute", words(opened.state.countWords, "de"))
        assertEquals("+1 Zigarette", words(text(StringKey.DashboardLog, text(opened.state.product.nameKey)), "de"))
        assertEquals("Fertig für heute", words(text(StringKey.DashboardCheckIn), "de"))
        assertEquals(12500, opened.state.progress!!.xp)
        assertEquals("3 Tage", words(opened.state.progress!!.checkInStreak, "de"))
        assertEquals("Check-in für 30. November", words(opened.state.openDays.single().checkInLabel, "de"))
    }
}
