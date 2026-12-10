package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.screens.testing.AndroidStrings
import org.smokedetector.screens.testing.text
import org.smokedetector.screens.testing.wordsOf

// The words of slice 3 (FR-I18N-01), besides what ScreensStringsTest checks for every key: the words only the app has
// exist in German of their own; the web's bare `%` survives the trip through strings.xml (escaped as `%%` there, one `%`
// once formatted); the ordinals ("2nd", "2."), the grouped XP ("1,250" / "1.250") and the dates with their year.

class SocialStringsTest {
    @ParameterizedTest(name = "FR-I18N-01 the German words of {0} are not the English ones")
    @ValueSource(strings = ["friends_share", "friends_confirmInvite", "friends_inviteDismiss"])
    fun `FR-I18N-01 the words only the app has exist in German of their own`(name: String) {
        val english = AndroidStrings.of("en").strings[name]
        val german = AndroidStrings.of("de").strings[name]

        assertNotEquals(null, german)
        assertNotEquals(english, german)
    }

    @Test
    fun `FR-I18N-01 the question before a request from an invite link has the agreed words`() {
        assertEquals("Send a friend request with this invite code?", wordsOf(text(StringKey.FriendsConfirmInvite)))
        assertEquals("Mit diesem Einladungscode eine Freundschaftsanfrage senden?", wordsOf(text(StringKey.FriendsConfirmInvite), "de"))
    }

    @ParameterizedTest(name = "FR-I18N-01 the % of {0} is escaped in strings.xml and one % once formatted")
    @ValueSource(strings = ["duels_youLess", "duels_youMore", "duels_theyLess", "duels_theyMore", "leagues_less", "leagues_more"])
    fun `FR-I18N-01 a bare percent sign is escaped for Android and formatted back`(name: String) {
        for (language in listOf("en", "de")) {
            val raw = AndroidStrings.of(language).strings[name]!!
            assertTrue(raw.contains("%%"), "$language $name: $raw")
            assertTrue(Regex("%[0-9]+\\$").containsMatchIn(raw), raw)
        }
        assertEquals("You: 40 % less", wordsOf(text(StringKey.DuelsYouLess, 40)))
        assertEquals("Bob: 5 % mehr", wordsOf(text(StringKey.DuelsTheyMore, "Bob", 5), "de"))
        assertEquals("50 % less", wordsOf(text(StringKey.LeaguesLess, 50)))
    }

    @ParameterizedTest(name = "FR-COMP-08 the rank {0} is \"{1}\" in English and \"{2}\" in German")
    @CsvSource("1, 1st, 1.", "2, 2nd, 2.", "3, 3rd, 3.", "4, 4th, 4.", "11, 11th, 11.", "12, 12th, 12.", "13, 13th, 13.", "21, 21st, 21.", "22, 22nd, 22.", "103, 103rd, 103.")
    fun `FR-COMP-08 an ordinal is picked by the ordinal rules of the language`(rank: Int, english: String, german: String) {
        // Chosen: the model gives an Ordinal argument; the UI picks one of the four leagues_ordinal* keys by
        // PluralRules(ORDINAL) of its language (the web's Intl.PluralRules), German has `other` only.
        assertEquals("You finished $english of 30.", wordsOf(text(StringKey.LeaguesAwardNoXp, Ordinal(rank), 30)))
        assertEquals("Du bist $german von 30 geworden.", wordsOf(text(StringKey.LeaguesAwardNoXp, Ordinal(rank), 30), "de"))
    }

    @Test
    fun `FR-FRND-03 XP are grouped by the language, as the web groups them`() {
        // Pinned: the model hands an Amount; the UI formats it with the grouping of its language.
        assertEquals("1,250 XP", wordsOf(text(StringKey.FriendsXp, Amount(1250))))
        assertEquals("1.250 XP", wordsOf(text(StringKey.FriendsXp, Amount(1250)), "de"))
        assertEquals("+1,000 XP", wordsOf(text(StringKey.DuelsXp, Amount(1000))))
        assertEquals("You finished 1st of 4 and earned 1,200 XP.", wordsOf(text(StringKey.LeaguesAward, Ordinal(1), 4, Amount(1200))))
    }

    @Test
    fun `FR-COMP-06 a period crossing New Year names both years`() {
        val dates = text(StringKey.LeaguesDates, DayMonthAndYear("2026-12-28"), DayMonthAndYear("2027-01-03"))

        assertEquals("28 December 2026 to 3 January 2027", wordsOf(dates))
        assertEquals("28. Dezember 2026 bis 3. Januar 2027", wordsOf(dates, "de"))
    }
}
