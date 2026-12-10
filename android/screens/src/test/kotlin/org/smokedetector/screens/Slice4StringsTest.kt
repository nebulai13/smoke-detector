package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.screens.testing.AndroidStrings
import org.smokedetector.screens.testing.plural
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.text

// The words of slice 4 (FR-I18N-01), besides what ScreensStringsTest checks for every key: the words only the app has
// exist in German of their own; the plan's words are those of the web branch dev/web-leftovers (app-only until it is
// merged); the baseline is written for the language; the milestones never say "smoking" of a friend in German.

class Slice4StringsTest {
    @ParameterizedTest(name = "FR-I18N-01 the German words of {0} are not the English ones")
    @ValueSource(
        strings = [
            "push_title", "push_unavailable", "push_denied", "push_off", "push_on", "push_turnOn", "push_turnOff",
            "push_notAnswered", "push_notRegistered", "settings_data_handedOver", "settings_delete_noAnswer",
            "settings_plan_title", "settings_plan_baseline", "settings_plan_limit", "settings_plan_pending",
            "settings_plan_save", "settings_plan_saved", "settings_plan_unchanged",
        ],
    )
    fun `FR-I18N-01 the words only the app has exist in German of their own`(name: String) {
        val english = AndroidStrings.of("en").strings[name]
        val german = AndroidStrings.of("de").strings[name]

        assertNotEquals(null, english)
        assertNotEquals(null, german)
        assertNotEquals(english, german)
    }

    @Test
    fun `FR-PLAN-01 the plan's words are the web's of the branch dev-web-leftovers`() {
        // Copied from web/src/i18n/{en,de}.ts of dev/web-leftovers (`settings.plan.*`). When that branch is merged,
        // Text.kt names the web keys and ScreensStringsTest compares them; this test can go then.
        assertEquals("Your plan", say(text(StringKey.SettingsPlanTitle)))
        assertEquals("Dein Plan", say(text(StringKey.SettingsPlanTitle), "de"))
        assertEquals("Your limit today: 6.", say(text(StringKey.SettingsPlanLimit, 6)))
        assertEquals("Dein Limit heute: 6.", say(text(StringKey.SettingsPlanLimit, 6), "de"))
        assertEquals("Save the plan", say(text(StringKey.SettingsPlanSave)))
        assertEquals("Plan saved. Nothing you reached is reset.", say(text(StringKey.SettingsPlanSaved)))
        assertEquals("Deine Änderung gilt ab 3. Dezember 2026. Bis dahin richtet sich dein Limit nach dem Plan, wie er war.", say(text(StringKey.SettingsPlanPending, DayMonthAndYear("2026-12-03")), "de"))
        assertEquals("Nothing was changed.", say(text(StringKey.SettingsPlanUnchanged)))
        assertEquals(say(text(StringKey.SettingsProfileUnchanged), "de"), say(text(StringKey.SettingsPlanUnchanged), "de"))
    }

    @Test
    fun `FR-PLAN-01 the baseline is written for the language, with at most one decimal place`() {
        // Pinned: the model hands a OneDecimal; the UI formats it for its language (the web's Intl.NumberFormat).
        assertEquals("Your baseline now: 7.4 a day. It follows what you log, week by week.", say(text(StringKey.SettingsPlanBaseline, OneDecimal(7.4))))
        assertEquals("Deine Basis jetzt: 7,4 am Tag. Sie folgt dem, was du einträgst, Woche für Woche.", say(text(StringKey.SettingsPlanBaseline, OneDecimal(7.4)), "de"))
        assertTrue(say(text(StringKey.SettingsPlanBaseline, OneDecimal(7.0)))!!.startsWith("Your baseline now: 7 a day."))
    }

    @Test
    fun `FR-SOC-02 each reaction has its sign, the same in every language`() {
        assertEquals(listOf("cheer", "strong", "keep_going"), ReactionKey.entries.map { it.wire })
        assertEquals(listOf("👏", "💪", "🔥"), ReactionKey.entries.map { it.emoji })
        assertEquals("Bob says stay strong", say(text(ReactionKey.Strong.reacted, "Bob")))
        assertEquals("Bob sagt: Bleib stark", say(text(ReactionKey.Strong.reacted, "Bob"), "de"))
    }

    @Test
    fun `FR-GAME-09 a milestone in the feed says "Eintrag" in German, never "Rauchen" - the friend may only vape`() {
        for (key in HealthMilestoneKey.entries) {
            val german = say(text(key.nameWords), "de")!!
            assertTrue(german.contains("Eintrag"), german)
            assertFalse(german.contains("Rauch"), german)
        }
    }

    @Test
    fun `FR-ACC-07, FR-ACC-08 the waits are said in whole minutes, one in the singular`() {
        assertTrue(say(plural(PluralKey.SettingsDataLimit, 1))!!.endsWith("in 1 minute."))
        assertTrue(say(plural(PluralKey.SettingsDataLimit, 30))!!.endsWith("in 30 minutes."))
        assertEquals("Too many attempts. Nothing was deleted. Try again in 1 minute.", say(plural(PluralKey.SettingsDeleteTooMany, 1)))
        assertEquals("Zu viele Versuche. Es wurde nichts gelöscht. Versuch es in 15 Minuten noch einmal.", say(plural(PluralKey.SettingsDeleteTooMany, 15), "de"))
    }

    @Test
    fun `FR-NOTIF-01 the app's words about notifications speak of this device, never of a browser`() {
        val keys = listOf(StringKey.PushTitle, StringKey.PushUnavailable, StringKey.PushDenied, StringKey.PushOff, StringKey.PushOn, StringKey.PushTurnOn, StringKey.PushTurnOff, StringKey.PushNotAnswered, StringKey.PushNotRegistered)
        for (key in keys) {
            assertNull(key.web, key.name)
            for (language in listOf("en", "de")) {
                assertFalse(say(text(key), language)!!.contains("rowser"), "${key.name} $language")
            }
        }
    }
}
