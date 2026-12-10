package org.smokedetector.screens

import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.BOB
import org.smokedetector.screens.testing.CAROL
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.FeedEntryData
import org.smokedetector.screens.testing.FeedServer
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.bodies
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.failure
import org.smokedetector.screens.testing.feedEntry
import org.smokedetector.screens.testing.feedEntryId
import org.smokedetector.screens.testing.feedOf
import org.smokedetector.screens.testing.givenFeed
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.ownEntry
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.problemRetryAfter
import org.smokedetector.screens.testing.reactionAnswer
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sentences
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.whereHeld

// The feed (SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03; HLD §4.12, §4.13, §6.2 "The feed screen"), ported from
// web/src/app/feed.test.tsx: one test for each test there, in the same order, on the screen model with the fake server.
//
// Adapted (the model's part of the same meaning; the rest is in the hand checks of android/README.md):
// - What the web reads on the page is read in the state: each entry's sentence as a key with its arguments, and as the
//   words of strings.xml (`say`). The title, the list's name and the buttons' labels are the UI's static words.
// - The main menu is `AppModel.openMain` and `MoreModel.open`; `aria-current` is `AppModel.mainTab`.
// - `aria-pressed` is `FeedEntryView.chosen`; a disabled button is `FeedState.locked`. "The focus goes back to the
//   clicked button" is the UI's (dropped from the reaction test, in the hand checks).
// - "No entry has a time, and the page has no <time>": the state holds no time, also when a later server sends one.

class FeedTest {
    private class Screen(val app: AppModel, val model: FeedModel, val feed: FeedServer) {
        val state: FeedState get() = model.state.value

        fun entry(number: Int): FeedEntryView = state.entries.single { it.id == feedEntryId(number) }
    }

    private suspend fun Device.open(entries: List<FeedEntryData> = emptyList(), language: Language = Language.En): Screen {
        val app = signedIn(member(locale = language))
        val feed = server.givenFeed(entries)

        return Screen(app, feedOf(app), feed)
    }

    @Test
    fun `the main menu leads to the feed`() = screensTest {
        val app = signedIn()
        server.givenFeed()

        app.openMain(MainTab.More)
        app.more().open(Route.Feed)

        assertEquals(Route.Feed, app.route.value)
        assertEquals("Feed", say(text(StringKey.FeedTitle)))
        assertEquals(MainTab.More, app.mainTab.value)
    }

