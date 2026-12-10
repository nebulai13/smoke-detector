package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.screens.testing.AndroidStrings
import org.smokedetector.screens.testing.WebTexts
import org.smokedetector.screens.testing.placeholdersOf

// The words of the screens (FR-I18N-01): every key a screen model can return (StringKey, PluralKey) is in strings.xml
// in both languages, with exactly the placeholders it declares, and where the web client has the same sentence, the
// words are the web's (the three clients must not drift apart). New: the web checks its keys with the compiler (the
// type `Messages`). When a test here fails after the web words changed: run android/tools/gen_strings.py.

class ScreensStringsTest {
    private fun kinds(args: Array<out Arg>): List<Char> = args.map { if (it == Arg.Number) 'd' else 's' }

    @ParameterizedTest(name = "FR-I18N-01 every text of the screens is there in {0}, with its placeholders")
    @ValueSource(strings = ["en", "de"])
    fun `FR-I18N-01 every text of the screens is there, with its placeholders`(language: String) {
        val xml = AndroidStrings.of(language)
        val problems = mutableListOf<String>()

        for (key in StringKey.entries) {
            val words = xml.strings[key.resName]
            when {
                words == null -> problems += "missing <string name=\"${key.resName}\">"
                words.isBlank() -> problems += "empty ${key.resName}"
                placeholdersOf(words) != kinds(key.args) -> problems += "${key.resName}: ${placeholdersOf(words)} instead of ${kinds(key.args)}"
            }
        }
        for (key in PluralKey.entries) {
            val items = xml.plurals[key.resName]
            if (items == null) {
                problems += "missing <plurals name=\"${key.resName}\">"
                continue
            }
            for (quantity in listOf("one", "other")) {
                val words = items[quantity]
                when {
                    words == null -> problems += "${key.resName} has no quantity $quantity"
                    placeholdersOf(words) != kinds(key.args) -> problems += "${key.resName}/$quantity: ${placeholdersOf(words)} instead of ${kinds(key.args)}"
                }
            }
        }

        assertEquals(emptyList<String>(), problems)
    }

    @ParameterizedTest(name = "FR-I18N-01 the words in {0} are the web client's")
    @ValueSource(strings = ["en", "de"])
    fun `FR-I18N-01 the words are the web client's`(language: String) {
        val xml = AndroidStrings.of(language)
        val web = WebTexts.of(language)
        val problems = mutableListOf<String>()

        for (key in StringKey.entries) {
            val webKey = key.web ?: continue
            val expected = web[webKey]?.let { WebTexts.asAndroid(it, kinds(key.args)) }
            when {
                expected == null -> problems += "the web has no $webKey"
                xml.strings[key.resName] != expected -> problems += "${key.resName}: \"${xml.strings[key.resName]}\" instead of \"$expected\""
            }
        }
        for (key in PluralKey.entries) {
            val webKey = key.web ?: continue
            for (quantity in listOf("one", "other")) {
                val expected = web["${webKey}_$quantity"]?.let { WebTexts.asAndroid(it, kinds(key.args)) }
                val actual = xml.plurals[key.resName]?.get(quantity)
                when {
                    expected == null -> problems += "the web has no ${webKey}_$quantity"
                    actual != expected -> problems += "${key.resName}/$quantity: \"$actual\" instead of \"$expected\""
                }
            }
        }

        assertEquals(emptyList<String>(), problems)
    }

    @ParameterizedTest(name = "FR-I18N-01 the German words of {0} are not the English ones")
    @ValueSource(strings = ["onboarding_disclaimer", "register_outdatedApp", "mail_opensInBrowser"])
    fun `FR-I18N-01 the words only the app has exist in German of their own`(name: String) {
        // New: for the keys without a web counterpart nothing above compares the two languages.
        val english = AndroidStrings.of("en").strings[name]
        val german = AndroidStrings.of("de").strings[name]

        assertNotEquals(null, german)
        assertNotEquals(english, german)
    }
}
