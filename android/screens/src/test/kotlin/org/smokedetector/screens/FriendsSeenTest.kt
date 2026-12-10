package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.FriendData
import org.smokedetector.screens.testing.Overview
import org.smokedetector.screens.testing.friendsOf
import org.smokedetector.screens.testing.givenFriends
import org.smokedetector.screens.testing.leavesOf
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.person
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.wordsOf

// What friends see of each other (SRS FR-FRND-03, FR-GAME-09; HLD §6.2 "What a card shows of a friend"), ported from
// web/src/app/friends.seen.test.tsx, one test for each test there, in the same order. The names of the two small lists
// ("Bob's badges", "Health milestones Bob reached") are the UI's, from the name (FriendsBadgesOf, FriendsMilestonesOf).

class FriendsSeenTest {
    private fun friend(number: Int, name: String, badges: List<String> = emptyList(), milestones: List<String> = emptyList()) =
        FriendData(person(number, name), badges = badges, healthMilestones = milestones)

    private suspend fun Device.cards(friends: List<FriendData>, language: Language = Language.En): List<FriendCard> {
        val app = signedIn(member(locale = language))
        server.givenFriends(Overview(friends = friends))

        return friendsOf(app).state.value.friends
    }

    private fun List<FriendCard>.of(name: String): FriendCard = single { it.name == name }

    private fun List<Text>.words(language: String = "en"): List<String?> = map { wordsOf(it, language) }

    @Test
    fun `FR-FRND-03 the badges a friend holds are named`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in", "check_in_streak_7", "first_duel_won")))).of("Bob")

        assertEquals(listOf("First check-in", "7-day check-in streak", "First duel won"), bob.badges.words())
        assertEquals("3 badges", wordsOf(bob.badgeCount))
        assertEquals("Bob’s badges", wordsOf(Text.Str(StringKey.FriendsBadgesOf, listOf("Bob"))))
    }

    @Test
    fun `FR-FRND-03 the badges stand in the app's own order whatever order they arrive in, so that the order can never say which came first`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_duel_won", "check_in_streak_7", "first_check_in")))).of("Bob")

        assertEquals(listOf("First check-in", "7-day check-in streak", "First duel won"), bob.badges.words())
    }

    @Test
    fun `FR-FRND-03 a badge or a milestone sent twice is shown and counted once`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in", "first_check_in"), milestones = listOf("breathing", "circulation", "breathing")))).of("Bob")

        assertEquals(1, bob.badges.size)
        assertEquals("1 badge", wordsOf(bob.badgeCount))
        assertEquals(listOf("2 weeks", "30 days"), bob.milestones.words())
    }

    @Test
    fun `FR-FRND-03 never when a badge was earned`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in")).copy(since = "2026-11-20T10:00:00Z"))).of("Bob")

        // No time of anything is in the card: not "since", not when a badge was earned.
        assertFalse(bob.toString().contains("2026"), bob.toString())
        assertEquals(emptyList<Pair<String, Any?>>(), leavesOf(bob).filter { (_, value) -> value is String && value.contains("2026") })
    }

    @Test
    fun `FR-FRND-03 a friend without a badge has no list of badges`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob"))).of("Bob")

        assertEquals(emptyList<Text>(), bob.badges)
        assertEquals("0 badges", wordsOf(bob.badgeCount))
    }

    @Test
    fun `FR-FRND-03 a badge this version does not know is left out of the names, and the number counts what is named`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in", "moon_landing")))).of("Bob")

        assertEquals(listOf("First check-in"), bob.badges.words())
        assertEquals("1 badge", wordsOf(bob.badgeCount))
    }

    @Test
    fun `FR-GAME-09 the health milestones a friend lets friends see are named by their time`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", milestones = listOf("circulation", "breathing")))).of("Bob")

        assertEquals(listOf("2 weeks", "30 days"), bob.milestones.words())
        assertEquals("Health milestones Bob reached", wordsOf(Text.Str(StringKey.FriendsMilestonesOf, listOf("Bob"))))
    }

    @Test
    fun `FR-GAME-09 without one there is nothing about health milestones - the screen cannot tell none reached from kept private, and says neither`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob"))).of("Bob")

        assertEquals(emptyList<Text>(), bob.milestones)
        // No text of the card is about milestones or privacy.
        val words = listOf(bob.level, bob.xp, bob.checkInStreak, bob.underLimitStreak, bob.badgeCount).words() + listOf(wordsOf(bob.nudged))
        assertFalse(words.any { it != null && (it.contains("milestone", ignoreCase = true) || it.contains("private", ignoreCase = true)) }, words.toString())
    }

    @Test
    fun `FR-GAME-09 a milestone this version does not know is left out`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", milestones = listOf("circulation", "new_lungs")))).of("Bob")

        assertEquals(listOf("2 weeks"), bob.milestones.words())
    }

    @Test
    fun `FR-GAME-09 nothing medical is said about a friend - only the time, no effect and no date`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", milestones = listOf("heart_rate", "carbon_monoxide", "heart_disease_halved")))).of("Bob")

        assertEquals(listOf("20 minutes", "12 hours", "1 year"), bob.milestones.words())
        val all = (bob.milestones + bob.badges + listOf(bob.level, bob.xp, bob.checkInStreak, bob.underLimitStreak, bob.badgeCount)).words()
        assertFalse(all.any { it != null && Regex("heart|blood|risk|lung|carbon", RegexOption.IGNORE_CASE).containsMatchIn(it) }, all.toString())
    }

    @Test
    fun `each friend has their own lists`() = screensTest {
        val cards = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in")), friend(3, "Carol", badges = listOf("cheerleader"), milestones = listOf("circulation"))))

        assertEquals(listOf("First check-in"), cards.of("Bob").badges.words())
        assertEquals(listOf("Cheerleader"), cards.of("Carol").badges.words())
        assertEquals(emptyList<Text>(), cards.of("Bob").milestones)
        assertEquals(listOf("2 weeks"), cards.of("Carol").milestones.words())
    }

    @Test
    fun `FR-I18N-01 in German`() = screensTest {
        val bob = cards(listOf(friend(2, "Bob", badges = listOf("first_check_in"), milestones = listOf("circulation"))), Language.De).of("Bob")

        assertEquals(listOf("Erster Check-in"), bob.badges.words("de"))
        assertEquals(listOf("2 Wochen"), bob.milestones.words("de"))
        assertEquals("Abzeichen von Bob", wordsOf(Text.Str(StringKey.FriendsBadgesOf, listOf("Bob")), "de"))
        assertEquals("Gesundheits-Meilensteine, die Bob erreicht hat", wordsOf(Text.Str(StringKey.FriendsMilestonesOf, listOf("Bob")), "de"))
    }
}
