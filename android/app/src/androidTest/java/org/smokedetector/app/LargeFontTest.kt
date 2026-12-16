package org.smokedetector.app

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.Hyphens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/** Font at 200 %, in German, whose words are the longer ones: nothing is cut off, and long words break with a hyphen. */
class LargeFontTest : AppTest() {
    @Before
    fun largeAndGerman() {
        device.executeShellCommand("settings put system font_scale 2.0")
        device.executeShellCommand("cmd locale set-app-locales ${app.packageName} --locales de")
        waitFor("the app is in German at 200 %") {
            SystemClock.sleep(300)
            activity()?.resources?.configuration?.let { it.fontScale == 2f && it.locales[0].language == "de" } == true
        }
    }

    @After
    fun asItWas() {
        device.executeShellCommand("settings put system font_scale 1.0")
    }

    @Test
    fun NFR_09_nothing_is_cut_off_at_twice_the_font_size() {
        val ann = LocalServer.signedIn(ANN)
        LocalServer.friends(ann, LocalServer.signedIn(BEN))
        ann.speak("de")
        check(R.string.login_title)
        tap(str(R.string.login_register))
        check(R.string.register_title)
        back()
        logIn(ANN)
        tap(str(R.string.dashboard_other))
        check(R.string.dashboard_title)
        back()
        openTab(R.string.nav_friends)
        see(BEN.name)
        check(R.string.friends_title)
        openTab(R.string.nav_duels)
        see(str(R.string.duels_newTitle))
        check(R.string.duels_title)
        openTab(R.string.nav_leagues)
        see(str(R.string.leagues_standings))
        check(R.string.leagues_title)
        openTab(R.string.nav_more)
        check(R.string.more_title)
        tap(str(R.string.nav_progress), part = true)
        see(str(R.string.progressScreen_sources))
        check(R.string.progressScreen_title)
        back()
        tap(str(R.string.nav_settings), part = true)
        see(str(R.string.settings_notifications_quietHours))
        check(R.string.settings_title)
        tap(hasText(str(R.string.settings_profile_timeZone)) and hasClickAction())
        compose.waitForIdle()
        check(R.string.settings_title)
    }

    /** Every text of the screen, also what is scrolled out of sight: none cut, all hyphenated as German. */
    private fun check(@StringRes title: Int) {
        seeScreen(title)
        compose.waitForIdle()
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull(::layout)
        val screen = str(title)
        assertEquals("$screen: cut off", emptyList<String>(), texts.filter(::isCut).map { it.layoutInput.text.text })
        val words = texts.filter { it.layoutInput.text.any(Char::isLetter) }
        assertEquals("$screen: a code with a hyphen", emptyList<String>(),
            words.filter { it.layoutInput.text.text.matches(CODE) && it.layoutInput.style.hyphens == Hyphens.Auto }.map { it.layoutInput.text.text })
        assertEquals(
            "$screen: not hyphenated as German", emptyList<String>(),
            words.filterNot { it.layoutInput.text.text.matches(CODE) }.filter { it.layoutInput.style.hyphens != Hyphens.Auto || it.layoutInput.style.localeList?.firstOrNull()?.language != "de" }
                .map { it.layoutInput.text.text },
        )
    }

    private companion object {
        /** An invite code: the one text that must not get a hyphen. */
        val CODE = Regex("[A-Z0-9]{10}")
    }

    /** An ellipsis, a line that has no room in the height, or one wider than its place. (`hasVisualOverflow` is also true for a text that only has a wider line box.) */
    private fun isCut(text: TextLayoutResult): Boolean = text.didOverflowHeight ||
        (0 until text.lineCount).any { text.isLineEllipsized(it) || text.getLineRight(it) - text.getLineLeft(it) > text.size.width + 1 }

    private fun layout(node: SemanticsNode): TextLayoutResult? {
        if (node.config.getOrNull(SemanticsProperties.EditableText) != null) return null
        val found = mutableListOf<TextLayoutResult>()
        compose.runOnUiThread { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(found) }
        return found.firstOrNull()
    }
}
