package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.smokedetector.screens.testing.AndroidStrings
import java.security.MessageDigest

// The consent texts (SRS FR-ACC-02, LEG-03), ported from web/src/app/consents.test.ts. A consent is given to a text,
// and the version names that text, so a text cannot change without its version: the fingerprints below are the web's,
// of the German and the English wording together. The app's texts are the web's words (ScreensStringsTest), so the
// same fingerprints hold.
//
// When this test fails because a text was changed on purpose: give the consent a new version in RegisterModel.kt
// (CONSENT_TEXT_VERSIONS), in web/src/app/consents.ts and on the server, then put the new fingerprint here and there.

class ConsentsTest {
    private val fingerprints = mapOf(
        ConsentKey.Age18 to ("draft-2" to "55bc1a6317ba3da3"),
        ConsentKey.Art9 to ("draft-2" to "d331ee20cbe75b91"),
        ConsentKey.Privacy to ("draft-2" to "5ee0f1bd18971e79"),
    )

    private fun fingerprint(key: ConsentKey): String {
        val text = "${AndroidStrings.of("de").strings.getValue(key.text.resName)}\n${AndroidStrings.of("en").strings.getValue(key.text.resName)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))

        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }.take(16)
    }

    @ParameterizedTest(name = "LEG-03 the text of {0} is the one its version names, in both languages")
    @EnumSource(ConsentKey::class)
    fun `LEG-03 the text of a consent is the one its version names, in both languages`(key: ConsentKey) {
        assertEquals(fingerprints.getValue(key), CONSENT_TEXT_VERSIONS.getValue(key) to fingerprint(key))
    }

    @Test
    fun `FR-FRND-03 the consent to the smoking data names everything friends see`() {
        // What a consent says has to be true: friends see XP and, as far as the setting allows, health milestones too.
        val english = AndroidStrings.of("en").strings.getValue("consent_art9")
        val german = AndroidStrings.of("de").strings.getValue("consent_art9")

        assertTrue(english.contains("XP"))
        assertTrue(english.contains("health milestones", ignoreCase = true))
        assertTrue(german.contains("XP"))
        assertTrue(german.contains("Gesundheits-Meilensteine", ignoreCase = true))
    }
}
