package org.smokedetector.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.filters.SdkSuppress
import org.junit.Before
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/**
 * Compose's accessibility checks (Google's Accessibility Test Framework) on every screen, page by page from the top to
 * the bottom: names for everything that can be tapped, targets of 48 dp, no two things alike that do something else.
 * What they cannot judge is how it sounds: that takes a person with TalkBack.
 */
@SdkSuppress(minSdkVersion = 34)
class AccessibilityTest : AppTest() {
    @Before
    fun checks() = compose.enableAccessibilityChecks()

    private fun check() {
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().tryPerformAccessibilityChecks()
    }

    /** Checks what is on the screen, scrolls on, and again, until the last page. */
    private fun checkPages() {
        repeat(MAX_PAGES) {
            check()
            if (!shows(hasScrollAction())) return
            val scroll = compose.onAllNodes(hasScrollAction()).onFirst()
            val range = scroll.fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return
            if (range.value() >= range.maxValue()) return
            scroll.performTouchInput { swipeUp() }
        }
        error("the screen has more than $MAX_PAGES pages")
    }

    @Test
    fun NFR_09_the_screens_before_the_login() {
        seeScreen(R.string.login_title)
        checkPages()
        tap(str(R.string.login_submit))
        checkPages()
        tap(str(R.string.login_forgot))
        seeScreen(R.string.forgot_title)
        checkPages()
        back()
        tap(str(R.string.login_register))
        seeScreen(R.string.register_title)
        tap(str(R.string.register_submit))
        checkPages()
    }

    @Test
    fun NFR_09_the_dashboard_friends_duels_and_leagues() {
        LocalServer.friends(LocalServer.signedIn(ANN), LocalServer.signedIn(BEN))
        logIn(ANN)
        tap(str(R.string.dashboard_other))
        checkPages()
        back()

        openTab(R.string.nav_friends)
        seeScreen(R.string.friends_title)
        see(BEN.name)
        checkPages()
        tap(hasContentDescription(str(R.string.friends_blockName, BEN.name)))
        see(str(R.string.friends_blockQuestion, BEN.name))
        check()
        tap(str(R.string.friends_blockKeep))

        openTab(R.string.nav_duels)
        seeScreen(R.string.duels_title)
        see(str(R.string.duels_newTitle))
        checkPages()
        openTab(R.string.nav_leagues)
        seeScreen(R.string.leagues_title)
        see(str(R.string.leagues_standings))
        checkPages()
    }

    @Test
    fun NFR_09_the_screens_behind_more() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        openTab(R.string.nav_more)
        seeScreen(R.string.more_title)
        checkPages()
        tap(str(R.string.nav_feed), part = true)
        seeScreen(R.string.feed_title)
        checkPages()
        back()
        tap(str(R.string.nav_progress), part = true)
        seeScreen(R.string.progressScreen_title)
        see(str(R.string.progressScreen_sources))
        checkPages()
        back()
        tap(str(R.string.nav_settings), part = true)
        seeScreen(R.string.settings_title)
        see(str(R.string.settings_notifications_quietHours))
        checkPages()
        tap(hasText(str(R.string.settings_profile_timeZone)) and hasClickAction())
        check()
    }

    private companion object {
        const val MAX_PAGES = 25
    }
}
