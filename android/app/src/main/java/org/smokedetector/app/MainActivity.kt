package org.smokedetector.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import org.smokedetector.app.ui.SmokeDetectorUi

/**
 * The one activity of the app: it shows the UI of the process's [org.smokedetector.screens.AppModel], and hands an
 * invite link it was opened with to [org.smokedetector.screens.AppModel.inviteLinkOpened] (FR-FRND-01).
 *
 * The invite link is `smokedetector://invite#<code>` (the intent filter in the manifest; the activity is `singleTask`,
 * so a link tapped in another app while this one runs arrives here through [onNewIntent] instead of starting a second
 * copy of the activity). It is handed over exactly once per intent: at a cold start only when the activity is new
 * (`savedInstanceState == null`, so not again after a rotation or when the process is restored) and not launched from
 * the recents screen (which delivers the old intent again); in [onNewIntent] each time; and the intent is marked as
 * taken, so nothing reads it twice. The link is never logged.
 *
 * NOTE: an App Link (`https://<web host>/invite#<code>`, `autoVerify`) would open the app from an ordinary web link too,
 * but Android verifies it only against `/.well-known/assetlinks.json` on that host, with the app's signing certificate.
 * That file is a deployment item (a hot zone, for the owner to decide); until it exists, only the custom scheme is
 * declared, and no host is named here.
 *
 * **A tapped notification** (FR-NOTIF-02) opens this activity with the push's `type` in the extra [PUSH_TYPE] (FCM puts
 * the data of a notification message into the extras of the launcher intent); the type alone goes to
 * [org.smokedetector.screens.AppModel.openFromPush], once per intent as for the invite link, and no other extra of the
 * push is read. Nothing sends notifications yet (no Firebase project). The activity is exported (it is the launcher), so
 * any app could start it with that extra: the worst it can do is open one of the app's own screens, with the app
 * model's guards.
 *
 * **The notification permission** (Android 13 and later): the activity registers the launcher of the system's question
 * and hands it to the process's [org.smokedetector.app.push.AndroidPushPermission], which uses it when the settings'
 * button asks; a rotation registers it again and the answer still arrives.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The app shows health data (how much somebody smokes): no screenshot, no screen recording or casting, and a
        // blank picture in the list of recent apps.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as SmokeDetectorApp
        val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            app.pushPermission.answered(granted)
        }
        app.pushPermission.attach(this, permission)
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) {
            handOverInvite(intent)
            handOverPush(intent)
        }
        setContent { SmokeDetectorUi(app, leave = ::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handOverInvite(intent)
        handOverPush(intent)
    }

    override fun onDestroy() {
        (application as SmokeDetectorApp).pushPermission.detach(this)
        super.onDestroy()
    }

    /** The type of a tapped notification not handed over yet goes to the app model, and the intent is marked as taken. */
    private fun handOverPush(intent: Intent?) {
        if (intent == null || !intent.hasExtra(PUSH_TYPE) || intent.getBooleanExtra(PUSH_TAKEN, false)) return
        val type = intent.getStringExtra(PUSH_TYPE)
        intent.putExtra(PUSH_TAKEN, true)
        (application as SmokeDetectorApp).appModel.openFromPush(type)
    }

    /** An invite link not handed over yet goes to the app model, and the intent is marked as taken. */
    private fun handOverInvite(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_VIEW || intent.getBooleanExtra(TAKEN, false)) return
        val link = intent.data ?: return
        if (link.scheme != INVITE_SCHEME || link.host != INVITE_HOST) return
        intent.putExtra(TAKEN, true)
        (application as SmokeDetectorApp).appModel.inviteLinkOpened(link.toString())
    }

    companion object {
        /** The extra of a tapped notification that names its type (`duel_result`, `reaction`, …). */
        const val PUSH_TYPE = "type"

        private const val PUSH_TAKEN = "org.smokedetector.app.PUSH_TAKEN"
        private const val INVITE_SCHEME = "smokedetector"
        private const val INVITE_HOST = "invite"

        /** Marks an intent whose invite link was handed over (in memory; never written anywhere). */
        private const val TAKEN = "org.smokedetector.app.INVITE_TAKEN"
    }
}
