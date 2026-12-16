package org.smokedetector.app

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.smokedetector.app.LocalServer.ANN
import org.smokedetector.app.LocalServer.BEN

/** Friends, duels, leagues and the feed between two accounts: Ann uses the app, Ben answers through the API. */
class SocialTest : AppTest() {
    private lateinit var ann: LocalServer.Signed
    private lateinit var ben: LocalServer.Signed

    @Before
    fun twoAccounts() {
        ann = LocalServer.signedIn(ANN)
        ben = LocalServer.signedIn(BEN)
        LocalServer.strangers(ann, ben)
    }

    @Test
    fun FR_FRND_01_FR_FRND_02_a_request_with_a_code_is_answered_and_the_friend_can_be_removed() {
        logIn(ANN)
        openTab(R.string.nav_friends)
        see(str(R.string.friends_none))
        type(str(R.string.friends_code), "ABC")
        tap(str(R.string.friends_send))
        see(hasText(str(R.string.friends_codeFormat), substring = true))
        type(str(R.string.friends_code), ben.inviteCode.lowercase())
        tap(str(R.string.friends_send))
        see(str(R.string.friends_requestSent, BEN.name))
        see(str(R.string.friends_outgoing, BEN.name))

        ben.post("/friends/requests/accept", JSONObject().put("userId", ann.id))
        openTab(R.string.nav_today)
        openTab(R.string.nav_friends)
        see(BEN.name)
        see(str(R.string.friends_level, 0), part = true)

        tap(hasContentDescription(str(R.string.friends_removeName, BEN.name)))
        see(str(R.string.friends_removeQuestion, BEN.name))
        tap(str(R.string.friends_removeKeep, BEN.name))
        gone(str(R.string.friends_removeQuestion, BEN.name))
        tap(hasContentDescription(str(R.string.friends_removeName, BEN.name)))
        see(str(R.string.friends_removeQuestion, BEN.name))
        tap(hasText(str(R.string.friends_remove)) and hasClickAction() and hasAnyAncestor(isDialog()))
        see(str(R.string.friends_removed, BEN.name))
        assertEquals(0, ben.get("/friends").getJSONArray("friends").length())
    }

    @Test
    fun FR_FRND_02_a_request_of_somebody_else_is_shown_and_accepted() {
        ben.post("/friends/requests", JSONObject().put("code", ann.inviteCode))
        logIn(ANN)
        openTab(R.string.nav_friends)
        see(str(R.string.friends_incoming, BEN.name))
        tap(hasContentDescription(str(R.string.friends_acceptName, BEN.name)))
        see(str(R.string.friends_nowFriends, BEN.name))
        assertEquals(1, ben.get("/friends").getJSONArray("friends").length())
    }

    @Test
    fun FR_COMP_01_a_challenge_is_sent_accepted_and_shown_as_running_with_its_days() {
        LocalServer.friends(ann, ben)
        logIn(ANN)
        openTab(R.string.nav_duels)
        see(str(R.string.duels_newTitle))
        tap(hasText(BEN.name) and isSelectable())
        tap(hasText(str(R.string.duels_period7)) and isSelectable())
        tap(str(R.string.duels_challenge))
        see(str(R.string.duels_challenged, BEN.name))
        see(str(R.string.duels_outgoing, BEN.name))

        val duels = ben.get("/duels").getJSONArray("duels")
        val open = (0 until duels.length()).map { duels.getJSONObject(it) }.single { it.getString("status") == "proposed" }
        ben.post("/duels/accept", JSONObject().put("duelId", open.getString("id")))
        openTab(R.string.nav_today)
        openTab(R.string.nav_duels)
        see(str(R.string.duels_runningTitle))
        see(str(R.string.duels_against, BEN.name))
        see(str(R.string.duels_noDayYet))
    }

    @Test
    fun FR_COMP_06_FR_COMP_07_the_leagues_show_the_friend_and_every_period_opens() {
        LocalServer.friends(ann, ben)
        logIn(ANN)
        openTab(R.string.nav_leagues)
        see(str(R.string.leagues_running))
        see(BEN.name, part = true)
        for (kind in listOf(R.string.leagues_month, R.string.leagues_quarter, R.string.leagues_halfYear, R.string.leagues_xpOfWeek, R.string.leagues_week)) {
            tap(str(kind))
            see(str(R.string.leagues_standings))
            see(BEN.name, part = true)
        }
        tap(str(R.string.leagues_before))
        see(str(R.string.leagues_current))
    }

    @Test
    fun FR_SOC_01_FR_GAME_08_FR_GAME_09_the_feed_and_the_progress_of_a_new_account_show_their_empty_states() {
        logIn(ANN)
        openTab(R.string.nav_more)
        tap(str(R.string.nav_feed), part = true)
        seeScreen(R.string.feed_title)
        see(str(R.string.feed_empty))
        back()
        tap(str(R.string.nav_progress), part = true)
        seeScreen(R.string.progressScreen_title)
        see(str(R.string.progressScreen_badges))
        see(str(R.string.progressScreen_disclaimer))
        see(str(R.string.progressScreen_sources))
    }
}
