package org.smokedetector.app

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.smokedetector.app.ui.SmokeDetectorTheme

/**
 * The colours are those of docs/BRAND.md in every role. A role the theme does not name gets Material's own colour, and
 * those are shades of purple: in dialogs, chosen chips, the track of a progress bar, the edge of a button.
 */
class ThemeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun NFR_09_no_role_is_left_to_materials_purple_in_light_and_dark() {
        val schemes = mutableMapOf<String, ColorScheme>()
        compose.setContent {
            for ((name, night) in listOf("light" to Configuration.UI_MODE_NIGHT_NO, "dark" to Configuration.UI_MODE_NIGHT_YES)) {
                val configuration = Configuration(LocalConfiguration.current).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                }
                CompositionLocalProvider(LocalConfiguration provides configuration) {
                    SmokeDetectorTheme { schemes[name] = MaterialTheme.colorScheme }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(setOf("light", "dark"), schemes.keys)
        val purple = schemes.flatMap { (name, scheme) -> roles(scheme).filterValues(::isPurple).keys.map { "$name $it" } }.sorted()
        assertEquals(emptyList<String>(), purple)
    }

    /** Every colour of the scheme by its name, so that a role a later Material adds is checked too. */
    private fun roles(scheme: ColorScheme): Map<String, Color> {
        val roles = ColorScheme::class.java.methods
            .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
            .associate { it.name.removePrefix("get").substringBefore('-') to Color((it.invoke(scheme) as Long).toULong()) }
        assertTrue("the roles are found: ${roles.keys}", roles.size > 30)
        return roles
    }

    private fun isPurple(color: Color): Boolean {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        return hsv[0] in 235f..345f && hsv[1] > 0.02f
    }
}
