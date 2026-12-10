package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text

// The main menu with "More" (HLD §6.2 "The main menu"), ported from web/src/app/more.test.tsx: one test for each test
// there (the `it.each` is one parameterized test), in the same order, on `AppModel` and `MoreModel`. Opening a screen
// asks nothing here: the screens' models are made by the UI, and their tests are FeedTest, ProgressTest and
// SettingsTest.
//
// Adapted: a link's `href` is `MoreLink.route`; `aria-current` is `AppModel.mainTab`; the back button is
// `AppModel.back()`. The cases "/feed/" and "/more/" of the `it.each` (an address with a slash at its end) are dropped:
// an app has no addresses. The menu's words are checked in strings.xml (the bar itself is the UI's).

class MoreTest {
    @Test
    fun `the menu has five entries, in this order`() = screensTest {
        signedIn()

        assertEquals(listOf("Today", "Friends", "Duels", "Leagues", "More"), MainTab.entries.map { say(text(it.words)) })
        assertEquals(listOf(Route.Home, Route.Friends, Route.Duels, Route.Leagues, Route.More), MainTab.entries.map { it.route })
    }

    @Test
    fun `"More" is a page that leads to the feed, the progress and the settings, each with a word on what is there`() = screensTest {
        val app = signedIn()

        app.openMain(MainTab.More)

        assertEquals(Route.More, app.route.value)
        assertEquals(MainTab.More, app.mainTab.value)
        assertEquals("More", say(text(StringKey.MoreTitle)))
        val links = app.more().links
        assertEquals(listOf(Route.Feed, Route.Progress, Route.Settings), links.map { it.route })
        assertEquals(listOf("Feed", "Progress", "Settings"), links.map { say(text(it.title)) })
        assertEquals(
            listOf("What you and your friends reached.", "Your badges and health milestones.", "Your profile, what friends see, notifications and your data."),
            links.map { say(text(it.line)) },
        )
    }

    @ParameterizedTest(name = "on {0} the menu marks \"More\", and nothing else")
    @ValueSource(strings = ["Feed", "Progress", "Settings", "More"])
    fun `on a page behind "More" the menu marks "More", and nothing else`(screen: String) = screensTest {
        val app = signedIn()
        val route = listOf(Route.Feed, Route.Progress, Route.Settings, Route.More).single { it.toString() == screen }

        app.open(route)

        assertEquals(route, app.route.value)
        assertEquals(MainTab.More, app.mainTab.value)
    }

    @Test
    fun `on the dashboard the menu marks "Today" and not "More"`() = screensTest {
        val app = signedIn()

        assertEquals(MainTab.Today, app.mainTab.value)
    }

    @Test
    fun `the back button leads from a page behind "More" back to "More"`() = screensTest {
        val app = signedIn()
        app.openMain(MainTab.More)

        app.more().open(Route.Feed)
        assertEquals(Route.Feed, app.route.value)

        assertTrue(app.back())
        assertEquals(Route.More, app.route.value)
        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)
        assertFalse(app.back())
    }

    @Test
    fun `nobody who is signed out sees "More"`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.More)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.more() }
    }

    @Test
    fun `FR-I18N-01 in German`() = screensTest {
        signedIn(member(locale = Language.De))

        assertEquals("Mehr", say(text(StringKey.MoreTitle), "de"))
        assertEquals(listOf("Heute", "Freunde", "Duelle", "Ligen", "Mehr"), MainTab.entries.map { say(text(it.words), "de") })
        assertEquals(listOf("Feed", "Fortschritt", "Einstellungen"), listOf(StringKey.NavFeed, StringKey.NavProgress, StringKey.NavSettings).map { say(text(it), "de") })
    }
}
