package org.smokedetector.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

/** That [AccessibilityTest] can fail at all: the same checks refuse a small button without a name. */
@SdkSuppress(minSdkVersion = 34)
class AccessibilityControlTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun NFR_09_the_checks_refuse_a_small_button_without_a_name() {
        compose.enableAccessibilityChecks()
        compose.setContent { Box(Modifier.size(12.dp).clickable { }) }
        assertThrows(Throwable::class.java) { compose.onRoot().tryPerformAccessibilityChecks() }
    }
}
