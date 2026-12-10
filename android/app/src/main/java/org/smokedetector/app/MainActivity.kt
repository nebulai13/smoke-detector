package org.smokedetector.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.smokedetector.app.ui.SmokeDetectorUi

/** The one activity of the app: it shows the UI of the process's [org.smokedetector.screens.AppModel]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as SmokeDetectorApp
        setContent { SmokeDetectorUi(app, leave = ::finish) }
    }
}
