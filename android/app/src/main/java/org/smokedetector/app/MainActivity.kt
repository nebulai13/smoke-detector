package org.smokedetector.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.smokedetector.app.ui.SmokeDetectorUi

/** The one activity of the app: it shows the UI of the process's [org.smokedetector.screens.AppModel]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The app shows health data (how much somebody smokes): no screenshot, no screen recording or casting, and a
        // blank picture in the list of recent apps.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as SmokeDetectorApp
        setContent { SmokeDetectorUi(app, leave = ::finish) }
    }
}
