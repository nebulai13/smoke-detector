package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.ERIN
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.INVITE_CODE
import org.smokedetector.screens.testing.INVITE_URL
import org.smokedetector.screens.testing.Overview
import org.smokedetector.screens.testing.RequestData
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.friend
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.requestSent
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf

// What the audit of the friends screen found (HLD §6.2 "Changed after the audits"), ported from
// web/src/app/friends.audit.test.tsx, one test for each test there, in the same order.
//
// Dropped: "NFR-09: after a new code the focus is on the button that got it, not lost" (the focus is the UI's; that the
// screen is free again after a new code is in FriendsTest, "a new code replaces the old one").
// Adapted: "NFR-09: a question holds the keyboard also when the focus was clicked away, and the page behind cannot be
// used": the modal dialog, its focus and Escape are the UI's; the model's part is that nothing behind the question can be
// started while it is open, and that the back button (`keep`) closes it without a change.

class FriendsAuditTest {
    private suspend fun Device.open(overview: Overview = Overview()): FriendsModel {
        val app = signedIn()
        server.givenFriends(overview)

        return friendsOf(app)
    }

    @Test
    fun `FR-FRND-01 the code of an invite link that could not be sent is in the field, to be sent again`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { networkError() }
        app.inviteLinkOpened(INVITE_URL)

        val model = friendsOf(app)
        // Native: a request from a link goes out only after a yes.
        assertEquals(FriendsQuestionKind.Invite, model.state.value.question?.kind)
        model.confirm().join()

        assertEquals(text(StringKey.ProblemNoConnection), model.state.value.message)
        // Nothing else holds the code any more: the field is where it survives.
        assertEquals(INVITE_CODE, model.state.value.code)
        assertNull(app.heldInvite.value)

        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }
        model.sendCode().join()

        assertEquals("Your request to Erin is on its way. Erin has to accept it.", wordsOf(model.state.value.status))
        assertEquals(parse("""{"code":"K7M2QX9RTB"}"""), server.bodies("/friends/requests").last())
        assertEquals("", model.state.value.code)
    }

    @Test
    fun `FR-FRND-01 the spaces and dashes a chat program or a careful friend puts into a code are left out`() = screensTest {
        val model = open()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }

        // A hyphen, a non-breaking hyphen, an en dash and a minus sign, and a space of each kind.
        model.typeCode(" k7m2 qx9-rtb ")
        model.sendCode().join()
        model.typeCode("K7‑M2–QX 9R−TB")
        model.sendCode().join()

        assertEquals(List(2) { parse("""{"code":"K7M2QX9RTB"}""") }, server.bodies("/friends/requests"))
    }

    @Test
    fun `NFR-09 while one answer is on its way, no other action can be started and dropped`() = screensTest {
        val model = open(Overview(friends = listOf(friend(BOB)), incoming = listOf(RequestData(CAROL)), outgoing = listOf(RequestData(ERIN))))
        val gate = Gate()
        server.on("POST", "/friends/requests/decline") {
            gate.await()
            noContent()
        }

        val declining = model.decline(CAROL.userId)
        eventually { model.state.value.working == FriendsAction.Decline(CAROL.userId) }

        assertTrue(model.state.value.locked)
        // A question that is answered while something else runs would close and do nothing: so it cannot be opened.
        model.askRemove(BOB.userId)
        model.askBlock(BOB.userId)
        model.askRenew()
        assertNull(model.state.value.question)
        // And nothing else is sent (no handler would answer it: the test would fail).
        model.withdraw(ERIN.userId).join()
        model.nudge(BOB.userId).join()
        model.typeCode(INVITE_CODE)
        model.sendCode().join()
        assertEquals(0, server.requests("POST", "/friends/requests/withdraw").size)
        assertEquals(0, server.requests("POST", "/friends/requests").size)
        assertEquals(FriendsAction.Decline(CAROL.userId), model.state.value.working)

        gate.open()
        declining.join()

        assertFalse(model.state.value.locked)
        assertNull(model.state.value.working)
        model.askRemove(BOB.userId)
        assertEquals(FriendsQuestionKind.Remove, model.state.value.question?.kind)
    }

    @Test
    fun `NFR-09 a question is answered by its two answers only, and the back button is the safe one`() = screensTest {
        val model = open(Overview(friends = listOf(friend(BOB))))

        model.askRemove(BOB.userId)
        assertEquals(FriendsQuestionKind.Remove, model.state.value.question?.kind)
        // Nothing behind it can be asked while it is open.
        model.askBlock(BOB.userId)
        assertEquals(FriendsQuestionKind.Remove, model.state.value.question?.kind)

        model.keep()

        assertNull(model.state.value.question)
        assertEquals(0, server.requests("POST", "/friends/remove").size)
        assertEquals(listOf("Bob"), model.state.value.friends.map { it.name })
        assertFalse(model.state.value.locked)
    }

    @Test
    fun `FR-FRND-02 the question before removing promises only what is true`() = screensTest {
        val model = open(Overview(friends = listOf(friend(BOB))))

        model.askRemove(BOB.userId)

        // A running duel of the two ends, which Bob sees: "is not told" would be too much.
        val text = wordsOf(model.state.value.question?.text)!!
        assertEquals("You will not see each other any more. Running duels between you two end. Bob gets no message about it.", text)
        assertFalse(text.contains("is not told"))
    }
}
