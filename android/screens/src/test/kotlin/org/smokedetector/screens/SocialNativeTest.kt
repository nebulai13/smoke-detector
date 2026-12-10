package org.smokedetector.screens

import kotlinx.coroutines.delay
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.BlockData
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.DuelData
import org.smokedetector.screens.testing.ERIN
import org.smokedetector.screens.testing.EntryData
import org.smokedetector.screens.testing.FriendData
import org.smokedetector.screens.testing.INVITE_CODE
import org.smokedetector.screens.testing.INVITE_URL
import org.smokedetector.screens.testing.KIM
import org.smokedetector.screens.testing.LeagueData
import org.smokedetector.screens.testing.Overview
import org.smokedetector.screens.testing.RequestData
import org.smokedetector.screens.testing.SideData
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.duelDetail
import org.smokedetector.screens.testing.duelId
import org.smokedetector.screens.testing.duelsOf
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenDone
import org.smokedetector.screens.testing.givenDuels
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.givenLeagues
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.leaguesOf
import org.smokedetector.screens.testing.leavesOf
import org.smokedetector.screens.testing.logIn
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.mentions
import org.smokedetector.screens.testing.newcomer
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.numbersIn
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.requestSent
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.running
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf

// Slice 3: tests only the app has (no web test is their source).
//
// Privacy (HLD §4.7 to §4.9): a model does not even HOLD what may not be shown of another user. Each state is walked by
// reflection (`leavesOf`) and its `toString()` is searched, for sentinels: values that occur nowhere else in the test
// (a time in 2031, a friend's rank 41, a percentage 83, …). Checked after the first load and after the changes that
// load again (accept, block, the days of a duel).
//
// The invite link (decided for the native apps, after the audit of the iOS port): a request from a link is sent only
// after the user's yes; a held invite belongs to whoever signs in next; a link that arrives while the friends screen is
// shown is answered then; a link delivered twice is one question and one request.

class SocialNativeTest {
    private val friendsTimes = listOf("2031", "2032", "2033", "2034")

    private fun assertNoTime(state: Any, moment: String) {
        val leaves = leavesOf(state)
        val times = leaves.filter { (path, value) ->
            (value is String && friendsTimes.any { value.contains(it) }) ||
                listOf("since", "requestedAt", "blockedAt", "createdAt", "expiresAt").any { path.endsWith(".$it") }
        }
        assertEquals(emptyList<Pair<String, Any?>>(), times, moment)
        assertFalse(friendsTimes.any { state.toString().contains(it) }, "$moment: $state")
    }

    @Test
    fun `FR-FRND-03 the friends screen holds no time of anything - not since, not when asked, not when blocked`() = screensTest {
        val app = signedIn()
        val lists = server.givenFriends(
            Overview(
                friends = listOf(FriendData(BOB, since = "2033-09-15T06:07:08Z")),
                incoming = listOf(RequestData(CAROL, "2031-07-13T04:05:06Z")),
                outgoing = listOf(RequestData(ERIN, "2031-07-13T04:05:07Z")),
            ),
            blocked = listOf(BlockData(org.smokedetector.screens.testing.DAVE, "2032-08-14T05:06:07Z")),
        )
        server.on("POST", "/friends/requests/accept") { json(FriendData(CAROL, since = "2034-10-16T07:08:09Z").json()) }
        server.on("POST", "/friends/block") {
            lists.overview = Overview(friends = listOf(FriendData(CAROL, since = "2034-10-16T07:08:09Z")), outgoing = listOf(RequestData(ERIN, "2031-07-13T04:05:07Z")))
            lists.blocked = listOf(BlockData(org.smokedetector.screens.testing.DAVE, "2032-08-14T05:06:07Z"), BlockData(BOB, "2032-08-14T05:06:08Z"))
            noContent()
        }
        val model = friendsOf(app)
        assertNoTime(model.state.value, "after the first load")

        model.accept(CAROL.userId).join()
        assertEquals(listOf("Bob", "Carol"), model.state.value.friends.map { it.name })
        assertNoTime(model.state.value, "after an accept")

        model.askBlock(BOB.userId)
        model.confirm().join()
        assertEquals(2, model.state.value.blocked.size)
        assertNoTime(model.state.value, "after a block and its reload")
    }

    @Test
    fun `FR-COMP-09 a running duel holds none of the friend's percentage, smoke-free days or check-ins, also when the server sends them`() = screensTest {
        // Sentinels: the friend's percentage 83 (the server must not send one while it runs), 47 smoke-free days,
        // 59 check-ins; the duel's times in 2035 and 2036.
        val duel = running(1).copy(
            theirs = SideData(83, 47, 59, 2),
            createdAt = "2035-01-02T03:04:05Z",
            expiresAt = "2036-02-03T04:05:06Z",
        )
        val app = signedIn()
        server.givenDuels(listOf(duel))
        server.on("POST", "/duels/show") { duelDetail(duel, Triple(1, "smoke_free", "under"), Triple(2, "under", "well_under")) }
        val model = duelsOf(app)

        fun check(moment: String) {
            val state = model.state.value
            for (number in listOf(83, 47, 59)) {
                assertEquals(emptyList<String>(), numbersIn(state, number), "$moment: $number")
                assertFalse(mentions(state.toString(), number), "$moment: $number in $state")
            }
            assertFalse(state.toString().contains("2035") || state.toString().contains("2036"), "$moment: $state")
        }

        assertEquals(text(StringKey.DuelsCountedOther, "Bob", 2), model.state.value.running.single().theirCounted)
        check("after the first load")

        model.toggleDays(duelId(1)).join()
        assertEquals(2, model.state.value.days[duelId(1)]?.rows?.size)
        check("with the days of the duel open")
    }

