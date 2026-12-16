package org.smokedetector.app

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import java.io.File

/** Each part of the settings, saved against the server. What a test changes it changes back. */
class SettingsTest : AppTest() {
    private lateinit var server: LocalServer.Signed

    private fun openSettings() {
        server = LocalServer.signedIn(ANN)
        logIn(ANN)
        openTab(R.string.nav_more)
        tap(str(R.string.nav_settings), part = true)
        seeScreen(R.string.settings_title)
        see(str(R.string.settings_privacy_milestones))
        see(str(R.string.settings_notifications_quietHours))
    }

    @Test
    fun FR_I18N_01_FR_ACC_09_german_switches_the_whole_app_at_once_and_english_back() {
        openSettings()
        tap(hasText(str(R.string.settings_language_de)) and isSelectable())
        tap(str(R.string.settings_profile_save))
        // The app's own words, not the test's resources: the emulator stays English.
        see("Einstellungen")
        see("Profil gespeichert.")
        assertTrue("the menu too", shows(hasText("Heute") and isTab))
        assertFalse(shows(hasText("Settings")))
        assertEquals("de", server.get("/me").getString("locale"))
        tap(hasText("English") and isSelectable())
        tap("Profil speichern")
        seeScreen(R.string.settings_title)
        assertEquals("en", server.get("/me").getString("locale"))
    }

    @Test
    fun FR_ACC_09_a_time_zone_is_found_with_the_filter_and_the_picker_closes_without_a_change() {
        openSettings()
        val row = hasText(str(R.string.settings_profile_timeZone)) and hasClickAction()
        tap(row)
        see(hasText(str(R.string.picker_filter)) and hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("lisb")
        see(hasText("Europe/Lisbon") and isSelectable())
        assertFalse(shows(hasText("Europe/Berlin")))
        tap(str(R.string.picker_close))
        compose.waitUntil("the picker closes", PATIENCE_MS) { !shows(isDialog()) }
        see(row and hasText("Europe/Vienna"))
        tap(str(R.string.settings_profile_save))
        see(str(R.string.settings_profile_unchanged))
    }

    @Test
    fun FR_FRND_03_FR_NOTIF_03_what_friends_see_and_the_notifications_are_saved() {
        openSettings()
        fun sharing() = server.get("/me/settings").toString()
        val before = sharing()
        tap(hasText(str(R.string.settings_privacy_private)) and isSelectable())
        saveAfter(R.string.settings_privacy_title)
        see(str(R.string.settings_privacy_saved))
        assertTrue("the server has the change", sharing() != before)
        tap(hasText(str(R.string.settings_privacy_from_two_weeks)) and isSelectable())
        saveAfter(R.string.settings_privacy_title)
        waitFor("the server has it back") { sharing() == before }

        val nudges = hasText(str(R.string.settings_notifications_nudges)) and isToggleable()
        fun notifications() = server.get("/me/notification-settings").toString()
        val on = notifications()
        tap(nudges)
        saveAfter(R.string.settings_notifications_title)
        see(str(R.string.settings_notifications_saved))
        assertTrue("the server has the change", notifications() != on)
        tap(nudges)
        saveAfter(R.string.settings_notifications_title)
        waitFor("the server has it back") { notifications() == on }
    }

    /** "Save" is the button of two parts: the first is what friends see, the second the notifications. */
    private fun saveAfter(title: Int) {
        val at = if (title == R.string.settings_privacy_title) 0 else 1
        compose.waitForIdle()
        compose.onAllNodes(hasText(str(R.string.settings_save)) and hasClickAction())[at].performScrollTo().performClick()
    }

    @Test
    fun FR_PLAN_03_FR_NOTIF_01_the_plan_unchanged_says_so_and_notifications_are_not_available_without_firebase() {
        openSettings()
        tap(str(R.string.settings_plan_save))
        see(str(R.string.settings_plan_unchanged))
        see(str(R.string.push_title))
        see(str(R.string.push_unavailable))
        assertFalse(shows(hasText(str(R.string.push_turnOn))))
    }

    @Test
    fun FR_ACC_07_the_export_is_saved_where_the_person_picks_and_a_cancelled_picker_keeps_it() {
        openSettings()
        tap(str(R.string.settings_data_download))
        seeOutside(SAVE)
        // "Back" until the picker is gone (the first may only close its keyboard), never once more: that leaves the app.
        while (device.hasObject(SAVE)) {
            device.pressBack()
            device.wait(Until.gone(SAVE), 2_000)
        }
        waitFor("the app is in front again") { activity() != null }
        seeScreen(R.string.settings_title)
        assertFalse("nothing is said to be saved", shows(hasText(str(R.string.settings_data_handedOver))))

        // The export stayed ready: without a connection the picker opens again, so nothing is downloaded twice.
        flightMode(on = true)
        tap(str(R.string.settings_data_download))
        seeOutside(SAVE)
        val name = device.findObject(By.clazz("android.widget.EditText")).text
        val saved = "android-test-${System.currentTimeMillis()}.json"
        assertEquals("smoke-detector-data.json", name)
        device.findObject(By.clazz("android.widget.EditText")).text = saved
        device.findObject(SAVE).click()
        see(str(R.string.settings_data_handedOver))
        val file = device.executeShellCommand("find /sdcard/Download /sdcard/Documents -name $saved").trim()
        val json = JSONObject(device.executeShellCommand("cat $file"))
        assertTrue("it is the account's data", ANN.email in json.toString())
        device.executeShellCommand("rm $file")
        assertFalse("no copy stays in the app's cache", File(app.cacheDir, "export").exists())
    }

    private companion object {
        val SAVE = By.res("android:id/button1")
    }
}
