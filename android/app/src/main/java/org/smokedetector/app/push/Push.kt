package org.smokedetector.app.push

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.smokedetector.screens.PushPermission
import org.smokedetector.screens.PushPermissionState
import org.smokedetector.screens.PushTokens
import java.lang.ref.WeakReference

// Notifications on this device (FR-NOTIF-01; HLD §6.3 "Notifications"), the app's side of the interfaces of
// :screens' NotificationsModel.kt: the system's permission and the FCM token. PushMemory is in storage/.

/**
 * The system's permission to show notifications ([PushPermission]).
 *
 * - **Before Android 13** there is no runtime permission: notifications may be shown when they are on for the app in
 *   the system's settings ([PushPermissionState.Granted]), and the app cannot ask when they are off
 *   ([PushPermissionState.Denied]). [request] asks nothing there.
 * - **Android 13 and later:** `POST_NOTIFICATIONS` (declared in the manifest). [request] shows the system's question
 *   through the activity's [ActivityResultLauncher] ([attach]); it is called from the button only, never at a start.
 *   Granted, but notifications switched off for the app in the system's settings: [PushPermissionState.Denied].
 *
 * **Asked and refused for good.** The system says nothing directly; what it says is whether it would explain the
 * question again (`shouldShowRequestPermissionRationale`): false before the first answer, true after one "Don't allow",
 * false again after the second (the system then never shows the question again). A question closed without an answer
 * (tapped outside, back) leaves it as it was. So: refused, and the explanation went from "would show" to "would not",
 * is refused for good; that is noted in [prefs] (`denied-for-good`, nothing else) and cleared as soon as the permission
 * is granted again (in the system's settings). Not refused for good is [PushPermissionState.CanAsk].
 */
class AndroidPushPermission(context: Context) : PushPermission {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PERMISSION_FILE, Context.MODE_PRIVATE)

    private var activity: WeakReference<Activity>? = null
    private var launcher: ActivityResultLauncher<String>? = null

    /** The question on its way (one at a time; a rotation re-attaches and the same question answers it). */
    private var asking: CompletableDeferred<Boolean>? = null

    /** The activity shown registered its launcher (in `onCreate`, before it is started). Main thread. */
    fun attach(activity: Activity, launcher: ActivityResultLauncher<String>) {
        this.activity = WeakReference(activity)
        this.launcher = launcher
    }

    /** The activity is gone. Main thread. */
    fun detach(activity: Activity) {
        if (this.activity?.get() === activity) {
            this.activity = null
            launcher = null
        }
    }

    /** The launcher's answer (`true`: granted). Main thread. */
    fun answered(granted: Boolean) {
        asking?.complete(granted)
        asking = null
    }

    override fun state(): PushPermissionState {
        val enabled = NotificationManagerCompat.from(app).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return if (enabled) PushPermissionState.Granted else PushPermissionState.Denied
        }
        if (granted()) {
            if (deniedForGood()) prefs.edit { remove(DENIED_FOR_GOOD) }
            return if (enabled) PushPermissionState.Granted else PushPermissionState.Denied
        }

        return if (deniedForGood()) PushPermissionState.Denied else PushPermissionState.CanAsk
    }

    override suspend fun request(): PushPermissionState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return state()
        val before = state()
        if (before != PushPermissionState.CanAsk) return before
        val answer = withContext(Dispatchers.Main) {
            val shown = activity?.get()
            val ask = launcher
            if (shown == null || ask == null) return@withContext null
            val explainedBefore = rationale(shown)
            val pending = asking ?: CompletableDeferred<Boolean>().also {
                asking = it
                try {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: IllegalStateException) {
                    // The launcher is not registered (any more): no question.
                    asking = null
                    it.complete(false)
                }
            }
            val granted = pending.await()
            val explainsNow = activity?.get()?.let { rationale(it) } ?: explainedBefore
            if (!granted && explainedBefore && !explainsNow) prefs.edit { putBoolean(DENIED_FOR_GOOD, true) }
            granted
        }
        if (answer == null) return before

        return state()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun granted(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun deniedForGood(): Boolean = prefs.getBoolean(DENIED_FOR_GOOD, false)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun rationale(activity: Activity): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)

    private companion object {
        const val PERMISSION_FILE = "smoke-detector-push-permission"
        const val DENIED_FOR_GOOD = "denied-for-good"
    }
}

/**
 * The FCM token of this installation ([PushTokens]) as long as there is no Firebase project: not available. The
 * settings then say "This device cannot get notifications of the app yet." and ask nothing.
 *
 * NOTE (owner decision): the real one is `FirebaseMessaging.getInstance()` with `available()` true when Google Play
 * services are there (`GoogleApiAvailability.isGooglePlayServicesAvailable`), `token()` as `getToken().await()` (null on
 * failure, never logged), `delete()` as `deleteToken().await()` (never throws), plus a `FirebaseMessagingService` whose
 * `onNewToken` calls `PushDevice.tokenChanged()` and whose notification tap opens [org.smokedetector.app.MainActivity]
 * with the push's `type` in [org.smokedetector.app.MainActivity.PUSH_TYPE]. It needs a Firebase project, its
 * `google-services.json` in `app/`, the Google services Gradle plugin and the `firebase-messaging` dependency, and the
 * server's FCM credentials: none of them exist yet, and none is added here.
 */
object NoPushTokens : PushTokens {
    override fun available(): Boolean = false

    override suspend fun token(): String? = null

    override suspend fun delete() = Unit
}
