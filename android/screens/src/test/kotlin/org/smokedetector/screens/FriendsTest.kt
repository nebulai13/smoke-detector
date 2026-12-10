package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.BlockData
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.DAVE
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.ERIN
import org.smokedetector.screens.testing.FriendData
import org.smokedetector.screens.testing.FriendsServer
import org.smokedetector.screens.testing.INVITE_CODE
import org.smokedetector.screens.testing.INVITE_URL
import org.smokedetector.screens.testing.Overview
import org.smokedetector.screens.testing.RequestData
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.friend
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenDone
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.inviteJson
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.logIn
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requestSent
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.userReference
import org.smokedetector.screens.testing.wordsOf

// The friends screen (SRS FR-FRND-01 to FR-FRND-04; HLD §4.7, §6.2 "The friends screen", "The invite link"), ported
// from web/src/app/friends.test.tsx: one test for each test there (an `it.each` is one parameterized test), in the same
// order, on the screen model with the fake server.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - What the web reads on the page is read in the state: the texts as keys with their arguments, and where the words
//   matter also as the words of strings.xml (`wordsOf`). Headings, the window title and the buttons' labels are the
//   UI's static words; a button's spoken name ("Accept Carol") is built by the UI from the name.
// - The main menu is `AppModel.openMain` and `AppModel.mainTab` (`aria-current`).
// - The invite LINK is a link the app was opened with (`AppModel.inviteLinkOpened`, the app module receives it): the
//   address bar, a reload and the history of the web become "the invite is taken once". Changed in meaning (decided
//   for the native apps, after the audit of the iOS port): any app or web page can fire the app's link, so a request
//   from a link goes out only after the user says yes to a question (`FriendsQuestionKind.Invite`); the web sends it
//   at once. The three invite-link tests below confirm the question before they expect the request.
// - "Copy the link" is the UI's (the clipboard, the share sheet): the model holds the link the server built.
// - A modal question is a state (`question`) with its two answers (`keep`, `confirm`).
//
// Dropped: "FR-FRND-01: a browser that does not let the app copy shows the link to copy by hand": Android's clipboard
// does not refuse an app in front, and the share sheet is offered as well.

class FriendsTest {
    private class Screen(val app: AppModel, val model: FriendsModel, val lists: FriendsServer) {
        val state: FriendsState get() = model.state.value
    }

    private suspend fun Device.open(overview: Overview = Overview(), blocked: List<BlockData> = emptyList()): Screen {
        val app = signedIn()
        val lists = server.givenFriends(overview, blocked)

        return Screen(app, friendsOf(app), lists)
    }

    private fun FriendsState.card(name: String): FriendCard = friends.single { it.name == name }

    /** The question before a request from an invite link (native, see above), with the code the link brought. */
    private fun assertInviteQuestion(model: FriendsModel) {
        val question = model.state.value.question
        assertEquals(
            FriendsQuestion(FriendsQuestionKind.Invite, null, text(StringKey.FriendsConfirmInvite), null, text(StringKey.FriendsInviteDismiss), text(StringKey.FriendsSend), INVITE_CODE),
            question,
        )
        assertEquals("Send a friend request with this invite code?", wordsOf(question!!.title))
    }

    @Test
    fun `the dashboard and the friends screen lead to each other`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        assertEquals(MainTab.Today, app.mainTab.value)

        app.openMain(MainTab.Friends)

        assertEquals(Route.Friends, app.route.value)
        assertEquals(MainTab.Friends, app.mainTab.value)
        assertEquals("Friends", wordsOf(text(StringKey.FriendsTitle)))

