package org.smokedetector.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/** What other apps can start the app with: an invite link, and the type of a tapped notification. */
class IntentTest : AppTest() {
    private fun link(code: String) =
        device.executeShellCommand("am start -a android.intent.action.VIEW -d smokedetector://invite#$code -p ${app.packageName}")

    private fun notification(type: String) =
        device.executeShellCommand("am start -n ${app.packageName}/.MainActivity --es type $type")

    @Test
    fun FR_FRND_01_a_link_is_asked_about_first_and_sends_nothing_by_itself() {
        val ann = LocalServer.signedIn(ANN)
        val ben = LocalServer.signedIn(BEN)
        LocalServer.strangers(ann, ben)
        logIn(ANN)
        link(ben.inviteCode)
        seeScreen(R.string.friends_title)
        see(str(R.string.friends_confirmInvite))
        assertEquals("nothing is sent yet", 0, ben.get("/friends").getJSONArray("incoming").length())
        // A second link while the question is open: still one question, still nothing sent.
        link("K7M2QX9RTB")
        see(str(R.string.friends_confirmInvite))
        tap(str(R.string.friends_inviteDismiss))
        gone(str(R.string.friends_confirmInvite))
        assertEquals(0, ben.get("/friends").getJSONArray("incoming").length())
        assertEquals(0, ann.get("/friends").getJSONArray("outgoing").length())
    }

    @Test
    fun FR_FRND_01_a_link_signed_out_explains_the_login_and_keeps_a_registration_being_typed() {
        seeScreen(R.string.login_title)
        tap(str(R.string.login_register))
        seeScreen(R.string.register_title)
        type(str(R.string.register_displayName), "Typed Already")
        link("K7M2QX9RTB")
        compose.waitForIdle()
        Thread.sleep(1_500)
        seeScreen(R.string.register_title)
        assertTrue("the form is kept", shows(hasText("Typed Already") and hasSetTextAction()))
        back()
        seeScreen(R.string.login_title)
        see(str(R.string.login_invite))
    }

    @Test
    fun FR_NOTIF_02_a_tapped_notification_opens_its_screen_and_an_unknown_type_opens_nothing() {
        LocalServer.signedIn(ANN)
        notification("duel_result")
        Thread.sleep(1_500)
        seeScreen(R.string.login_title)
        logIn(ANN)
        // Signed out when it was tapped: the target is dropped, the login leads home.
        seeScreen(R.string.dashboard_title)
        notification("nonsense")
        Thread.sleep(1_500)
        seeScreen(R.string.dashboard_title)
        notification("duel_result")
        seeScreen(R.string.duels_title)
    }
}
