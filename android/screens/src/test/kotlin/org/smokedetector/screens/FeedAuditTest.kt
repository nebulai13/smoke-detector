package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.smokedetector.screens.testing.FeedEntryData
import org.smokedetector.screens.testing.feedEntry
import org.smokedetector.screens.testing.feedEntryId
import org.smokedetector.screens.testing.feedOf
import org.smokedetector.screens.testing.givenFeed
import org.smokedetector.screens.testing.reactionAnswer
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sentences
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.text

// What the audit of the feed found (3 December 2026), ported from the feed part of web/src/app/social.audit.test.tsx:
// one test for each, in the same order. The nudges part of that file is the dashboard's (slice 2,
// DashboardNudgesTest).
//
// Adapted: "the reactions of an entry say which entry they are for" is the name the model gives the group of buttons
// (`FeedEntryView.reactionLabel`); the UI gives it to TalkBack (a hand check). "aria-pressed" is `chosen`, an enabled
// button is a screen that is not `locked`, "undefined" on the page is "null" or "undefined" in the words.

class FeedAuditTest {
    @Test
    fun `NFR-09 the reactions of an entry say which entry they are for`() = screensTest {
        val app = signedIn()
        server.givenFeed(listOf(feedEntry(1), feedEntry(2).copy(level = 6)))

        val state = feedOf(app).state.value

        assertEquals(
            listOf("Your reaction: Bob reached level 5.", "Your reaction: Bob reached level 6."),
            state.entries.map { say(it.reactionLabel) },
        )
    }

    @Test
    fun `FR-SOC-02 a reaction of the user that this version does not know marks nothing, and another one can be chosen`() = screensTest {
        val app = signedIn()
        server.givenFeed(listOf(feedEntry(1).copy(myReaction = "high_five")))
        server.on("POST", "/feed/reactions") { reactionAnswer("cheer", 0) }
        val model = feedOf(app)

        assertNull(model.state.value.entries.single().chosen)

        model.react(feedEntryId(1), ReactionKey.Cheer).join()

        assertEquals(ReactionKey.Cheer, model.state.value.entries.single().chosen)
    }

    @Test
    fun `FR-SOC-02 an answer with a reaction this version does not know marks nothing and breaks nothing`() = screensTest {
        val app = signedIn()
        server.givenFeed(listOf(feedEntry(1)))
        server.on("POST", "/feed/reactions") { reactionAnswer("high_five", 0) }
        val model = feedOf(app)

        model.react(feedEntryId(1), ReactionKey.Cheer).join()

        val state = model.state.value
        assertFalse(state.locked)
        assertNull(state.entries.single().chosen)
        assertEquals(listOf("Bob reached level 5."), state.sentences())
    }

    @Test
    fun `FR-SOC-01 an entry whose value is missing altogether is left out, like one whose value is null`() = screensTest {
        val app = signedIn()
        server.givenFeed(
            listOf(
                feedEntry(1).copy(omit = setOf("level")),
                FeedEntryData(2, type = "badge_earned", level = null, omit = setOf("badge")),
                feedEntry(3).copy(level = 7),
            ),
        )

        val state = feedOf(app).state.value

        assertEquals(listOf("Bob reached level 7."), state.sentences())
        for (words in state.sentences() + state.entries.map { say(it.reactionLabel) }) {
            assertFalse(words!!.contains("undefined") || words.contains("null"), words)
        }
        assertEquals(text(StringKey.FeedLevelUp, "Bob", 7), state.entries.single().sentence)
    }
}
