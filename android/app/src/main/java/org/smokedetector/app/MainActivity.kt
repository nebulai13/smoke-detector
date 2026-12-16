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
 * (`savedInstanceState == null`, so not again after a rotation or when the process is restored); in [onNewIntent] each
 * time; never for an intent launched from the recents screen (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`, which delivers the
 * old intent again), in either place; and the intent is marked as taken, so nothing reads it twice. The link is never
 * logged.
 *
 * **An intent from outside is not trusted to unparcel.** The activity is exported: any app can start it with extras the
 * app cannot read (a class it does not have, a damaged parcel), and reading any extra then throws
 * (`BadParcelableException` or another `RuntimeException` from unparcelling). Every read of the intent's link, extras
 * and marks happens inside a try: when it throws, there is no link and no push type, nothing is handed over, and the app
 * starts as usual. Only the reading is guarded: what the app model does with a link or a type is not swallowed.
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
 *
 * **The "save as" picker of the data export** (FR-ACC-07) is registered the same way and handed to the process's
 * [org.smokedetector.app.export.ExportSaver]: the settings open it, the answer (the document chosen, or none) goes to the
 * saver, which takes the export from the settings' model at that moment.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The app shows health data (how much somebody smokes): no screenshot, no screen recording or casting, and a
        // blank picture in the list of recent apps. Only a debug build made for taking pictures leaves it out
        // (-Psmokedetector.allowScreenshots=true, see app/build.gradle.kts; the constant false in a release build).
        if (!BuildConfig.ALLOW_SCREENSHOTS) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        val app = application as SmokeDetectorApp
        val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            app.pushPermission.answered(granted)
        }
        app.pushPermission.attach(this, permission)
        // The "save as" picker of the data export: registered here, not in a composable, so that its answer arrives
        // also after a rotation or when the settings were left meanwhile.
        val saveAs = registerForActivityResult(ActivityResultContracts.CreateDocument(EXPORT_TYPE)) { uri ->
            app.exportSaver.chosen(uri)
        }
        app.exportSaver.attach(this, saveAs)
        if (savedInstanceState == null) handOver(intent)
        setContent { SmokeDetectorUi(app, leave = ::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handOver(intent)
    }

    override fun onDestroy() {
        val app = application as SmokeDetectorApp
        app.pushPermission.detach(this)
        app.exportSaver.detach(this)
        super.onDestroy()
    }

    /**
     * Hands the invite link and the push type of [intent] to the app model, each once, unless the intent was launched
     * from the recents screen. What is read comes first, guarded; the app model is called after, unguarded.
     */
    private fun handOver(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val link = takeInvite(intent)
        val push = takePush(intent)
        val app = application as SmokeDetectorApp
        if (link != null) app.appModel.inviteLinkOpened(link)
        if (push != null) app.appModel.openFromPush(push.type)
    }

    /** The type of a tapped notification not taken yet (the type itself may be absent: `null`), marking it as taken. */
    private fun takePush(intent: Intent): Push? = unparcelled {
        if (!intent.hasExtra(PUSH_TYPE) || intent.getBooleanExtra(PUSH_TAKEN, false)) return@unparcelled null
        val type = intent.getStringExtra(PUSH_TYPE)
        intent.putExtra(PUSH_TAKEN, true)
        Push(type)
    }

    /** An invite link not taken yet, marking it as taken. */
    private fun takeInvite(intent: Intent): String? = unparcelled {
        if (intent.action != Intent.ACTION_VIEW || intent.getBooleanExtra(TAKEN, false)) return@unparcelled null
        val link = intent.data ?: return@unparcelled null
        if (link.scheme != INVITE_SCHEME || link.host != INVITE_HOST) return@unparcelled null
        intent.putExtra(TAKEN, true)
        link.toString()
    }

    /** The push type of an intent (the extra may be there without a value). */
    private class Push(val type: String?)

    /**
     * [read] of an intent from outside: an extra that cannot be unparcelled (`BadParcelableException`, or any other
     * `RuntimeException` of the bundle) means nothing was there. Nothing of the intent or the exception is logged.
     */
    private inline fun <T> unparcelled(read: () -> T?): T? = try {
        read()
    } catch (_: RuntimeException) {
        // BadParcelableException is a RuntimeException too.
        null
    }

    companion object {
        /** The extra of a tapped notification that names its type (`duel_result`, `reaction`, …). */
        const val PUSH_TYPE = "type"

        /** The type of the data export's document (the model's `ExportFile.mimeType`). */
        private const val EXPORT_TYPE = "application/json"

        private const val PUSH_TAKEN = "org.smokedetector.app.PUSH_TAKEN"
        private const val INVITE_SCHEME = "smokedetector"
        private const val INVITE_HOST = "invite"

        /** Marks an intent whose invite link was handed over (in memory; never written anywhere). */
        private const val TAKEN = "org.smokedetector.app.INVITE_TAKEN"
    }
}