    @Test
    fun `FR-COMP-08 a running league holds no rank and no percentage of a friend, also when the server sends them`() = screensTest {
        // Sentinels: the friend's rank 41 and percentage 77, numbers that occur nowhere else.
        val app = signedIn()
        server.givenLeagues(mapOf("current" to LeagueData(entries = listOf(
            EntryData(KIM, you = true, rank = 2, reductionPercent = 50),
            EntryData(BOB, standing = "ahead", rank = 41, reductionPercent = 77),
        ))))
        val model = leaguesOf(app)

        val state = model.state.value
        assertEquals(2, state.rows.size)
        for (number in listOf(41, 77)) {
            assertEquals(emptyList<String>(), numbersIn(state, number), "$number")
            assertFalse(mentions(state.toString(), number), "$number in $state")
        }
        val bob = state.rows.single { it.name == "Bob" }
        assertNull(bob.rank)
        assertEquals(text(StringKey.LeaguesAhead), bob.result)
    }

    @Test
    fun `HLD 4-7 no id of a person or a duel is ever in a URL - they travel in the body`() = screensTest {
        val app = signedIn()
        server.givenFriends(Overview(friends = listOf(FriendData(BOB)), incoming = listOf(RequestData(CAROL))))
        server.givenDone("/friends/nudge")
        server.givenDone("/friends/requests/decline")
        val friends = friendsOf(app)
        friends.nudge(BOB.userId).join()
        friends.decline(CAROL.userId).join()
        server.givenDuels(listOf(DuelData(1), running(2)))
        server.givenDone("/duels/decline")
        server.on("POST", "/duels/show") { duelDetail(running(2)) }
        val duels = duelsOf(app)
        duels.decline(duelId(1)).join()
        duels.toggleDays(duelId(2)).join()

        // The start renews the session with a POST of its own: only the calls of the screens are counted.
        assertEquals(4, server.received.count { it.method == "POST" && !it.path.contains("/auth/") })
        for (request in server.received) {
            val url = request.path + "?" + (request.query ?: "")
            assertFalse(url.contains("0193"), url)
        }
    }

    // --- the invite link ---

    @Test
    fun `FR-FRND-01 a friend request from an invite link is sent only after the user says yes, and keep drops it`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        app.inviteLinkOpened(INVITE_URL)

        val model = friendsOf(app)

        assertEquals(FriendsQuestionKind.Invite, model.state.value.question?.kind)
        assertEquals(INVITE_CODE, model.state.value.question?.code)
        assertEquals("Do not send", wordsOf(model.state.value.question?.safe))
        assertEquals(0, server.requests("POST", "/friends/requests").size)

        model.keep()

