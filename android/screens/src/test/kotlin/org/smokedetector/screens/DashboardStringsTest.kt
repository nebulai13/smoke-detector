package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.screens.testing.AndroidStrings
import org.smokedetector.screens.testing.words

// The words of the dashboard (FR-I18N-01), besides what ScreensStringsTest checks for every key: the word only the app
// has exists in German of its own, and the sentences with a day name it twice where the web does.

class DashboardStringsTest {
    @ParameterizedTest(name = "FR-I18N-01 the German words of {0} are not the English ones")
    @ValueSource(strings = ["dashboard_cannotKeepLogs"])
    fun `FR-I18N-01 the dashboard's words only the app has exist in German of their own`(name: String) {
        val english = AndroidStrings.of("en").strings[name]
        val german = AndroidStrings.of("de").strings[name]

        assertNotEquals(null, german)
        assertNotEquals(english, german)
    }

    @Test
    fun `FR-GAME-06 the hint about an earlier open day names the day each time the web does`() {
        val hint = Text.Str(StringKey.DashboardStreakEndedDay, listOf(DayAndMonth("2026-11-30")))

        assertEquals(
            "30 November is not checked in yet, and that ended your check-in streak. Check in 30 November while it is open, and the streak goes on.",
            words(hint),
        )
        assertEquals(
            "Für den 30. November fehlt noch der Check-in, und das hat deine Check-in-Serie beendet. Hol ihn nach, solange der Tag offen ist, dann läuft die Serie weiter.",
            words(hint, "de"),
        )
    }
}
