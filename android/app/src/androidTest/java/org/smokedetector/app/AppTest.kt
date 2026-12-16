package org.smokedetector.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.smokedetector.app.LocalServer.Person
import java.util.Locale

/**
 * A test of the whole app: the real activity and application against the local server. The app starts signed out (its
 * data is cleared before every test), in the emulator's language (English), and is driven by the words on its screens.
 */
abstract class AppTest {
    /** Not the rule that starts the activity: it loses sight of it as soon as another intent (a link) reaches it. */
    @get:Rule
    val compose = createEmptyComposeRule()

    protected val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected val app: SmokeDetectorApp
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SmokeDetectorApp

    @Before
    fun openTheApp() {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("the app is in front") { activity() != null }
    }

    /** The activity in front, `null` when the app was left. */
    protected fun activity(): Activity? {
        var found: Activity? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
        }
        return found
    }

    /** Waits for something that is not on the app's screen (the server, the system); the app goes on meanwhile. */
    protected fun waitFor(what: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + PATIENCE_MS
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < until) { "waited ${PATIENCE_MS / 1000} s: $what" }
            SystemClock.sleep(100)
        }
    }

    @After
    fun backOnline() {
        flightMode(on = false)
    }

    protected fun str(@StringRes id: Int, vararg args: Any): String = (accountWords ?: app).getString(id, *args)

    /** The words of an account that speaks another language than the device: from the login on. */
    private var accountWords: Context? = null

    // --- what is on the screen ---

    /** `false` too while another app is in front (the system's picker). */
    protected fun shows(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    /**
     * Waits for something another app shows. The app under test goes on only while the Compose rule is asked to wait:
     * `UiDevice.wait` alone would stop what opens the other app.
     */
    protected fun seeOutside(selector: BySelector) {
        compose.waitUntil("$selector is shown", PATIENCE_MS) { device.hasObject(selector) }
    }

    /** Waits until [text] is on the screen (anywhere in its scrolling content). */
    protected fun see(text: String, part: Boolean = false): SemanticsNodeInteraction = see(hasText(text, substring = part))

    protected fun see(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitUntil("${matcher.description} is shown", PATIENCE_MS) { shows(matcher) }
        return compose.onAllNodes(matcher).onFirst()
    }

    protected fun gone(text: String) {
        compose.waitUntil("\"$text\" is gone", PATIENCE_MS) { !shows(hasText(text)) }
    }

    /** The screen's title: its heading, not the entry of the menu with the same word. */
    protected fun seeScreen(@StringRes title: Int): SemanticsNodeInteraction =
        see(hasText(str(title)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    // --- what a person does ---

    protected fun tap(text: String, part: Boolean = false) = tap(hasText(text, substring = part) and hasClickAction() and !isTab)

    protected fun tap(matcher: SemanticsMatcher) {
        val node = see(matcher)
        if (shows(matcher and hasAnyAncestor(hasScrollAction()))) node.performScrollTo()
        node.performClick()
    }

    protected fun openTab(@StringRes name: Int) = tap(hasText(str(name)) and isTab)

    protected fun type(label: String, value: String) {
        val field = see(hasText(label) and hasSetTextAction())
        field.performScrollTo()
        field.performTextReplacement(value)
    }

    protected fun back() {
        compose.waitForIdle()
        val shown = activity() as MainActivity
        compose.runOnUiThread { shown.onBackPressedDispatcher.onBackPressed() }
    }

    /** Logs in on the login screen and waits for the dashboard, which is in [language] (`null`: the device's). */
    protected fun logIn(person: Person, language: String? = null) {
        seeScreen(R.string.login_title)
        type(str(R.string.common_email), person.email)
        type(str(R.string.common_password), LocalServer.PASSWORD)
        tap(str(R.string.login_submit))
        accountWords = language?.let {
            app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(it)) })
        }
        seeScreen(R.string.dashboard_title)
        see(str(R.string.dashboard_countTitle))
    }

    protected fun flightMode(on: Boolean) {
        device.executeShellCommand("cmd connectivity airplane-mode ${if (on) "enable" else "disable"}")
        // The command returns before the network is gone or back.
        val networks = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(ConnectivityManager::class.java)
        val until = SystemClock.elapsedRealtime() + PATIENCE_MS
        while ((networks.activeNetwork == null) != on) {
            check(SystemClock.elapsedRealtime() < until) { "flight mode ${if (on) "on" else "off"} had no effect" }
            SystemClock.sleep(50)
        }
    }

    protected companion object {
        const val PATIENCE_MS = 30_000L
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    }
}
