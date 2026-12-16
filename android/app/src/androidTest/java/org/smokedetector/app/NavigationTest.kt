package org.smokedetector.app

import org.junit.Assert.assertNotNull
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN

/** The main menu and the back button through every screen. */
class NavigationTest : AppTest() {
    @Test
    fun NFR_09_every_screen_opens_from_the_menu_and_the_back_button_leads_home_and_out() {
        LocalServer.signedIn(ANN)
        logIn(ANN)
        for ((tab, title) in listOf(R.string.nav_friends to R.string.friends_title, R.string.nav_duels to R.string.duels_title, R.string.nav_leagues to R.string.leagues_title, R.string.nav_more to R.string.more_title)) {
            openTab(tab)
            seeScreen(title)
            back()
            seeScreen(R.string.dashboard_title)
        }
        for ((link, title) in listOf(R.string.nav_feed to R.string.feed_title, R.string.nav_progress to R.string.progressScreen_title, R.string.nav_settings to R.string.settings_title)) {
            openTab(R.string.nav_more)
            seeScreen(R.string.more_title)
            tap(str(link), part = true)
            seeScreen(title)
            back()
            seeScreen(R.string.more_title)
            back()
            seeScreen(R.string.dashboard_title)
        }
        back()
        waitFor("the app closes") { activity() == null }
    }

    @Test
    fun NFR_09_before_the_login_the_back_button_returns_to_the_login() {
        for ((link, title) in listOf(R.string.login_register to R.string.register_title, R.string.login_forgot to R.string.forgot_title)) {
            tap(str(link))
            seeScreen(title)
            back()
            seeScreen(R.string.login_title)
        }
        assertNotNull("the app is still open", activity())
    }
}
