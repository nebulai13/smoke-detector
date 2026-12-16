package org.smokedetector.screens

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.ControlledLogbooks
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.HeldLastProducts
import org.smokedetector.screens.testing.appWith
import org.smokedetector.screens.testing.dashboardAnswer
import org.smokedetector.screens.testing.dashboardTest
import org.smokedetector.screens.testing.dayJson
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.openWith
import org.smokedetector.screens.testing.problem
import java.util.concurrent.atomic.AtomicInteger

// What the third audit (of the built dashboard, 2026-12-10) found, H1 to H3: defects no test caught. The order of
// events is decided by holding a call of a store or an answer of the fake server and releasing it, never by sleeping.

class DashboardThirdAuditTest {
    // --- H1. Closing the dashboard is not a logout ---

    @Test
    fun `NFR-03 a log tapped just before the dashboard was closed stays in the logbook and waits to be sent`() = dashboardTest {
        // The user taps +1 and switches to another tab at once: DashboardModel.close() is not a logout. Only a real
        // logout undoes a write that lands late.
        val logbooks = ControlledLogbooks { device.services }
        val opened = openWith(givenSomebodyWithADashboard(), appWith(logbooks = logbooks))
        val me = opened.account.me
        val book = logbooks.of(me.id)
        val held = book.holdNextLog()

        val logging = opened.dashboard.log()
        book.logStarted.await()
        opened.dashboard.close()
        held.complete(Unit)
        logging.join()

        eventually { kotlinx.coroutines.runBlocking { book.reallyPending() } == 1 }
        assertEquals(emptyList<String>(), device.accountData.forgotten.toList())
    }

    @Test
    fun `NFR-03 a product chosen just before the dashboard was closed is remembered, and its log is kept`() = dashboardTest {
        val logbooks = ControlledLogbooks { device.services }
        val products = HeldLastProducts().apply { holdWrites = kotlinx.coroutines.CompletableDeferred() }
        val opened = openWith(givenSomebodyWithADashboard(), appWith(logbooks = logbooks), lastProduct = products)
        val me = opened.account.me

        val logging = opened.dashboard.log(ProductType.Vape)
        products.writeStarted.await()
        opened.dashboard.close()
        products.holdWrites!!.complete(Unit)
        logging.join()

        eventually { products.products[me.id] == ProductType.Vape }
        eventually { kotlinx.coroutines.runBlocking { logbooks.of(me.id).reallyPending() } == 1 }
        assertEquals(emptyList<String>(), device.accountData.forgotten.toList())
    }

    // --- H2. An answer dropped as older is not "loaded" ---

    @Test
    fun `FR-LOG-01 a start whose answer was dropped as older and whose reload failed says so with "Try again", never an empty screen`() = dashboardTest {
        val account = givenSomebodyWithADashboard()
        val me = account.me
        // A log the offline start left: the first sync sends it, and a sync that sent something loads the day again.
        device.logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))
        givenLogsAreAccepted(account)
        val first = Gate()
        val asked = AtomicInteger()
        server.on("GET", "/me/dashboard") {
            if (asked.incrementAndGet() == 1) {
                first.await()
                dashboardAnswer(account.today, account.progress)
            } else {
                problem(503, "service_unavailable")
            }
        }
        val app = device.app()
        app.start().join()
        val dashboard = app.dashboard(device.scope, triggers, lastProducts)

        val starting = dashboard.start()
        eventually { asked.get() == 2 }
        first.open()
        starting.join()

        val state = dashboard.state.value
        assertTrue(state.today != null || state.loadError != null, "no day and no load error: $state")
    }

    // --- H3. A partial sync never shows a count below the truth ---

    @Test
    fun `NFR-03 a sync whose first batch was taken and whose second found no connection never shows a count below the truth`() = dashboardTest {
        val account = givenSomebodyWithADashboard()
        val me = account.me
        val before = account.today.count
        // 201 logs wait: two batches (200 and 1).
        val book = device.logbooks.logbookFor(me.id)
        repeat(201) { book.log(LogInput(ProductType.Cigarette)) }
        val firstBatch = Gate()
        val batches = AtomicInteger()
        server.on("POST", "/logs/sync") { request ->
            if (batches.incrementAndGet() > 1) return@on networkError()
            firstBatch.await()
            val items = request.json!!.jsonObject["items"] as JsonArray
            // The server counts them: its day (and every dashboard answer from now on) holds them.
            account.today = account.today.copy(count = account.today.count + items.size, remaining = 0)
            json(buildJsonObject {
                putJsonArray("results") {
                    items.forEach { item -> add(buildJsonObject { put("id", item.jsonObject["id"]!!); put("status", "accepted") }) }
                }
                put("days", buildJsonArray { add(dayJson(account.today)) })
            })
        }
        val app = device.app()
        app.start().join()
        val dashboard = app.dashboard(device.scope, triggers, lastProducts)

        val starting = dashboard.start()
        eventually { dashboard.state.value.today != null }
        firstBatch.open()
        starting.join()

        val shown = dashboard.state.value.today!!.count
        assertTrue(shown >= before + 200, "shown $shown, the server counts ${before + 200}")
    }
}