        assertNull(model.state.value.question)
        assertNull(app.heldInvite.value)
        assertEquals("", model.state.value.code)
        // No handler for the request: sending it would fail the test.
        assertEquals(0, server.requests("POST", "/friends/requests").size)
    }

    @Test
    fun `FR-FRND-01 a code typed or pasted by the user needs no question, and a whole pasted link counts as its code`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }
        val model = friendsOf(app)

        model.typeCode(" https://app.example.org/invite#k7m2qx9rtb ")
        model.sendCode().join()

        assertNull(model.state.value.question)
        assertEquals(listOf(parse("""{"code":"K7M2QX9RTB"}""")), server.bodies("/friends/requests"))
        assertEquals(text(StringKey.FriendsRequestSent, "Erin"), model.state.value.status)
    }

    @Test
    fun `FR-FRND-01 an invite link that arrives while the friends screen is shown is answered then`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }
        app.openMain(MainTab.Friends)
        val model = friendsOf(app)
        assertNull(model.state.value.question)

        app.inviteLinkOpened(INVITE_URL)

        eventually { model.state.value.question?.kind == FriendsQuestionKind.Invite }
        assertEquals(Route.Friends, app.route.value)
        model.confirm().join()
        assertEquals(listOf(parse("""{"code":"K7M2QX9RTB"}""")), server.bodies("/friends/requests"))
        assertNull(app.heldInvite.value)
    }

    @Test
    fun `FR-FRND-01 a link delivered twice leads to one question and one request`() = screensTest {
        val app = signedIn()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }
        app.inviteLinkOpened(INVITE_URL)
        app.inviteLinkOpened(INVITE_URL)
        val model = friendsOf(app)
        assertEquals(FriendsQuestionKind.Invite, model.state.value.question?.kind)

        // Delivered once more while its question is open.
        app.inviteLinkOpened(INVITE_URL)
        delay(100)
        model.confirm().join()
        delay(100)

        assertNull(model.state.value.question)
        assertEquals(1, server.requests("POST", "/friends/requests").size)
        assertNull(app.heldInvite.value)
        // A second friends screen finds nothing either.
        assertNull(friendsOf(app).state.value.question)
        assertEquals(1, server.requests("POST", "/friends/requests").size)
    }

    @Test
    fun `FR-FRND-01 a held invite is dropped when the session ends - an account in the onboarding logs out and another logs in`() = screensTest {
        // A has no plan yet (the onboarding): the invite waits for the plan.
        val anna = newcomer(displayName = "Anna")
        givenSomebodyIsSignedIn(anna)
        server.on("POST", "/auth/logout") { noContent() }
        val app = app()
        app.start().join()
        assertEquals(Route.Onboarding, app.route.value)
        app.inviteLinkOpened(INVITE_URL)
        assertEquals(HeldInvite(INVITE_CODE), app.heldInvite.value)

        app.logOut().join()

        assertEquals(Route.Login, app.route.value)
        assertNull(app.heldInvite.value)
        assertNull(app.loginNote.value)

        val bea = member(displayName = "Bea")
        givenAnAccount(bea)
        server.givenFriends()
        logIn(app, bea)

        eventually { app.route.value == Route.Home }
        assertNull(app.heldInvite.value)
        assertNull(friendsOf(app).state.value.question)
        // No handler for the request: one going out as Bea would fail the test.
        assertEquals(0, server.requests("POST", "/friends/requests").size)
    }

    @Test
    fun `FR-FRND-01 a held invite is dropped when its account logs out before the friends screen took it`() = screensTest {
        val app = signedIn(member(displayName = "Anna"))
        server.on("POST", "/auth/logout") { noContent() }
        app.inviteLinkOpened(INVITE_URL)
        assertEquals(Route.Friends, app.route.value)

        app.logOut().join()
        assertNull(app.heldInvite.value)

        val bea = member(displayName = "Bea")
        givenAnAccount(bea)
        server.givenFriends()
        logIn(app, bea)

        eventually { app.route.value == Route.Home }
        assertNull(friendsOf(app).state.value.question)
        assertEquals(0, server.requests("POST", "/friends/requests").size)
    }

    @Test
    fun `FR-FRND-01 an account without a plan does the onboarding first, and the invite waits for the friends screen`() = screensTest {
        val kim = newcomer()
        givenSomebodyIsSignedIn(kim)
        val app = app()
        app.start().join()
        server.givenFriends()
        server.on("POST", "/friends/requests") { requestSent("pending", ERIN) }

        app.inviteLinkOpened(INVITE_URL)
        assertEquals(Route.Onboarding, app.route.value)
        app.planSaved(member(id = kim.id))

        assertEquals(Route.Friends, app.route.value)
        val model = friendsOf(app)
        assertEquals(FriendsQuestionKind.Invite, model.state.value.question?.kind)
        model.confirm().join()
        assertEquals(1, server.requests("POST", "/friends/requests").size)
    }

    // --- the main menu ---

    @Test
    fun `the main menu - each entry stands right above Today, the back button leads there and from there out of the app`() = screensTest {
        val app = signedIn()

        app.openMain(MainTab.Friends)
        app.openMain(MainTab.Duels)
        app.openMain(MainTab.Leagues)
        assertEquals(Route.Leagues, app.route.value)

        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)
        assertEquals(MainTab.Today, app.mainTab.value)
        assertFalse(app.back())

        app.openMain(MainTab.More)
        assertEquals(Route.More, app.route.value)
        assertEquals(MainTab.More, app.mainTab.value)
        app.openMain(MainTab.More)
        assertTrue(app.back())
        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `the main menu - an account without a plan is led to the onboarding`() = screensTest {
        givenSomebodyIsSignedIn(newcomer())
        val app = app()
        app.start().join()

        app.openMain(MainTab.Leagues)

        assertEquals(Route.Onboarding, app.route.value)
        assertNull(app.mainTab.value)
    }

    // --- dates ---

    @Test
    fun `FR-COMP-01 the day until which a challenge can be answered is the account's, not the device's`() = screensTest {
        // 23:30 UTC on 4 December is already 5 December in Vienna (the account's zone), whatever zone the device has.
        val app = signedIn(member().copy(timeZone = "Europe/Vienna"))
        server.givenDuels(listOf(DuelData(1, expiresAt = "2026-12-04T23:30:00Z")))

        val model = duelsOf(app)

        assertEquals(text(StringKey.DuelsAnswerUntil, DayAndMonth("2026-12-05")), model.state.value.incoming.single().answerUntil)
        assertEquals("You can answer until 5 December.", wordsOf(model.state.value.incoming.single().answerUntil))
    }
}
