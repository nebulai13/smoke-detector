package org.smokedetector.app

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Test

/** The app shows health data: no screenshot, no recording, a blank picture among the recent apps. */
class ScreenshotTest : AppTest() {
    @Test
    fun NFR_07_the_window_is_secure() {
        assumeFalse("a build made for taking pictures", BuildConfig.ALLOW_SCREENSHOTS)
        val flags = activity()!!.window.attributes.flags
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, flags and WindowManager.LayoutParams.FLAG_SECURE)
    }
}
