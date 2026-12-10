package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.FriendData
import org.smokedetector.screens.testing.FriendsServer
import org.smokedetector.screens.testing.Overview
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenDone
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.userReference
import org.smokedetector.screens.testing.wordsOf

// Nudging a friend (SRS FR-SOC-03, FR-SOC-04; HLD §6.2 "The friends screen", "Nudging"), ported from the first part of
// web/src/app/nudges.test.tsx ("nudging a friend"), one test for each test there, in the same order. The second part
// ("who nudged the user") is the dashboard's, in DashboardNudgesTest (slice 2). "The button is gone" is
// `FriendCard.nudged` set: the UI shows the sentence in its place (and gives it the focus).

class FriendsNudgesTest {
    private class Screen(val model: FriendsModel, val lists: FriendsServer) {
        fun card(name: String): FriendCard = model.state.value.friends.single { it.name == name }
    }

    private fun friendOf(user: PublicUser) = FriendData(user, level = 1, xp = 100, checkInStreak = 1 to 1, underLimitStreak = 1 to 1, badges = emptyList())

    private suspend fun Device.openFriends(language: Language = Language.En): Screen {
        val app = signedIn(member(locale = language))
        val lists = server.givenFriends(Overview(friends = listOf(friendOf(BOB), friendOf(CAROL))))

        return Screen(friendsOf(app), lists)
    }

    @Test
    fun `FR-SOC-03 every friend can be nudged`() = screensTest {
        val screen = openFriends()

        assertNull(screen.card("Bob").nudged)
        assertNull(screen.card("Carol").nudged)
        assertFalse(screen.model.state.value.locked)
        assertEquals("Nudge Bob", wordsOf(text(StringKey.FriendsNudgeName, "Bob")))
    }

    @Test
    fun `FR-SOC-03 a nudge is sent with the id of the friend, and the app says it was sent, not that it arrived`() = screensTest {
        val screen = openFriends()
        server.givenDone("/friends/nudge")

        screen.model.nudge(BOB.userId).join()

        assertEquals("Nudge sent to Bob. Bob sees it only on a day without a check-in.", wordsOf(screen.card("Bob").nudged))
        assertEquals(listOf(userReference(BOB)), server.bodies("/friends/nudge"))
        assertNull(screen.card("Carol").nudged)
        assertNull(screen.model.state.value.message)
    }

    @Test
    fun `FR-SOC-03 a friend who was nudged today already - the app says so, and offers no second nudge`() = screensTest {
        val screen = openFriends()
        server.on("POST", "/friends/nudge") { problem(409, "already_nudged") }

        screen.model.nudge(BOB.userId).join()

        assertEquals("You nudged Bob today already.", wordsOf(screen.card("Bob").nudged))
        assertNull(screen.card("Carol").nudged)
        assertNull(screen.model.state.value.message)
    }

    @Test
    fun `FR-SOC-04 at the daily limit it says so, and the nudge can be tried another day`() = screensTest {
        val screen = openFriends()
        server.on("POST", "/friends/nudge") { problemRetryAfter(429, "rate_limited", "3600") }

        screen.model.nudge(BOB.userId).join()

        assertEquals("That was the last reaction or nudge for today. Tomorrow there are new ones.", wordsOf(screen.model.state.value.message))
        assertNull(screen.card("Bob").nudged)
        assertFalse(screen.model.state.value.locked)
    }

    @Test
    fun `FR-SOC-03 somebody who is no friend any more - the app says so and loads the friends again`() = screensTest {
        val screen = openFriends()
        server.on("POST", "/friends/nudge") {
            screen.lists.overview = Overview(friends = listOf(friendOf(CAROL)))
            problem(404, "friend_not_found")
        }

        screen.model.nudge(BOB.userId).join()

        assertEquals(text(StringKey.FriendsProblemFriendGone, "Bob"), screen.model.state.value.message)
        assertEquals(listOf("Carol"), screen.model.state.value.friends.map { it.name })
    }

    @Test
    fun `FR-SOC-03 a nudge that cannot be sent says so and can be tried again`() = screensTest {
        val screen = openFriends()
        server.on("POST", "/friends/nudge") { networkError() }

        screen.model.nudge(BOB.userId).join()

        assertNotNull(screen.model.state.value.message)
        assertEquals(text(StringKey.ProblemNoConnection), screen.model.state.value.message)
        assertNull(screen.card("Bob").nudged)
        assertFalse(screen.model.state.value.locked)
    }

    @Test
    fun `FR-SOC-03 in German`() = screensTest {
        val screen = openFriends(Language.De)
        server.givenDone("/friends/nudge")

        screen.model.nudge(BOB.userId).join()

        assertEquals("Bob anstupsen", wordsOf(text(StringKey.FriendsNudgeName, "Bob"), "de"))
        assertEquals("Bob wurde angestupst. Bob sieht das nur an einem Tag ohne Check-in.", wordsOf(screen.card("Bob").nudged, "de"))
    }
}
