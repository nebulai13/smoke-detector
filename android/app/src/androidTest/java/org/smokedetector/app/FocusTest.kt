package org.smokedetector.app

import android.content.pm.ActivityInfo
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/**
 * Where the focus goes (NFR-09), as on the web (`web/src/app/hooks.ts`, `Notice.tsx`): TalkBack and a keyboard follow
 * it. A new screen: its title. After a button: the first field with a problem; without one the alert; without one the
 * button itself, or the heading above it when it is gone. A problem nobody asked for (a list that could not load when
 * the screen opened) is read out and leaves the focus alone.
 *
 * What TalkBack makes of it, only a person hears.
 */
class FocusTest : AppTest() {
    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun titleHasFocus(@StringRes title: Int) = see(hasText(str(title)) and heading and isFocused())

    private fun fieldHasFocus(label: String) = see(hasText(label) and hasSetTextAction() and isFocused())

    /** Buttons take the focus only outside the touch mode (or with TalkBack): as with a keyboard. */
    /** Out of touch mode, as a person with a keyboard is: by a key. `setInTouchMode` alone reaches an open window only since Android 13. */
    private fun withKeyboard() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_TAB)
        compose.waitForIdle()
    }

    /** An address without an account, a new one each time: the server locks an address after a few refused logins. */
    private fun nobody() = "android-nobody-${android.os.SystemClock.elapsedRealtimeNanos()}@example.org"

    @After
    fun touchAgain() = InstrumentationRegistry.getInstrumentation().setInTouchMode(true)

    @Test
    fun NFR_09_every_screen_that_opens_has_the_focus_on_its_title() {
        LocalServer.signedIn(ANN)
        titleHasFocus(R.string.login_title)
        tap(str(R.string.login_register))
        titleHasFocus(R.string.register_title)
        back()
        titleHasFocus(R.string.login_title)
        tap(str(R.string.login_forgot))
        titleHasFocus(R.string.forgot_title)
        back()
        logIn(ANN)
        titleHasFocus(R.string.dashboard_title)
        for ((tab, title) in listOf(
            R.string.nav_friends to R.string.friends_title, R.string.nav_duels to R.string.duels_title,
            R.string.nav_leagues to R.string.leagues_title, R.string.nav_more to R.string.more_title,
        )) {
            openTab(tab)
            titleHasFocus(title)
        }
        tap(str(R.string.nav_settings), part = true)
        titleHasFocus(R.string.settings_title)
        back()
        titleHasFocus(R.string.more_title)
    }

    @Test
    fun NFR_09_the_first_field_with_a_problem_has_the_focus_also_when_it_is_the_same_one_again() {
        seeScreen(R.string.login_title)
        tap(str(R.string.login_submit))
        fieldHasFocus(str(R.string.common_email))
        tap(str(R.string.login_forgot))
        back()
        titleHasFocus(R.string.login_title)
        tap(str(R.string.login_submit))
        fieldHasFocus(str(R.string.common_email))

        tap(str(R.string.login_register))
        titleHasFocus(R.string.register_title)
        tap(str(R.string.register_submit))
        fieldHasFocus(str(R.string.register_displayName))
        type(str(R.string.register_displayName), "Somebody")
        tap(str(R.string.register_submit))
        fieldHasFocus(str(R.string.common_email))
        type(str(R.string.common_password), "a-long-enough-password")
        fieldHasFocus(str(R.string.common_password))
        // The very same problem again: the state does not change, the focus goes there all the same.
        tap(str(R.string.register_submit))
        fieldHasFocus(str(R.string.common_email))
    }

    @Test
    fun NFR_09_a_problem_of_no_field_has_the_focus_and_typing_takes_it_back() {
        seeScreen(R.string.login_title)
        type(str(R.string.common_email), nobody())
        type(str(R.string.common_password), "not-the-password")
        tap(str(R.string.login_submit))
        see(hasText(str(R.string.problem_invalidCredentials)) and isFocused())
        type(str(R.string.common_password), LocalServer.PASSWORD)
        fieldHasFocus(str(R.string.common_password))
        compose.waitForIdle()
        fieldHasFocus(str(R.string.common_password))
    }

    @Test
    fun NFR_09_who_goes_to_a_field_while_a_button_works_stays_there() {
        seeScreen(R.string.login_title)
        type(str(R.string.common_email), nobody())
        type(str(R.string.common_password), "not-the-password")
        tap(str(R.string.login_submit))
        // The answer is still on its way: no waiting for it here.
        compose.onAllNodes(hasText(str(R.string.common_email)) and hasSetTextAction()).onFirst().performClick()
        see(str(R.string.problem_invalidCredentials))
        android.os.SystemClock.sleep(500)
        fieldHasFocus(str(R.string.common_email))
    }

    @Test
    fun NFR_09_a_part_of_the_settings_keeps_to_its_own_problems() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        openTab(R.string.nav_more)
        tap(str(R.string.nav_settings), part = true)
        seeScreen(R.string.settings_title)
        see(hasText(str(R.string.settings_profile_displayName)) and hasSetTextAction()).performTextReplacement("")
        // Typing leaves the focus in the other part's field: each button then has to bring it to its own.
        type(str(R.string.onboarding_target), "")
        tap(str(R.string.settings_profile_save))
        fieldHasFocus(str(R.string.settings_profile_displayName))
        tap(str(R.string.settings_plan_save))
        fieldHasFocus(str(R.string.onboarding_target))
    }

    @Test
    fun NFR_09_a_list_that_cannot_load_is_read_out_and_leaves_the_focus_on_the_title() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        flightMode(on = true)
        openTab(R.string.nav_friends)
        see(str(R.string.common_tryAgain))
        compose.waitForIdle()
        titleHasFocus(R.string.friends_title)
        // Asked for by the person, the same problem has it.
        tap(str(R.string.common_tryAgain))
        see(hasText(str(R.string.problem_noConnection)) and isFocused())
        flightMode(on = false)
        // The button goes with the problem: the heading above it has the focus then.
        tap(str(R.string.common_tryAgain))
        titleHasFocus(R.string.friends_title)
    }

    @Test
    fun NFR_09_after_a_log_and_its_undo_the_focus_is_on_the_big_button() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        withKeyboard()
        tap(str(R.string.dashboard_other))
        tap(hasText("+1 Cigar") and hasClickAction())
        val big = hasText("+1", substring = true) and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        see(big and isFocused())
        tap(str(R.string.dashboard_undo))
        see(big and isFocused())
        // The list closed without a choice: back on what opened it.
        tap(str(R.string.dashboard_other))
        back()
        see(hasText(str(R.string.dashboard_other)) and isFocused())
    }

    @Test
    fun NFR_09_who_only_touches_sees_no_focus_mark_on_a_button() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        tap(hasText("+1", substring = true) and hasClickAction())
        tap(str(R.string.dashboard_undo))
        compose.waitForIdle()
        android.os.SystemClock.sleep(500)
        compose.waitForIdle()
        check(!shows(isFocused() and hasClickAction())) { "a button has the focus after a tap" }
    }

    @Test
    fun NFR_09_a_button_that_was_busy_and_one_that_asked_a_question_have_the_focus_back() {
        LocalServer.friends(LocalServer.signedIn(ANN), LocalServer.signedIn(BEN))
        logIn(ANN)
        withKeyboard()
        openTab(R.string.nav_friends)
        seeScreen(R.string.friends_title)
        val block = hasContentDescription(str(R.string.friends_blockName, BEN.name))
        tap(block)
        see(hasText(str(R.string.friends_blockKeep)) and isFocused())
        tap(str(R.string.friends_blockKeep))
        see(block and isFocused())

        openTab(R.string.nav_more)
        tap(str(R.string.nav_settings), part = true)
        tap(str(R.string.settings_profile_save))
        see(hasText(str(R.string.settings_profile_save)) and isFocused())
    }

    @Test
    fun NFR_09_a_rotation_does_not_take_the_screen_back_to_its_title() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        openTab(R.string.nav_more)
        tap(str(R.string.nav_settings), part = true)
        seeScreen(R.string.settings_title)
        type(str(R.string.settings_delete_password), "x")
        try {
            turn(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
            waitFor("the phone lies on its side") { (activity()?.resources?.configuration?.screenWidthDp ?: 0) > 600 }
            seeScreen(R.string.settings_title)
            compose.waitForIdle()
            check(!shows(hasText(str(R.string.settings_title)) and heading and isFocused())) { "the title took the focus after the rotation" }
        } finally {
            turn(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }

    private fun turn(orientation: Int) {
        val shown = activity() ?: return
        compose.runOnUiThread { shown.requestedOrientation = orientation }
    }
}
