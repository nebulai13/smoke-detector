package org.smokedetector.app

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.PASSWORD
import org.smokedetector.app.LocalServer.Person
import java.io.File

/** Registering, logging in and out, and deleting the account. */
class AccountTest : AppTest() {
    /** One account from its first minute to its last: it costs the server one mail, so everything about it is here. */
    @Test
    fun FR_ACC_01_FR_ACC_02_FR_ACC_06_FR_LOG_04_FR_ACC_08_a_new_account_registers_sets_its_plan_checks_in_and_is_deleted() {
        val new = Person("android-${System.currentTimeMillis()}@example.org", "Nina New")
        tap(str(R.string.login_register))
        seeScreen(R.string.register_title)
        type(str(R.string.register_displayName), new.name)
        type(str(R.string.common_email), new.email)
        type(str(R.string.common_password), PASSWORD)
        tap(str(R.string.register_submit))
        // FR-ACC-02: not without the three consents, each named at its box.
        see(str(R.string.register_consentMissing))
        assertEquals(3, compose.onAllNodes(hasText(str(R.string.register_consentMissing))).fetchSemanticsNodes().size)
        for (consent in listOf(R.string.consent_age18, R.string.consent_art9, R.string.consent_privacy)) {
            tap(hasText(str(consent)) and isToggleable())
        }
        tap(str(R.string.register_submit))
        val refused = hasText("Too many attempts", substring = true)
        see(hasText(str(R.string.inbox_title)) or refused)
        // The local server takes 5 registrations an hour from this computer: over it nothing can be tested here.
        assumeFalse("the server's limit of 5 mails an hour is used up", shows(refused))
        seeScreen(R.string.inbox_title)
        see(new.email, part = true)

        LocalServer.confirm(new.email)
        tap(str(R.string.register_haveAccount))
        seeScreen(R.string.login_title)
        type(str(R.string.common_email), new.email)
        type(str(R.string.common_password), PASSWORD)
        tap(str(R.string.login_submit))

        // FR-ACC-06: the plan.
        seeScreen(R.string.onboarding_title)
        type(str(R.string.onboarding_baseline), "15")
        type(str(R.string.onboarding_target), "5")
        tap(str(R.string.onboarding_submit))
        seeScreen(R.string.dashboard_title)
        see(str(R.string.dashboard_count, 0, 12))

        // FR-LOG-04: the check-in of a new account's first day, and what it gives.
        tap(str(R.string.dashboard_checkIn))
        see(str(R.string.dashboard_celebration))
        see(str(R.string.dashboard_checkedIn))

        // FR-ACC-08: deleting needs the password and the box.
        openTab(R.string.nav_more)
        tap(str(R.string.nav_settings), part = true)
        seeScreen(R.string.settings_title)
        val id = app.appModel.account.value!!.id
        assertTrue("the account has a logbook", app.databaseList().any { id in it })
        tap(str(R.string.settings_delete_submit))
        see(hasText(str(R.string.settings_delete_passwordRequired), substring = true))
        see(hasText(str(R.string.settings_delete_confirmRequired), substring = true))
        type(str(R.string.settings_delete_password), PASSWORD)
        tap(hasText(str(R.string.settings_delete_confirm)) and isToggleable())
        tap(str(R.string.settings_delete_submit))
        seeScreen(R.string.login_title)
        see(str(R.string.settings_delete_done))

        // NFR-06: nothing of the account stays on the device.
        waitFor("the logbook is deleted") { app.databaseList().none { id in it } }
        assertFalse("no token", File(app.noBackupFilesDir, "refresh-token").exists())
        val notes = File(app.dataDir, "shared_prefs").listFiles().orEmpty().filter { id in it.readText() }
        assertEquals("no note names the account", emptyList<File>(), notes)
        assertEquals("no file is named after the account", emptyList<File>(), app.dataDir.walkTopDown().filter { id in it.name }.toList())
        try {
            LocalServer.logIn(new.email)
            fail("the account still exists on the server")
        } catch (e: LocalServer.Problem) {
            assertEquals(401, e.status)
        }
    }

    @Test
    fun FR_ACC_04_a_wrong_password_says_so_and_the_right_one_opens_the_dashboard() {
        LocalServer.signedIn(ANN)
        seeScreen(R.string.login_title)
        type(str(R.string.common_email), ANN.email)
        type(str(R.string.common_password), "not-the-password")
        tap(str(R.string.login_submit))
        see(str(R.string.problem_invalidCredentials))
        logIn(ANN)
    }

    @Test
    fun FR_ACC_04_after_a_logout_the_device_is_signed_out_and_the_fields_are_empty() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        assertTrue(File(app.noBackupFilesDir, "refresh-token").exists())
        tap(str(R.string.account_logOut))
        seeScreen(R.string.login_title)
        assertFalse(shows(hasText(ANN.email)))
        waitFor("the token is gone") { !File(app.noBackupFilesDir, "refresh-token").exists() }
    }

    @Test
    fun NFR_03_a_logout_with_logs_waiting_asks_first_and_staying_keeps_them() {
        val server = LocalServer.signedIn(ANN)
        logIn(ANN)
        val before = server.get("/me/dashboard").getJSONObject("today").getInt("count")
        flightMode(on = true)
        tap(str(R.string.dashboard_log, str(R.string.product_cigarette)))
        see(app.resources.getQuantityString(R.plurals.dashboard_waiting, 1, 1))
        tap(str(R.string.account_logOut))
        see(str(R.string.logout_question))
        see(app.resources.getQuantityString(R.plurals.logout_lost, 1, 1))
        tap(str(R.string.logout_stay))
        gone(str(R.string.logout_question))
        flightMode(on = false)
        // NFR-03: sent without a tap once the connection is back.
        gone(app.resources.getQuantityString(R.plurals.dashboard_waiting, 1, 1))
        waitFor("the server has the log") {
            server.get("/me/dashboard").getJSONObject("today").getInt("count") == before + 1
        }
        tap(str(R.string.dashboard_undo))
        waitFor("the server took it back") {
            server.get("/me/dashboard").getJSONObject("today").getInt("count") == before
        }
    }
}
