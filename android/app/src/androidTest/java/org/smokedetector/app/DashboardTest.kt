package org.smokedetector.app

import androidx.compose.ui.test.hasText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN

/** The dashboard: logging, undoing, another product, and no connection. */
class DashboardTest : AppTest() {
    private lateinit var server: LocalServer.Signed

    private fun serverCount() = server.get("/me/dashboard").getJSONObject("today").getInt("count")

    private fun open(): Int {
        server = LocalServer.signedIn(ANN)
        logIn(ANN)
        return serverCount()
    }

    private fun seeCount(count: Int) = see(hasText(Regex("^$count of \\d+$")))

    private fun hasText(pattern: Regex) = androidx.compose.ui.test.SemanticsMatcher("text matches $pattern") { node ->
        node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().any { pattern.matches(it.text) }
    }

    private fun serverHas(count: Int) = waitFor("the server counts $count") { serverCount() == count }

    @Test
    fun FR_LOG_01_FR_LOG_03_FR_LOG_05_a_log_counts_at_once_reaches_the_server_and_can_be_undone() {
        val before = open()
        seeCount(before)
        tap(str(R.string.dashboard_log, str(R.string.product_cigarette)))
        seeCount(before + 1)
        serverHas(before + 1)
        tap(str(R.string.dashboard_undo))
        seeCount(before)
        serverHas(before)
    }

    @Test
    fun FR_LOG_01_something_else_lists_the_other_products_and_the_back_button_closes_the_list_first() {
        val before = open()
        val pipe = str(R.string.dashboard_log, str(R.string.product_pipe))
        tap(str(R.string.dashboard_other))
        see(pipe)
        back()
        gone(pipe)
        seeScreen(R.string.dashboard_title)
        tap(str(R.string.dashboard_other))
        tap(pipe)
        seeCount(before + 1)
        // The product logged last is the one the big button offers now.
        see(pipe)
        tap(str(R.string.dashboard_undo))
        serverHas(before)
    }

    @Test
    fun FR_LOG_02_NFR_03_logs_made_without_a_connection_wait_and_are_sent_without_a_tap() {
        val before = open()
        flightMode(on = true)
        val log = str(R.string.dashboard_log, str(R.string.product_cigarette))
        tap(log)
        seeCount(before + 1)
        tap(log)
        seeCount(before + 2)
        see(app.resources.getQuantityString(R.plurals.dashboard_waiting, 2, 2))
        flightMode(on = false)
        gone(app.resources.getQuantityString(R.plurals.dashboard_waiting, 2, 2))
        serverHas(before + 2)
        // One log, one undo: the last one.
        tap(str(R.string.dashboard_undo))
        serverHas(before + 1)
        gone(str(R.string.dashboard_undo))
    }

    @Test
    fun NFR_03_a_rotation_keeps_the_dashboard_and_what_waits() {
        val before = open()
        device.setOrientationLeft()
        try {
            seeCount(before)
            tap(str(R.string.dashboard_log, str(R.string.product_cigarette)))
            device.setOrientationNatural()
            seeCount(before + 1)
            serverHas(before + 1)
            tap(str(R.string.dashboard_undo))
            serverHas(before)
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
        assertTrue(shows(hasText(str(R.string.dashboard_countTitle))))
        assertEquals(before, serverCount())
    }
}