        app.openMain(MainTab.Today)
        assertEquals(Route.Home, app.route.value)
        assertEquals(MainTab.Today, app.mainTab.value)
    }

    @Test
    fun `FR-FRND-02 nobody who is signed out sees the friends screen`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.openMain(MainTab.Friends)

        assertEquals(Route.Login, app.route.value)
        assertNull(app.mainTab.value)
        failure<IllegalStateException> { app.friends(scope) }
    }

    @Test
    fun `FR-FRND-03 lists the friends with level, XP, streaks and how many badges`() = screensTest {
        val screen = open(
            Overview(
                friends = listOf(
                    friend(BOB),
                    FriendData(CAROL, level = 0, xp = 0, checkInStreak = 1 to 1, badges = listOf("first_check_in")),
                ),
            ),
        )

        val friends = screen.state.friends
        assertEquals(listOf("Bob", "Carol"), friends.map { it.name })
        assertEquals("Level 4", wordsOf(friends[0].level))
        // Pinned (the web groups XP): the model gives the number as an Amount, the UI groups it for the language.
        assertEquals(text(StringKey.FriendsXp, Amount(1250)), friends[0].xp)
        assertEquals("1,250 XP", wordsOf(friends[0].xp))
        assertEquals("Check-in streak: 6 days", wordsOf(friends[0].checkInStreak))
        assertEquals("Under-limit streak: 1 day", wordsOf(friends[0].underLimitStreak))
        assertEquals("2 badges", wordsOf(friends[0].badgeCount))
        assertEquals("Level 0", wordsOf(friends[1].level))
        assertEquals("Check-in streak: 1 day", wordsOf(friends[1].checkInStreak))
        assertEquals(plural(PluralKey.FriendsBadges, 1), friends[1].badgeCount)
        assertEquals("1 badge", wordsOf(friends[1].badgeCount))
    }

    @Test
    fun `FR-FRND-03 without friends it says how to get one`() = screensTest {
        val screen = open()

        assertEquals("No friends yet. Send your invite link to somebody, or type in their code.", wordsOf(screen.state.noFriends))
        assertTrue(screen.state.loaded)
        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
        assertEquals(emptyList<PersonLine>(), screen.state.outgoing)
        assertEquals(emptyList<PersonLine>(), screen.state.blocked)
    }

    @Test
    fun `FR-FRND-01 a request to the user is accepted, and the two are friends`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(CAROL))))
        server.on("POST", "/friends/requests/accept") { json(FriendData(CAROL, level = 2).json()) }
        assertEquals("Carol wants to be your friend.", wordsOf(screen.state.incoming.single().line))

        screen.model.accept(CAROL.userId).join()

        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
        assertEquals(listOf(userReference(CAROL)), server.bodies("/friends/requests/accept"))
        assertEquals(listOf("Carol"), screen.state.friends.map { it.name })
        assertEquals("Level 2", wordsOf(screen.state.card("Carol").level))
        assertEquals("You and Carol are friends now.", wordsOf(screen.state.status))
        assertNull(screen.state.noFriends)
    }

    @Test
    fun `FR-FRND-01 a request to the user is declined and leaves no trace`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(CAROL))))
        server.givenDone("/friends/requests/decline")

        screen.model.decline(CAROL.userId).join()

        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
        assertEquals(listOf(userReference(CAROL)), server.bodies("/friends/requests/decline"))
        assertEquals(emptyList<FriendCard>(), screen.state.friends)
        assertEquals(text(StringKey.FriendsDeclined, "Carol"), screen.state.status)
    }

    @Test
    fun `FR-FRND-04 accepting with 50 friends says why it does not work, and the request stays`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(CAROL))))
        server.on("POST", "/friends/requests/accept") { problem(409, "friend_limit_reached") }

        screen.model.accept(CAROL.userId).join()

        assertEquals(
            "You have 50 friends and open requests of your own. Remove one, or take a request back.",
            wordsOf(screen.state.message),
        )
        assertEquals(listOf("Carol"), screen.state.incoming.map { it.name })
        assertFalse(screen.state.locked)
    }

    @Test
    fun `FR-FRND-01 a request that is gone meanwhile says so and the list is loaded again`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(CAROL))))
        server.on("POST", "/friends/requests/accept") { problem(404, "friend_request_not_found") }
        screen.lists.overview = Overview()

        screen.model.accept(CAROL.userId).join()

        assertEquals("This request is not there any more.", wordsOf(screen.state.message))
        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
    }

    @Test
    fun `FR-FRND-01 an own request waits and can be taken back`() = screensTest {
        val screen = open(Overview(outgoing = listOf(RequestData(DAVE))))
        server.givenDone("/friends/requests/withdraw")
        assertEquals("Waiting for Dave.", wordsOf(screen.state.outgoing.single().line))
        assertEquals("Take back the request to Dave", wordsOf(text(StringKey.FriendsWithdrawName, "Dave")))

        screen.model.withdraw(DAVE.userId).join()

        assertEquals(emptyList<PersonLine>(), screen.state.outgoing)
        assertEquals(listOf(userReference(DAVE)), server.bodies("/friends/requests/withdraw"))
        assertEquals(text(StringKey.FriendsWithdrawn, "Dave"), screen.state.status)
    }

    @Test
    fun `FR-FRND-01 shows the invite code and holds the link the server built, to copy or share`() = screensTest {
        // Adapted: copying (and the share sheet) is the UI's; the model holds the code and the server's link as they came.
        val screen = open()

        assertEquals(InviteView(INVITE_CODE, INVITE_URL), screen.state.invite)
        assertEquals(
            "Whoever has this code can ask to be your friend. You still decide.",
            wordsOf(text(StringKey.FriendsInviteText)),
        )
        assertEquals("Copied.", wordsOf(text(StringKey.FriendsCopied)))
    }

    @Test
    fun `FR-FRND-01 a new code replaces the old one, after a question`() = screensTest {
        val screen = open()
        server.on("POST", "/me/invite") { json(inviteJson("Z9Y8X7W6V5")) }

        screen.model.askRenew()
        val question = screen.state.question
        assertNotNull(question)
        assertEquals(FriendsQuestionKind.Renew, question!!.kind)
        assertEquals("Get a new code?", wordsOf(question.title))
        assertEquals("The old code and its link stop working at once. Requests that were sent with it stay.", wordsOf(question.text))
        assertEquals("Keep the code", wordsOf(question.safe))
        assertEquals("Get a new code", wordsOf(question.act))
        screen.model.keep()
        assertNull(screen.state.question)
        assertEquals(0, server.requests("POST", "/me/invite").size)
        assertEquals(INVITE_CODE, screen.state.invite?.code)

        screen.model.askRenew()
        screen.model.confirm().join()

        assertNull(screen.state.question)
        assertEquals(InviteView("Z9Y8X7W6V5", "https://app.example.org/invite#Z9Y8X7W6V5"), screen.state.invite)
        assertEquals(1, server.requests("POST", "/me/invite").size)
        // The request has no body.
        assertNull(server.requests("POST", "/me/invite").single().json)
        assertEquals(text(StringKey.FriendsRenewed), screen.state.status)
    }

    @Test
    fun `FR-FRND-01 a code that was typed in sends a request, which then waits`() = screensTest {
        val screen = open()
        server.on("POST", "/friends/requests") {
            screen.lists.overview = Overview(outgoing = listOf(RequestData(ERIN, "2026-12-02T12:00:00Z")))
            requestSent("pending", ERIN)
        }

        // Small letters and the spaces a chat program adds are fine.
        screen.model.typeCode(" k7m2qx9rtb ")
        screen.model.sendCode().join()

        assertEquals("Your request to Erin is on its way. Erin has to accept it.", wordsOf(screen.state.status))
        assertEquals(listOf(parse("""{"code":"K7M2QX9RTB"}""")), server.bodies("/friends/requests"))
        assertEquals("Waiting for Erin.", wordsOf(screen.state.outgoing.single().line))
        assertEquals("", screen.state.code)
        assertNull(screen.state.codeError)
    }

    @Test
    fun `FR-FRND-01 when the other one had asked already, the two are friends at once`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(ERIN))))
        server.on("POST", "/friends/requests") {
            screen.lists.overview = Overview(friends = listOf(friend(ERIN)))
            requestSent("accepted", ERIN)
        }

        screen.model.typeCode(INVITE_CODE)
        screen.model.sendCode().join()

        assertEquals("You and Erin are friends now.", wordsOf(screen.state.status))
        assertEquals(listOf("Erin"), screen.state.friends.map { it.name })
        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
    }

    @ParameterizedTest(name = "FR-FRND-01 the code \"{0}\" is not sent: {1}")
    @CsvSource(
        "'', Please type in a code.",
        "K7M2QX9RT, A code has 10 letters and digits.",
        "K7M2QX9RTBB, A code has 10 letters and digits.",
        "K7M2QX9RT0, 'A code never has 0, 1, I or O in it: they are too easy to mix up.'",
        "K7M2-QX9RT, A code has 10 letters and digits.",
    )
    fun `FR-FRND-01 a code that is not one is not sent`(typed: String, words: String) = screensTest {
        val screen = open()

        screen.model.typeCode(typed)
        screen.model.sendCode().join()

        // No handler for the request: sending it would fail the test.
        assertEquals(words, wordsOf(screen.state.codeError))
        assertNull(screen.state.status)
        assertEquals(0, server.requests("POST", "/friends/requests").size)

        // Typing again clears the problem of the field.
        screen.model.typeCode(INVITE_CODE)
        assertNull(screen.state.codeError)
    }

    @ParameterizedTest(name = "FR-FRND-01 {0} {1} is said in the words of the app, and the code stays to be corrected")
    @CsvSource(
        "404, invite_not_found, Nobody you can ask has this code. Is it typed right? It may also have been replaced by a new one.",
        "409, own_invite, That is your own code.",
        "409, already_friends, You two are friends already.",
        "409, friend_limit_reached, 'You have 50 friends and open requests of your own. Remove one, or take a request back.'",
    )
    fun `FR-FRND-01 a refused code is said in the words of the app, and the code stays to be corrected`(status: Int, type: String, words: String) = screensTest {
        val screen = open()
        server.on("POST", "/friends/requests") { problem(status, type) }

        screen.model.typeCode(INVITE_CODE)
        screen.model.sendCode().join()

        assertEquals(words, wordsOf(screen.state.message))
        assertEquals(INVITE_CODE, screen.state.code)
        assertNull(screen.state.status)
    }

    @Test
    fun `FR-FRND-02 a friend is removed after a question`() = screensTest {
        val screen = open(Overview(friends = listOf(friend(BOB), friend(CAROL))))
        server.givenDone("/friends/remove")

        screen.model.askRemove(BOB.userId)
        val question = screen.state.question!!
        assertEquals(FriendsQuestion(
            FriendsQuestionKind.Remove,
            BOB.userId,
            text(StringKey.FriendsRemoveQuestion, "Bob"),
            text(StringKey.FriendsRemoveText, "Bob"),
            text(StringKey.FriendsRemoveKeep, "Bob"),
            text(StringKey.FriendsRemove),
        ), question)
        assertEquals("Remove Bob?", wordsOf(question.title))
        assertEquals(
            "You will not see each other any more. Running duels between you two end. Bob gets no message about it.",
            wordsOf(question.text),
        )
        assertEquals("Keep Bob", wordsOf(question.safe))
        screen.model.keep()
        assertEquals(0, server.requests("POST", "/friends/remove").size)
        assertEquals(2, screen.state.friends.size)

        screen.model.askRemove(BOB.userId)
        screen.model.confirm().join()

        assertEquals(listOf("Carol"), screen.state.friends.map { it.name })
        assertEquals(listOf(userReference(BOB)), server.bodies("/friends/remove"))
        assertEquals(text(StringKey.FriendsRemoved, "Bob"), screen.state.status)
    }

    @Test
    fun `FR-FRND-02 a friend is blocked after a question, and is listed as blocked`() = screensTest {
        val screen = open(Overview(friends = listOf(friend(BOB))))
        server.on("POST", "/friends/block") {
            screen.lists.overview = Overview()
            screen.lists.blocked = listOf(BlockData(BOB, "2026-12-02T12:00:00Z"))
            noContent()
        }

        screen.model.askBlock(BOB.userId)
        val question = screen.state.question!!
        assertEquals(FriendsQuestionKind.Block, question.kind)
        assertEquals("Block Bob?", wordsOf(question.title))
        assertEquals(
            "Bob cannot ask you to be friends again, also not with a new code of yours. Bob is not told.",
            wordsOf(question.text),
        )
        assertEquals("Do not block", wordsOf(question.safe))
        assertEquals("Block", wordsOf(question.act))
        screen.model.confirm().join()

        assertEquals(listOf("Bob"), screen.state.blocked.map { it.name })
        assertNull(screen.state.blocked.single().line)
        assertEquals(listOf(userReference(BOB)), server.bodies("/friends/block"))
        assertEquals(emptyList<FriendCard>(), screen.state.friends)
        assertEquals(text(StringKey.FriendsBlocked, "Bob"), screen.state.status)
    }

    @Test
    fun `FR-FRND-02 somebody who only asked can be blocked too`() = screensTest {
        val screen = open(Overview(incoming = listOf(RequestData(CAROL))))
        server.givenDone("/friends/block")

        screen.model.askBlock(CAROL.userId)
        assertEquals("Block Carol?", wordsOf(screen.state.question?.title))
        screen.model.confirm().join()

        assertEquals(listOf(userReference(CAROL)), server.bodies("/friends/block"))
        assertEquals(emptyList<PersonLine>(), screen.state.incoming)
    }

    @Test
    fun `FR-FRND-02 a block is lifted, which does not make the two friends again`() = screensTest {
        val screen = open(blocked = listOf(BlockData(BOB)))
        server.givenDone("/friends/unblock")
        assertEquals(
            "Lifting a block does not make you friends again: one of you has to ask.",
            wordsOf(text(StringKey.FriendsBlockedText)),
        )

        screen.model.unblock(BOB.userId).join()

        assertEquals(emptyList<PersonLine>(), screen.state.blocked)
        assertEquals(listOf(userReference(BOB)), server.bodies("/friends/unblock"))
        assertEquals(emptyList<FriendCard>(), screen.state.friends)
        assertEquals(text(StringKey.FriendsUnblocked, "Bob"), screen.state.status)
    }

    @Test
    fun `FR-FRND-02 a friend who is gone meanwhile says so and the list is loaded again`() = screensTest {
        val screen = open(Overview(friends = listOf(friend(BOB))))
        server.on("POST", "/friends/remove") { problem(404, "friend_not_found") }
        screen.lists.overview = Overview()

        screen.model.askRemove(BOB.userId)
        screen.model.confirm().join()

        assertEquals("Bob is not among your friends any more.", wordsOf(screen.state.message))
        assertEquals(emptyList<FriendCard>(), screen.state.friends)
    }

    @Test
    fun `the friends cannot be loaded - it says so and tries again when asked`() = screensTest {
        val app = signedIn()
        val lists = server.givenFriends(Overview(friends = listOf(friend(BOB))))
        lists.failing = true

        val model = friendsOf(app)

        assertEquals(text(StringKey.ProblemNoConnection), model.state.value.loadError)
        assertFalse(model.state.value.loaded)
        assertEquals(emptyList<FriendCard>(), model.state.value.friends)

        lists.failing = false
        model.retry().join()

        assertEquals(listOf("Bob"), model.state.value.friends.map { it.name })
        assertNull(model.state.value.loadError)
        assertTrue(model.state.value.loaded)
    }

    @Test
    fun `FR-FRND-01 the invite link asks its owner as soon as it is opened by somebody who is signed in`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }

        app.inviteLinkOpened(INVITE_URL)

        // The screen it ends on is the friends screen, which asks first (native: nothing goes out without a yes).
        assertEquals(Route.Friends, app.route.value)
        val model = friendsOf(app)
        assertInviteQuestion(model)
        assertEquals(0, server.requests("POST", "/friends/requests").size)

        model.confirm().join()

        assertNull(model.state.value.question)
        assertEquals("Your request to Erin is on its way. Erin has to accept it.", wordsOf(model.state.value.status))
        assertEquals(listOf(parse("""{"code":"K7M2QX9RTB"}""")), server.bodies("/friends/requests"))
        assertNull(app.heldInvite.value)
    }

    @Test
    fun `FR-FRND-01 the invite link of somebody who is signed out leads through the login and then asks`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()
        val me = member()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }

        app.inviteLinkOpened(INVITE_URL)

        assertEquals(Route.Login, app.route.value)
        assertEquals(text(StringKey.LoginInvite), app.loginNote.value)
        assertEquals(
            "Log in to answer the invitation. No account yet? Sign up first, then open the link again.",
            wordsOf(app.loginNote.value),
        )
        assertEquals(0, server.requests("POST", "/friends/requests").size)

        givenAnAccount(me)
        server.givenFriends()
        logIn(app, me)

        eventually { app.route.value == Route.Friends }
        assertNull(app.loginNote.value)
        val model = friendsOf(app)
        assertInviteQuestion(model)
        model.confirm().join()
        assertEquals("Your request to Erin is on its way. Erin has to accept it.", wordsOf(model.state.value.status))
        assertEquals(listOf(parse("""{"code":"K7M2QX9RTB"}""")), server.bodies("/friends/requests"))
    }

    @Test
    fun `FR-FRND-01 the invite is taken once - a friends screen opened again, and the back button, ask nobody again`() = screensTest {
        // Adapted: the web takes the code out of the address and the history; the app holds it in memory until the
        // friends screen takes it, once.
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }
        app.inviteLinkOpened(INVITE_URL)
        val first = friendsOf(app)
        first.confirm().join()
        assertEquals(text(StringKey.FriendsRequestSent, "Erin"), first.state.value.status)
        first.close()

        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)
        app.openMain(MainTab.Friends)
        val second = friendsOf(app)

        assertEquals(1, server.requests("POST", "/friends/requests").size)
        assertNull(second.state.value.status)
        assertNull(second.state.value.question)
        assertNull(app.heldInvite.value)
    }

    @Test
    fun `FR-FRND-01 an invite link without a usable code says so and sends nothing`() = screensTest {
        val app = signedIn()
        server.givenFriends()

        app.inviteLinkOpened("https://app.example.org/invite#not-a-code")

        assertEquals(Route.Friends, app.route.value)
        assertEquals(HeldInvite(null), app.heldInvite.value)
        val model = friendsOf(app)
        assertEquals(
            "This invite link is not complete. Ask for it again, or type the code in below.",
            wordsOf(model.state.value.message),
        )
        // A broken link asks nothing either.
        assertNull(model.state.value.question)
        // No handler for the request: sending it would fail the test.
        assertEquals(0, server.requests("POST", "/friends/requests").size)
    }

    @Test
    fun `FR-I18N-01 the friends screen in German`() = screensTest {
        val app = signedIn(member(locale = Language.De))
        server.givenFriends(Overview(friends = listOf(friend(BOB)), incoming = listOf(RequestData(CAROL))))

        val model = friendsOf(app)

        assertEquals(Language.De, app.language.value)
        assertEquals("Freunde", wordsOf(text(StringKey.FriendsTitle), "de"))
        assertEquals("Deine Freunde", wordsOf(text(StringKey.FriendsListTitle), "de"))
        val card = model.state.value.card("Bob")
        assertEquals("Level 4", wordsOf(card.level, "de"))
        assertEquals(text(StringKey.FriendsXp, Amount(1250)), card.xp)
        assertEquals("1.250 XP", wordsOf(card.xp, "de"))
        assertEquals("Check-in-Serie: 6 Tage", wordsOf(card.checkInStreak, "de"))
        assertEquals("Carol annehmen", wordsOf(text(StringKey.FriendsAcceptName, model.state.value.incoming.single().name), "de"))
        assertEquals("Hauptmenü", wordsOf(text(StringKey.NavLabel), "de"))
        assertEquals("Heute", wordsOf(text(MainTab.Today.words), "de"))
    }
}
