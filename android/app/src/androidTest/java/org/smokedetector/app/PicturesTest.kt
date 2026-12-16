package org.smokedetector.app

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/**
 * Not a check but a camera: pictures of every screen, page by page, in light and dark, English and German, at normal
 * and at 200 % font, for a person to look at. Runs only when asked for, with a build that allows pictures (README
 * "Pictures of the screens"); they are written to `/sdcard/Download/android-shots`.
 */
class PicturesTest : AppTest() {
    private val arguments = InstrumentationRegistry.getArguments()
    private var variant = ""

    @Test fun light_en_100() = pictures(dark = false, german = false, font = "1.0")
    @Test fun light_en_200() = pictures(dark = false, german = false, font = "2.0")
    @Test fun light_de_100() = pictures(dark = false, german = true, font = "1.0")
    @Test fun light_de_200() = pictures(dark = false, german = true, font = "2.0")
    @Test fun dark_en_100() = pictures(dark = true, german = false, font = "1.0")
    @Test fun dark_en_200() = pictures(dark = true, german = false, font = "2.0")
    @Test fun dark_de_100() = pictures(dark = true, german = true, font = "1.0")
    @Test fun dark_de_200() = pictures(dark = true, german = true, font = "2.0")

    @After
    fun asItWas() {
        if (variant.isEmpty()) return
        device.executeShellCommand("cmd uimode night no")
        device.executeShellCommand("settings put system font_scale 1.0")
    }

    private fun pictures(dark: Boolean, german: Boolean, font: String) {
        assumeTrue("pictures are taken only with -e pictures true", arguments.getString("pictures") == "true")
        check(BuildConfig.ALLOW_SCREENSHOTS) { "build with -Psmokedetector.allowScreenshots=true" }
        variant = listOf(if (dark) "dark" else "light", if (german) "de" else "en", font.take(1) + "00").joinToString("-")
        device.executeShellCommand("cmd uimode night ${if (dark) "yes" else "no"}")
        device.executeShellCommand("settings put system font_scale $font")
        if (german) device.executeShellCommand("cmd locale set-app-locales ${app.packageName} --locales de")
        device.executeShellCommand("mkdir -p $FOLDER/$variant")
        SystemClock.sleep(2_500)
        waitFor("the app is in front") { activity() != null }

        val ann = LocalServer.signedIn(ANN)
        val ben = LocalServer.signedIn(BEN)
        LocalServer.friends(ann, ben)
        ben.post("/duels", JSONObject().put("opponentId", ann.id).put("periodDays", 7))
        ann.speak(if (german) "de" else "en")

        seeScreen(R.string.login_title)
        shoot("01-login")
        tap(str(R.string.login_forgot))
        seeScreen(R.string.forgot_title)
        shoot("02-forgot")
        back()
        tap(str(R.string.login_register))
        seeScreen(R.string.register_title)
        tap(str(R.string.register_submit))
        toTop()
        shoot("03-register")
        back()
        logIn(ANN)
        tap(str(R.string.dashboard_other))
        toTop()
        shoot("04-today")
        back()
        openTab(R.string.nav_friends)
        see(BEN.name)
        shoot("05-friends")
        tap(hasContentDescription(str(R.string.friends_blockName, BEN.name)))
        see(str(R.string.friends_blockQuestion, BEN.name))
        shot("06-question")
        tap(str(R.string.friends_blockKeep))
        openTab(R.string.nav_duels)
        see(str(R.string.duels_newTitle))
        shoot("07-duels")
        openTab(R.string.nav_leagues)
        see(str(R.string.leagues_standings))
        shoot("08-leagues")
        openTab(R.string.nav_more)
        seeScreen(R.string.more_title)
        shoot("09-more")
        tap(str(R.string.nav_feed), part = true)
        seeScreen(R.string.feed_title)
        shoot("10-feed")
        back()
        tap(str(R.string.nav_progress), part = true)
        see(str(R.string.progressScreen_sources))
        shoot("11-progress")
        back()
        tap(str(R.string.nav_settings), part = true)
        see(str(R.string.settings_notifications_quietHours))
        shoot("12-settings")
        tap(hasText(str(R.string.settings_profile_timeZone)) and hasClickAction())
        shot("13-picker")
    }

    /** Every page of the screen from the top, a little of the page before at the top of each. */
    private fun shoot(name: String) {
        waitFor("nothing is loading") { !shows(hasText(str(R.string.common_loading))) }
        for (page in 1..MAX_PAGES) {
            shot("$name-$page")
            if (!shows(hasScrollAction())) return
            val scroll = compose.onAllNodes(hasScrollAction()).onFirst()
            val range = scroll.fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return
            if (range.value() >= range.maxValue()) return
            scroll.performTouchInput { swipe(bottomCenter.copy(y = bottom - 60f), topCenter.copy(y = 60f), durationMillis = 600) }
        }
    }

    private fun toTop() {
        compose.waitForIdle()
        repeat(MAX_PAGES) {
            val scroll = compose.onAllNodes(hasScrollAction()).onFirst()
            val range = scroll.fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return
            if (range.value() <= 0f) return
            scroll.performTouchInput { swipe(topCenter.copy(y = 60f), bottomCenter.copy(y = bottom - 60f), durationMillis = 300) }
            compose.waitForIdle()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(400)
        device.executeShellCommand("screencap -p $FOLDER/$variant/$name.png")
    }

    private companion object {
        const val FOLDER = "/sdcard/Download/android-shots"
        const val MAX_PAGES = 25
    }
}