    @Test
    fun `FR-SOC-01 nobody who is signed out sees the feed`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.Feed)

        assertEquals(Route.Login, app.route.value)
        failure<IllegalStateException> { app.feed(scope) }
    }

    @Test
    fun `FR-SOC-01 an empty feed says so`() = screensTest {
        val screen = open()

        assertTrue(screen.state.loaded)
        assertEquals(text(StringKey.FeedEmpty), screen.state.empty)
        assertEquals("Nothing here yet. What you and your friends reach shows up here.", say(screen.state.empty))
        assertEquals(emptyList<FeedEntryView>(), screen.state.entries)
    }

    @Test
    fun `FR-SOC-01 every kind of entry is told in words, in the order of the server`() = screensTest {
        val screen = open(
            listOf(
                FeedEntryData(1, type = "level_up", level = 5),
                FeedEntryData(2, type = "badge_earned", level = null, badge = "check_in_streak_7"),
                FeedEntryData(3, type = "duel_won", level = null, opponent = CAROL),
                FeedEntryData(4, type = "duel_won", level = null, opponent = null),
                FeedEntryData(5, type = "duel_draw", level = null, opponent = CAROL),
                FeedEntryData(6, type = "duel_draw", level = null, opponent = null),
                FeedEntryData(7, type = "health_milestone", level = null, milestone = "carbon_monoxide"),
            ),
        )

        assertEquals(
            listOf(
                "Bob reached level 5.",
                "Bob earned the badge “7-day check-in streak”.",
                "Bob won a duel against Carol.",
                "Bob won a duel.",
                "Bob and Carol drew a duel.",
                "Bob drew a duel.",
                "Bob reached a health milestone: 12 hours since the last session.",
            ),
            screen.state.sentences(),
        )
        assertEquals(text(StringKey.FeedLevelUp, "Bob", 5), screen.entry(1).sentence)
        assertEquals(text(StringKey.FeedBadge, "Bob", text(StringKey.BadgeCheckInStreak7)), screen.entry(2).sentence)
        assertNull(screen.state.empty)
    }

    @Test
    fun `FR-SOC-01 the user's own entries speak to the user`() = screensTest {
        val screen = open(
            listOf(
                ownEntry(1).copy(type = "level_up", level = 3),
                ownEntry(2).copy(type = "badge_earned", level = null, badge = "first_duel_won"),
                ownEntry(3).copy(type = "duel_won", level = null, opponent = BOB),
                ownEntry(4).copy(type = "duel_draw", level = null, opponent = BOB),
                ownEntry(5).copy(type = "health_milestone", level = null, milestone = "heart_rate"),
            ),
        )

        assertEquals(
            listOf(
                "You reached level 3.",
                "You earned the badge “First duel won”.",
                "You won a duel against Bob.",
                "You and Bob drew a duel.",
                "You reached a health milestone: 20 minutes since the last session.",
            ),
            screen.state.sentences(),
        )
        assertTrue(screen.state.entries.all { it.mine })
    }

    @Test
    fun `FR-SOC-01 an entry of a kind this version does not know is left out, and so is one whose badge it does not know`() = screensTest {
        val screen = open(
            listOf(
                FeedEntryData(1, type = "league_won", level = null),
                FeedEntryData(2, type = "badge_earned", level = null, badge = "moon_landing"),
                FeedEntryData(3, type = "health_milestone", level = null, milestone = "new_lungs"),
                FeedEntryData(4, type = "level_up", level = null),
                feedEntry(5),
            ),
        )

        assertEquals(listOf("Bob reached level 5."), screen.state.sentences())
        assertEquals(feedEntryId(5), screen.state.entries.single().id)
    }

    @Test
    fun `FR-SOC-01 a feed with nothing this version can tell is an empty feed`() = screensTest {
        val screen = open(listOf(FeedEntryData(1, type = "league_won", level = null)))

        assertEquals(text(StringKey.FeedEmpty), screen.state.empty)
        assertEquals(emptyList<FeedEntryView>(), screen.state.entries)
    }

    @Test
    fun `FR-FRND-03 no entry has a time`() = screensTest {
        // Adapted: the state holds no time, also not one a later version of the server might add to an entry or a
        // reaction (members the contract does not have are not kept).
        val time = "2031-03-04T05:06:07Z"
        val screen = open(
            listOf(
                feedEntry(1).copy(extra = mapOf("createdAt" to JsonPrimitive(time))),
                ownEntry(2).copy(reactions = listOf(BOB to "cheer"), extra = mapOf("reachedAt" to JsonPrimitive(time))),
            ),
        )

        assertEquals(2, screen.state.entries.size)
        assertEquals(emptyList<String>(), whereHeld(screen.state, "2031"))
        assertFalse(Regex("\\d{4}-\\d{2}-\\d{2}T").containsMatchIn(screen.state.toString()), screen.state.toString())
    }

    @Test
    fun `FR-SOC-01 in German`() = screensTest {
        val screen = open(
            listOf(
                feedEntry(1),
                FeedEntryData(2, type = "badge_earned", level = null, badge = "check_in_streak_7"),
                FeedEntryData(3, type = "duel_won", level = null, opponent = CAROL),
                ownEntry(4).copy(type = "duel_draw", level = null, opponent = BOB),
            ),
            Language.De,
        )

        assertEquals("Was du und deine Freunde erreicht habt", say(text(StringKey.FeedList), "de"))
        assertEquals(
            listOf(
                "Bob hat Level 5 erreicht.",
                "Bob hat das Abzeichen „7 Tage Check-in in Folge“ bekommen.",
                "Bob hat ein Duell gegen Carol gewonnen.",
                "Du und Bob habt ein Duell unentschieden beendet.",
            ),
            screen.state.sentences("de"),
        )
        assertEquals("Applaus", say(text(ReactionKey.Cheer.words), "de"))
    }

    @Test
    fun `FR-SOC-01 a feed that does not load says so and can be asked for again`() = screensTest {
        val app = signedIn()
        val feed = server.givenFeed(listOf(feedEntry(1)))
        feed.failing = problem(503, "service_unavailable")
        val model = feedOf(app)

        assertEquals(text(StringKey.ProblemServer), model.state.value.loadError)
        assertEquals("The feed could not be loaded.", say(text(StringKey.FeedLoadFailed)))
        assertNull(model.state.value.empty)

        feed.failing = null
        model.retry().join()

        assertEquals(listOf("Bob reached level 5."), model.state.value.sentences())
        assertNull(model.state.value.loadError)
    }

    // --- reactions ---

    @Test
    fun `FR-SOC-02 an entry of a friend offers the three reactions, none chosen`() = screensTest {
        val screen = open(listOf(feedEntry(1)))

        assertEquals(listOf("Cheer", "Strong", "Keep going"), ReactionKey.entries.map { say(text(it.words)) })
        assertNull(screen.entry(1).chosen)
        assertFalse(screen.entry(1).mine)
        // No free text: an entry offers the three reactions and nothing else (a group named after the entry).
        assertEquals(text(StringKey.FeedYourReaction, screen.entry(1).sentence), screen.entry(1).reactionLabel)
    }

    @Test
    fun `FR-SOC-02 the reaction the user gave earlier is marked`() = screensTest {
        val screen = open(listOf(feedEntry(1).copy(myReaction = "strong")))

        assertEquals(ReactionKey.Strong, screen.entry(1).chosen)
    }

    @Test
    fun `FR-SOC-02 a reaction is sent with the id of the entry, marked, and what it earned is said`() = screensTest {
        val screen = open(listOf(feedEntry(1), feedEntry(2).copy(level = 6)))
        server.on("POST", "/feed/reactions") { reactionAnswer("cheer", 2) }

        screen.model.react(feedEntryId(2), ReactionKey.Cheer).join()

        assertEquals(ReactionKey.Cheer, screen.entry(2).chosen)
        assertEquals(listOf(parse("""{"entryId":"${feedEntryId(2)}","reaction":"cheer"}""")), server.bodies("/feed/reactions"))
        assertEquals(text(StringKey.FeedEarned, 2), screen.entry(2).earned)
        assertEquals("+2 XP for your reaction.", say(screen.entry(2).earned))
        assertNull(screen.entry(1).chosen)
        assertNull(screen.entry(1).earned)
        // No id in the URL: the id travels in the body only.
        assertEquals(1, server.requests("POST", "/feed/reactions").size)
        assertFalse(screen.state.locked)
    }

    @Test
    fun `FR-SOC-02 a changed reaction is marked as the server stored it, and earns nothing to tell`() = screensTest {
        val screen = open(listOf(feedEntry(1).copy(myReaction = "cheer")))
        server.on("POST", "/feed/reactions") { reactionAnswer("keep_going", 0) }

        screen.model.react(feedEntryId(1), ReactionKey.KeepGoing).join()

        assertEquals(ReactionKey.KeepGoing, screen.entry(1).chosen)
        assertEquals(listOf(parse("""{"entryId":"${feedEntryId(1)}","reaction":"keep_going"}""")), server.bodies("/feed/reactions"))
        assertNull(screen.entry(1).earned)
    }

    @Test
    fun `FR-SOC-02 the reaction that is chosen already is not sent again`() = screensTest {
        val screen = open(listOf(feedEntry(1).copy(myReaction = "cheer")))
        // No handler for the reaction: asking for it would fail the test.

        screen.model.react(feedEntryId(1), ReactionKey.Cheer).join()

        assertEquals(ReactionKey.Cheer, screen.entry(1).chosen)
        assertNull(screen.state.message)
    }

    @Test
    fun `FR-SOC-02 an own entry offers no reaction, and says who reacted`() = screensTest {
        val screen = open(listOf(ownEntry(1).copy(reactions = listOf(BOB to "cheer", CAROL to "keep_going"))))

        val own = screen.entry(1)
        assertNull(own.reactionLabel)
        assertNull(own.chosen)
        assertEquals(
            listOf(ReactedBy(ReactionKey.Cheer, text(StringKey.FeedReactedCheer, "Bob")), ReactedBy(ReactionKey.KeepGoing, text(StringKey.FeedReactedKeepGoing, "Carol"))),
            own.reactedBy,
        )
        assertEquals(listOf("👏 Bob cheers", "🔥 Carol says keep going"), own.reactedBy.map { "${it.reaction.emoji} ${say(it.words)}" })
    }

    @Test
    fun `FR-SOC-02 an own entry nobody reacted to has no list of reactions`() = screensTest {
        val screen = open(listOf(ownEntry(1)))

        assertEquals(emptyList<ReactedBy>(), screen.entry(1).reactedBy)
    }

    @Test
    fun `FR-SOC-02 an entry that is gone is said to be gone, and the feed is loaded again`() = screensTest {
        val screen = open(listOf(feedEntry(1), feedEntry(2).copy(level = 6)))
        server.on("POST", "/feed/reactions") {
            screen.feed.entries = listOf(feedEntry(2).copy(level = 6))
            problem(404, "feed_entry_not_found")
        }

        screen.model.react(feedEntryId(1), ReactionKey.Strong).join()

        assertEquals(text(StringKey.FeedProblemEntryGone), screen.state.message)
        assertEquals("This entry is not in your feed any more.", say(screen.state.message))
        eventually { screen.state.entries.size == 1 }
        assertEquals(listOf("Bob reached level 6."), screen.state.sentences())
    }

    @Test
    fun `FR-SOC-04 at the daily limit it says so, and nothing is marked`() = screensTest {
        val screen = open(listOf(feedEntry(1)))
        server.on("POST", "/feed/reactions") { problemRetryAfter(429, "rate_limited", "3600") }

        screen.model.react(feedEntryId(1), ReactionKey.Cheer).join()

        assertEquals(text(StringKey.SocialLimit), screen.state.message)
        assertEquals("That was the last reaction or nudge for today. Tomorrow there are new ones.", say(screen.state.message))
        assertNull(screen.entry(1).chosen)
    }

    @Test
    fun `FR-SOC-02 a reaction that cannot be sent says so, nothing is marked, and it can be tried again`() = screensTest {
        val screen = open(listOf(feedEntry(1)))
        var fail = true
        server.on("POST", "/feed/reactions") { if (fail) networkError() else reactionAnswer("cheer", 0) }

        screen.model.react(feedEntryId(1), ReactionKey.Cheer).join()

        assertEquals(text(StringKey.ProblemNoConnection), screen.state.message)
        assertNull(screen.entry(1).chosen)

        fail = false
        screen.model.react(feedEntryId(1), ReactionKey.Cheer).join()

        assertEquals(ReactionKey.Cheer, screen.entry(1).chosen)
        assertNull(screen.state.message)
    }

    @Test
    fun `FR-SOC-02 while a reaction is on its way no other one starts`() = screensTest {
        val screen = open(listOf(feedEntry(1), feedEntry(2).copy(level = 6)))
        val gate = Gate()
        server.on("POST", "/feed/reactions") {
            gate.await()
            reactionAnswer("cheer", 0)
        }

        val first = screen.model.react(feedEntryId(1), ReactionKey.Cheer)
        eventually { server.requests("POST", "/feed/reactions").size == 1 }
        // Every reaction of the screen waits.
        assertTrue(screen.state.locked)
        assertEquals(FeedAction.React(feedEntryId(1), ReactionKey.Cheer), screen.state.working)
        screen.model.react(feedEntryId(2), ReactionKey.Strong).join()
        gate.open()
        first.join()

        assertEquals(ReactionKey.Cheer, screen.entry(1).chosen)
        assertEquals(1, server.requests("POST", "/feed/reactions").size)
        assertNull(screen.entry(2).chosen)
        assertFalse(screen.state.locked)
    }
}
