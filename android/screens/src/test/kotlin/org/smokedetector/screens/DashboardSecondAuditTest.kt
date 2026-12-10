package org.smokedetector.screens

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.ControlledLogbooks
import org.smokedetector.screens.testing.Escapes
import org.smokedetector.screens.testing.ForgettingAccountData
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.HeldLastProducts
import org.smokedetector.screens.testing.Home
import org.smokedetector.screens.testing.Opened
import org.smokedetector.screens.testing.TODAY
import org.smokedetector.screens.testing.TWO_DAYS_AGO
import org.smokedetector.screens.testing.YESTERDAY
import org.smokedetector.screens.testing.appWith
import org.smokedetector.screens.testing.checkInAnswer
import org.smokedetector.screens.testing.dashboardAnswer
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.day
import org.smokedetector.screens.testing.dayJson
import org.smokedetector.screens.testing.event
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.openWith
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.progress
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.tokenFor
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// What the second audit of the built dashboard found (2026-12-10), D1 to D9: defects the ported web tests do not
// catch. One section per finding. The order of events is decided by holding an answer of the fake server or a call of
// a store and releasing it, never by sleeping.

class DashboardSecondAuditTest {
    private val tomorrow = "2026-12-03"

    /** The dashboard of a new account whose logbook is a [org.smokedetector.screens.testing.ControlledLogbook]. */
    private suspend fun Home.openControlled(scope: kotlinx.coroutines.CoroutineScope = device.scope): Pair<Opened, ControlledLogbooks> {
        val logbooks = ControlledLogbooks { device.services }
        val opened = openWith(givenSomebodyWithADashboard(), appWith(logbooks = logbooks), scope = scope)

        return opened to logbooks
    }

    // --- D1. A failed undo ---

    @Test
    fun `FR-LOG-03 an undo the logbook could not do leaves the count, keeps Undo, and the second try works`() = dashboardTest {
        val (opened, logbooks) = openControlled()
        val sync = givenLogsAreAccepted(opened.account)
        opened.dashboard.log().join()
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        val book = logbooks.of(opened.account.me.id)

        book.removeFails = 1
        opened.dashboard.undo().join()

        // The log is still there and will still be counted: the count stays, and Undo can be tried again.
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        assertTrue(opened.state.canUndo)

        opened.dashboard.undo().join()

        assertEquals("true", (sync.items.last()["deleted"] as JsonPrimitive).content)
        eventually { opened.state.count == text(StringKey.DashboardCount, 3, 5) }
        assertFalse(opened.state.canUndo)
    }

    // --- D2. The earlier open days ---

    @Test
    fun `FR-LOG-04 earlier days that could not be loaded are asked again when the app comes to the front`() = dashboardTest {
        val account = givenSomebodyWithADashboard(earlierDays = listOf(day(date = YESTERDAY, count = 6, remaining = 0)))
        val asked = AtomicInteger()
        server.on("GET", "/days") {
            if (asked.incrementAndGet() == 1) problem(503, "service_unavailable") else json(buildJsonObject { put("days", JsonArray(account.earlierDays.map(::dayJson))) })
        }
        val opened = openApp(account)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)

        triggers.cameToFront.emit(Unit)

