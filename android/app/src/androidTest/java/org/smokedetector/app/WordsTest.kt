package org.smokedetector.app

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.smokedetector.app.ui.words
import org.smokedetector.screens.Amount
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.DayMonthAndYear
import org.smokedetector.screens.OneDecimal
import org.smokedetector.screens.Ordinal
import org.smokedetector.screens.PluralKey
import org.smokedetector.screens.StringKey
import java.util.Locale
import org.smokedetector.screens.Text as ScreenText

/** The words as Android makes them: its plural rules, its grouping of numbers and its dates, in both languages. */
class WordsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** What [texts] say in German and in English, whatever the device speaks. */
    private fun said(vararg texts: ScreenText): Map<String, List<String>> {
        val said = mutableMapOf<String, List<String>>()
        compose.setContent {
            Column {
                for (tag in listOf("de", "en")) Speaking(tag) {
                    val lines = texts.map { words(it) }
                    said[tag] = lines
                    Text(lines.toString())
                }
            }
        }
        compose.waitForIdle()
        return said
    }

    @Composable
    private fun Speaking(tag: String, content: @Composable () -> Unit) {
        val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(tag)) }
        val context = LocalContext.current.createConfigurationContext(configuration)
        CompositionLocalProvider(
            LocalContext provides context, LocalConfiguration provides configuration, LocalResources provides context.resources,
            content = content,
        )
    }

    @Test
    fun FR_I18N_01_one_and_many_have_their_own_words() {
        val said = said(*listOf(0, 1, 2).map { ScreenText.Plural(PluralKey.ProgressDays, it) }.toTypedArray())
        assertEquals(listOf("0 days", "1 day", "2 days"), said["en"])
        assertEquals(listOf("0 Tage", "1 Tag", "2 Tage"), said["de"])
    }

    @Test
    fun FR_I18N_02_numbers_are_grouped_and_have_the_comma_of_the_language() {
        val said = said(
            ScreenText.Str(StringKey.FriendsXp, listOf(Amount(1250))),
            ScreenText.Str(StringKey.SettingsPlanBaseline, listOf(OneDecimal(7.4))),
            ScreenText.Str(StringKey.SettingsPlanBaseline, listOf(OneDecimal(7.0))),
        )
        assertEquals("1,250 XP", said["en"]!![0])
        assertEquals("1.250 XP", said["de"]!![0])
        assertEquals(listOf(true, true), listOf("7.4" in said["en"]!![1], "7,4" in said["de"]!![1]))
        assertEquals(listOf(false, false), listOf("7.0" in said["en"]!![2], "7,0" in said["de"]!![2]))
    }

    @Test
    fun FR_I18N_02_ranks_and_days_are_written_as_the_language_does() {
        val ranks = listOf(1, 2, 3, 4, 11, 21, 22)
        val said = said(
            *ranks.map { ScreenText.Str(StringKey.LeaguesAwardNoXp, listOf(Ordinal(it), 30)) }.toTypedArray(),
            ScreenText.Str(StringKey.LeaguesDates, listOf(DayAndMonth("2026-11-30"), DayMonthAndYear("2026-12-01"))),
        )
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "21st", "22nd").map { "You finished $it of 30." }, said["en"]!!.take(7))
        for ((at, rank) in ranks.withIndex()) assertEquals(said["de"]!![at], true, " $rank. " in said["de"]!![at])
        assertEquals("30 November to 1 December 2026", said["en"]!![7])
        assertEquals("30. November bis 1. Dezember 2026", said["de"]!![7])
    }
}
