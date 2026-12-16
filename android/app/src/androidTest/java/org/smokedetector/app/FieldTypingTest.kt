package org.smokedetector.app

import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.smokedetector.app.ui.Field
import kotlin.random.Random

/**
 * A field whose value comes back from a screen model's flow, typed into as a keyboard does it: through the input
 * connection, letter after letter, with pauses of every length. No letter may be lost, doubled or put elsewhere.
 *
 * The device's own keyboard is kept out ([InterceptPlatformTextInput]): attached next to the test's connection it ends
 * the word being composed whenever the cursor moves, and letters double whatever the app does. `adb shell input text`
 * has the same trouble, so a doubled first letter after it says nothing about the app.
 */
@OptIn(ExperimentalComposeUiApi::class)
class FieldTypingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private data class State(val name: String = "")

    @Volatile
    private var session: PlatformTextInputMethodRequest? = null

    @Test
    fun FR_ACC_01_every_letter_typed_fast_arrives_once_and_in_order() {
        val model = MutableStateFlow(State())
        compose.setContent {
            val state by model.collectAsStateWithLifecycle()
            InterceptPlatformTextInput({ request, _ -> session = request; awaitCancellation() }) {
                Field(state.name, { typed -> model.update { it.copy(name = typed) } }, "Name", null, KeyboardType.Text, null)
            }
        }
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        val random = Random(20261216)
        val wrong = mutableListOf<String>()
        repeat(ROUNDS) { round ->
            val keyboard = compose.runOnUiThread { session!!.createInputConnection(EditorInfo()) }
            for (end in 1..WORD.length) {
                compose.activity.runOnUiThread { keyboard.letter(end, composing = round % 2 == 0) }
                SystemClock.sleep(random.nextLong(0, 18))
            }
            compose.runOnUiThread { keyboard.finishComposingText() }
            compose.waitForIdle()
            if (model.value.name != WORD) wrong += model.value.name
            compose.runOnUiThread { keyboard.deleteSurroundingText(100, 100) }
            compose.waitForIdle()
        }
        assertEquals("typed \"$WORD\" $ROUNDS times; what arrived wrong", emptyList<String>(), wrong)
    }

    /** One more letter: as the word being composed (most keyboards), or committed at once (a hardware keyboard). */
    private fun InputConnection.letter(end: Int, composing: Boolean) {
        if (composing) setComposingText(WORD.substring(0, end), 1) else commitText(WORD.substring(end - 1, end), 1)
    }

    private companion object {
        const val WORD = "Quick brown fox"
        const val ROUNDS = 40
    }
}