        eventually { opened.state.openDays.map { it.date } == listOf(YESTERDAY) }
    }

    @Test
    fun `FR-LOG-04 earlier days that could not be loaded are asked again at a reload`() = dashboardTest {
        val account = givenSomebodyWithADashboard(earlierDays = listOf(day(date = YESTERDAY, count = 6, remaining = 0)))
        val asked = AtomicInteger()
        server.on("GET", "/days") {
            if (asked.incrementAndGet() == 1) problem(503, "service_unavailable") else json(buildJsonObject { put("days", JsonArray(account.earlierDays.map(::dayJson))) })
        }
        val opened = openApp(account)
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)

        opened.dashboard.dayMayHaveChanged()

        eventually { opened.state.openDays.map { it.date } == listOf(YESTERDAY) }
    }

    @Test
    fun `FR-LOG-04 when the server's date changes, the open days of the old date are gone in the same change`() = dashboardTest {
        val opened = open(earlierDays = listOf(day(date = TWO_DAYS_AGO, count = 2, remaining = 3), day(date = YESTERDAY, count = 1, remaining = 4)))
        assertEquals(listOf(TWO_DAYS_AGO, YESTERDAY), opened.state.openDays.map { it.date })
        // The days of the new date are held back until the test has looked at the state.
        val newDays = Gate()
        server.on("GET", "/days") { request ->
            if (request.query == "from=$YESTERDAY&to=$TODAY") newDays.await()
            json(buildJsonObject {
                put("days", JsonArray(listOf(day(date = YESTERDAY, count = 1, remaining = 4), day(date = TODAY, count = 3, remaining = 2)).map(::dayJson)))
            })
        }
        opened.account.setDashboard(day(date = tomorrow, count = 0, remaining = 5))

        val reload = opened.dashboard.dayMayHaveChanged()

        eventually { opened.state.today?.date == tomorrow }
        assertEquals(emptyList<OpenDay>(), opened.state.openDays)
        newDays.open()
        reload.join()
        eventually { opened.state.openDays.isNotEmpty() }
        assertEquals(listOf(YESTERDAY, TODAY), opened.state.openDays.map { it.date })
    }

    @Test
    fun `FR-LOG-04 only the two days before the server's today are ever offered as open`() = dashboardTest {
        // A server that answers more than it was asked for.
        val opened = open(
            earlierDays = listOf(
                day(date = "2026-11-28"),
                day(date = "2026-11-29"),
                day(date = TWO_DAYS_AGO),
                day(date = YESTERDAY),
                day(date = TODAY),
                day(date = tomorrow),
            ),
        )

        assertEquals(listOf(TWO_DAYS_AGO, YESTERDAY), opened.state.openDays.map { it.date })
    }

    // --- D3. Older answers never replace newer ones ---

    @Test
    fun `FR-GAME-06 a reload asked before a check-in and answered after it leaves the progress of the check-in`() = dashboardTest {
        val opened = open()
        val reloadArrived = CompletableDeferred<Unit>()
        val reloadAnswer = Gate()
        server.on("GET", "/me/dashboard") {
            // What the server had when the reload arrived: before the check-in.
            val (today, progress) = opened.account.today to opened.account.progress
            reloadArrived.complete(Unit)
            reloadAnswer.await()
            dashboardAnswer(today, progress)
        }
        server.on("POST", "/days/{date}/check-in") {
            checkInAnswer(day(checkedIn = true), listOf(event("checked_in")), progress(checkInStreak = Streak(4, 9), xp = 170, level = ProgressLevel(3, 10, 200)))
        }

        val reload = opened.dashboard.dayMayHaveChanged()
        reloadArrived.await()
        opened.dashboard.checkIn(TODAY).join()
        reloadAnswer.open()
        reload.join()

        val progress = opened.state.progress!!
        assertEquals(plural(PluralKey.ProgressDays, 4), progress.checkInStreak)
        assertEquals(170, progress.xp)
        assertEquals(3, progress.level)
        assertTrue(opened.state.checkedIn)
    }

    @Test
    fun `FR-LOG-04 a check-in's answer does not replace a newer day that a sync brought meanwhile`() = dashboardTest {
        val opened = open()
        val sync = givenLogsAreAccepted(opened.account)
        val checkInArrived = CompletableDeferred<Unit>()
        val checkInAnswerHeld = Gate()
        server.on("POST", "/days/{date}/check-in") {
            // The server checks the day in now; its answer is on its way while a log is synced.
            opened.account.today = opened.account.today.copy(checkedIn = true)
            val answered = opened.account.today
            checkInArrived.complete(Unit)
            checkInAnswerHeld.await()
            checkInAnswer(answered, listOf(event("checked_in")))
        }

        val checking = opened.dashboard.checkIn(TODAY)
        checkInArrived.await()
        opened.dashboard.log().join()
        assertEquals(1, sync.items.size)
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        checkInAnswerHeld.open()
        checking.join()

        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)
        assertTrue(opened.state.checkedIn)
        assertNotNull(opened.state.celebration)
    }

    // --- D4. The first sync never labels an old day as today ---

    @Test
    fun `FR-LOG-02 offline logs of yesterday sent after midnight never make yesterday today`() = dashboardTest {
        val me = member()
        // Logged at 23:50 yesterday without a connection, sent at the next start.
        logbooks().logbookFor(me.id).log(LogInput(ProductType.Cigarette, smokedAt = Instant.parse("${YESTERDAY}T22:50:00Z")))
        val account = givenSomebodyWithADashboard(me)
        val dashboardHeld = Gate()
        server.on("GET", "/me/dashboard") {
            dashboardHeld.await()
            dashboardAnswer(account.today, account.progress)
        }
        server.on("POST", "/logs/sync") { request ->
            val items = request.json!!.jsonObject["items"] as JsonArray
            json(buildJsonObject {
                putJsonArray("results") {
                    items.forEach { item -> add(buildJsonObject { put("id", item.jsonObject["id"]!!); put("status", "accepted") }) }
                }
                put("days", JsonArray(listOf(dayJson(day(date = YESTERDAY, count = 7, remaining = 0)))))
            })
        }
        val app = device.app()
        app.start().join()
        val dashboard = app.dashboard(device.scope, triggers, lastProducts)

        val started = dashboard.start()
        // The sync was answered and written (polled: the logbook's count is a suspending call).
        while (device.logbooks.pendingOf(me.id) != 0) delay(5)
        // Without an answer of the dashboard the model does not know today: it shows none rather than guess.
        assertNull(dashboard.state.value.today)
        dashboardHeld.open()
        started.join()

        assertEquals(TODAY, dashboard.state.value.today?.date)
        assertEquals(text(StringKey.DashboardCount, 3, 5), dashboard.state.value.count)
    }

    // --- D5. After the server's date changed ---

    @Test
    fun `FR-LOG-04 the celebration of the day before is gone on a new day`() = dashboardTest {
        val opened = open()
        server.on("POST", "/days/{date}/check-in") { checkInAnswer(day(checkedIn = true), listOf(event("checked_in"))) }
        opened.dashboard.checkIn(TODAY).join()
        assertNotNull(opened.state.celebration)

        opened.account.setDashboard(day(date = tomorrow, count = 0, remaining = 5))
        opened.dashboard.dayMayHaveChanged().join()

        assertEquals(tomorrow, opened.state.today?.date)
        assertNull(opened.state.celebration)
    }

    @Test
    fun `FR-LOG-03 Undo is gone on a new day - it would take back a log of another day`() = dashboardTest {
        val opened = open()
        givenLogsAreAccepted(opened.account)
        opened.dashboard.log().join()
        assertTrue(opened.state.canUndo)

        opened.account.setDashboard(day(date = tomorrow, count = 0, remaining = 5))
        opened.dashboard.dayMayHaveChanged().join()

        assertEquals(tomorrow, opened.state.today?.date)
        assertFalse(opened.state.canUndo)
    }

    @Test
    fun `FR-LOG-05 logs of the day before that wait are not counted on the new day`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        assertEquals(text(StringKey.DashboardCount, 4, 5), opened.state.count)

        opened.account.setDashboard(day(date = tomorrow, count = 0, remaining = 5))
        opened.dashboard.dayMayHaveChanged().join()

        assertEquals(text(StringKey.DashboardCount, 0, 5), opened.state.count)
        // It still waits to be sent, for the day it belongs to.
        assertEquals(plural(PluralKey.DashboardWaiting, 1), opened.state.waiting)
    }

    // --- D6. A partial sync ---

    @Test
    fun `FR-LOG-02 a sync that sent one log of two and then lost the connection does not count that log twice after a reload`() = dashboardTest {
        val opened = open()
        givenNoConnectionForLogs()
        opened.dashboard.log().join()
        opened.dashboard.log().join()
        assertEquals(text(StringKey.DashboardCount, 5, 5), opened.state.count)
        assertEquals(plural(PluralKey.DashboardWaiting, 2), opened.state.waiting)

        // The first request takes the first log only (the answer does not mention the second, which stays pending); the
        // next request finds no connection.
        val requests = AtomicInteger()
        server.on("POST", "/logs/sync") { request ->
            if (requests.incrementAndGet() > 1) return@on networkError()
            val first = (request.json!!.jsonObject["items"] as JsonArray).first().jsonObject
            opened.account.today = opened.account.today.copy(count = 4, remaining = 1)
            json(buildJsonObject {
                putJsonArray("results") { add(buildJsonObject { put("id", first["id"]!!); put("status", "accepted") }) }
                put("days", JsonArray(listOf(dayJson(opened.account.today))))
            })
        }
        triggers.connectionBack.emit(Unit)
        eventually { requests.get() >= 2 && opened.state.waiting == plural(PluralKey.DashboardWaiting, 1) }

        opened.dashboard.dayMayHaveChanged().join()

        // The server counts the first (four), the second waits on top of it: five, not six.
        assertEquals(text(StringKey.DashboardCount, 5, 5), opened.state.count)
    }

    // --- D7. Nothing uncaught ---

    @Test
    fun `NFR-03 an undo whose logbook fails on counting what waits says so and throws nothing out of the model`() = dashboardTest {
        val escapes = Escapes()
        try {
            val (opened, logbooks) = openControlled(escapes.scope)
            givenLogsAreAccepted(opened.account)
            opened.dashboard.log().join()
            logbooks.of(opened.account.me.id).failPendingAfterRemove = true

            opened.dashboard.undo().join()

            assertEquals(emptyList<Throwable>(), escapes.errors.toList())
            assertEquals(text(StringKey.ProblemUnexpected), opened.state.message)
        } finally {
            escapes.scope.cancel()
        }
    }

    @Test
    fun `NFR-03 a date of the dashboard that cannot be read says so and throws nothing out of the model`() = dashboardTest {
        val escapes = Escapes()
        try {
            val account = givenSomebodyWithADashboard(today = day(date = "2026-13-45"))
            val opened = openWith(account, device.app(), scope = escapes.scope)

            assertEquals(emptyList<Throwable>(), escapes.errors.toList())
            val unexpected = text(StringKey.ProblemUnexpected)
            assertTrue(opened.state.loadError == unexpected || opened.state.message == unexpected, "${opened.state.loadError} / ${opened.state.message}")
        } finally {
            escapes.scope.cancel()
        }
    }

    @Test
    fun `NFR-03 a date of the earlier days that cannot be read says so and throws nothing out of the model`() = dashboardTest {
        val escapes = Escapes()
        try {
            val account = givenSomebodyWithADashboard(earlierDays = listOf(day(date = "30.11.2026")))
            val opened = openWith(account, device.app(), scope = escapes.scope)

            assertEquals(emptyList<Throwable>(), escapes.errors.toList())
            assertEquals(text(StringKey.ProblemUnexpected), opened.state.message)
            // Nothing the UI could not write reaches it.
            assertEquals(emptyList<OpenDay>(), opened.state.openDays)
        } finally {
            escapes.scope.cancel()
        }
    }

    // --- D8. Logging out while a log is being written ---

    @Test
    fun `NFR-03 a log still being written when Log out anyway is confirmed is not in the logbook after it was emptied`() = dashboardTest {
        val (opened, logbooks) = openControlled()
        val book = logbooks.of(opened.account.me.id)
        givenNoConnectionForLogs()
        server.on("POST", "/auth/logout") { noContent() }
        opened.dashboard.log().join()
        opened.dashboard.logOut().join()
        assertNotNull(opened.state.logoutQuestion)

        val hold = book.holdNextLog()
        val late = opened.dashboard.log()
        book.logStarted.await()
        val leaving = opened.dashboard.logOutAnyway()
        // The write goes on once the logbook was emptied (or once the logout is done, whichever comes first).
        select<Unit> {
            book.cleared.onAwait {}
            leaving.onJoin {}
        }
        hold.complete(Unit)
        late.join()
        leaving.join()

        assertEquals(Route.Login, opened.app.route.value)
        assertEquals(0, book.reallyPending())
    }

    @Test
    fun `NFR-03 the product of a log still being written at the logout is not remembered again after it was forgotten`() = dashboardTest {
        val products = HeldLastProducts()
        val accountData = ForgettingAccountData(products)
        val logbooks = ControlledLogbooks { device.services }
        val account = givenSomebodyWithADashboard()
        val opened = openWith(account, appWith(logbooks = logbooks, accountData = accountData), lastProduct = products)
        server.on("POST", "/auth/logout") { noContent() }
        givenLogsAreAccepted(account)

        products.holdWrites = CompletableDeferred()
        val late = opened.dashboard.log(ProductType.Vape)
        products.writeStarted.await()
        val leaving = opened.dashboard.logOut()
        select<Unit> {
            accountData.forgotten.onAwait {}
            leaving.onJoin {}
        }
        products.holdWrites!!.complete(Unit)
        late.join()
        leaving.join()

        assertEquals(Route.Login, opened.app.route.value)
        assertNull(products.products[account.me.id])
        assertEquals(0, logbooks.of(account.me.id).reallyPending())
    }

    @Test
    fun `NFR-03 while the logout runs, neither a log nor a check-in is made`() = dashboardTest {
        val opened = open()
        val logoutArrived = CompletableDeferred<Unit>()
        val logoutAnswer = Gate()
        server.on("POST", "/auth/logout") {
            logoutArrived.complete(Unit)
            logoutAnswer.await()
            noContent()
        }
        val checkIns = CopyOnWriteArrayList<String>()
        server.on("POST", "/days/{date}/check-in") { request ->
            checkIns += request.path
            checkInAnswer(day(checkedIn = true), listOf(event("checked_in")))
        }

        val leaving = opened.dashboard.logOut()
        logoutArrived.await()
        assertFalse(opened.state.canLog)
        opened.dashboard.log().join()
        opened.dashboard.checkIn(TODAY).join()
        logoutAnswer.open()
        leaving.join()

        assertEquals(emptyList<String>(), checkIns.toList())
        assertEquals(text(StringKey.DashboardCount, 3, 5), opened.state.count)
        assertEquals(0, device.logbooks.pendingOf(opened.account.me.id))
        assertEquals(Route.Login, opened.app.route.value)
    }

    // --- D9. A dashboard asked with another account's token ---

    @Test
    fun `NFR-03 a dashboard that cannot be asked because the token is another account's says so and can be tried again`() = dashboardTest {
        val anna = member()
        val bob = member(displayName = "Bob")
        val account = givenSomebodyWithADashboard(anna)
        val app = device.app()
        app.start().join()
        assertEquals(Route.Home, app.route.value)
        // The session's token names Bob now (on a phone: another account signed in on this device meanwhile).
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(bob.id), "refresh-3") }
        device.services.session.refresh()

        val dashboard = app.dashboard(device.scope, triggers, lastProducts)
        dashboard.start().join()

        // Not an empty screen for ever: the problem, with "Try again".
        assertNotNull(dashboard.state.value.loadError)
        assertEquals(0, account.dashboardRequests.get())

        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(anna.id), "refresh-4") }
        device.services.session.refresh()
        dashboard.retry().join()

        assertNull(dashboard.state.value.loadError)
        assertEquals(text(StringKey.DashboardCount, 3, 5), dashboard.state.value.count)
    }

    private fun Home.logbooks() = device.logbooks
}
