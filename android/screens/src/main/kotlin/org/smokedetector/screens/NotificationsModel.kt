package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

// Slice 4: notifications on this device (SRS FR-NOTIF-01 to FR-NOTIF-03, NFR-03, LEG-03; HLD §4.15, §6.2
// "Notifications in this browser", which this follows for a phone; the web's `core/push/webPush.ts` and
// `screens/settings/PushSection.tsx`). Declarations only: not built yet.
//
// The system's permission is the opt-in. The device side is behind three interfaces the app module implements:
// [PushPermission] (POST_NOTIFICATIONS on Android 13 and later), [PushTokens] (the FCM registration token: Firebase
// LATER; until there is a Firebase project the app module ships one whose `available()` is `false`, and the screen says
// that this device cannot get notifications yet) and [PushMemory] (the device id and whose choice it was).

/** The system's permission to show notifications, as the app sees it without asking. */
public enum class PushPermissionState {
    /** Notifications may be shown. */
    Granted,

    /** Not granted, and the system's question can be shown (Android 13 and later, not refused for good). */
    CanAsk,

    /** Not granted, and the app cannot ask (refused for good, or notifications of the app switched off in the system). */
    Denied,
}

/**
 * The system's permission (:app). Android 13 and later: `POST_NOTIFICATIONS` (a runtime permission); before: whether
 * notifications of the app are on in the system (`NotificationManagerCompat.areNotificationsEnabled()`), which the app
 * cannot ask for ([PushPermissionState.Denied] when off).
 */
public interface PushPermission {
    /** Now, without asking anything. */
    public fun state(): PushPermissionState

    /**
     * Shows the system's question and answers the state afterwards. Called on the button only, never when a screen
     * opens or the app starts. A question closed without an answer leaves [PushPermissionState.CanAsk].
     */
    public suspend fun request(): PushPermissionState
}

/** The FCM registration token of this installation (:app, with Firebase Cloud Messaging; LATER). */
public interface PushTokens {
    /**
     * Whether this installation can get push at all (a Firebase project in the build, Google Play services on the
     * device). `false` in the app module until there is a Firebase project: "This device cannot get notifications of the
     * app yet." Cheap, asks nothing of the network.
     */
    public fun available(): Boolean

    /** The current token (`FirebaseMessaging.getToken()`); `null` when none can be had now. Never logged. */
    public suspend fun token(): String?

    /**
     * Deletes the token (`FirebaseMessaging.deleteToken()`): nothing sent to it arrives any more, and FCM answers
     * `UNREGISTERED` to the server, which then deletes the device. Never throws.
     */
    public suspend fun delete()
}

/**
 * What the device keeps for notifications (SharedPreferences in :app; NOT per account, and not forgotten by
 * [AccountDeviceData.forget]): the id of this installation, and the account that turned notifications on here.
 */
public interface PushMemory {
    /** The device id (a UUID made by the app once per installation), `null` before the first. */
    public suspend fun deviceId(): String?

    public suspend fun setDeviceId(id: String)

    /** The id of the account that turned notifications on on this device (an id, nothing else), `null` for none. */
    public suspend fun owner(): String?

    /** Remembers [userId] as the one who turned them on, or nobody (`null`). */
    public suspend fun setOwner(userId: String?)
}

/**
 * Notifications on this device for the whole process (one per process, made by :app and given to [AppModel.usePush]
 * before [AppModel.start]). Every request goes through the API of the account it is for (`services.apiFor(userId)`);
 * the device id travels in the body of `POST /devices` and `POST /devices/remove` only.
 *
 * - **Registering:** `POST /devices {"deviceId", "platform": "android", "token"}`. The device id is made once (a random
 *   UUID) and kept ([PushMemory.setDeviceId]); neither a logout, nor [AccountDeviceData.forget], nor deleting the
 *   account removes it. Right before the request leaves, the device remembers the account as the one who turned
 *   notifications on ([PushMemory.setOwner]); when the server refuses it, the account is forgotten again and the token
 *   deleted ([PushTokens.delete]): no registration is left that the server knows nothing of.
 * - **Nobody inherits it** (LEG-03): a device remembered for another account than the one signed in is never registered
 *   for the one signed in. At the start of the app ([AppModel] calls it once an account is loaded) and when the
 *   settings load, the token is deleted and the other account forgotten, without a request and without a question;
 *   whoever is signed in has allowed nothing and gets nothing until they turn notifications on. A device remembered for
 *   nobody is left alone (no token of this installation is registered anywhere then).
 * - **Registered again:** the own registration (remembered for the signed-in account, the permission granted, a token
 *   to be had) is registered again at the start of the app and when the settings load (one request for the two), and
 *   whenever FCM renews the token ([tokenChanged]). A permission that was taken back meanwhile
 *   ([PushPermissionState.Denied]) removes the device instead (`POST /devices/remove`), deletes the token and forgets
 *   the account.
 * - **Logout first:** [AppModel.logOut] asks this first, while the token is still good: when the device is remembered
 *   for the account that logs out, `POST /devices/remove {"deviceId"}`, then the token is deleted and the account
 *   forgotten; a failure never stops the logout. Remembered for nobody or somebody else: nothing about devices is asked.
 * - **Overtaken:** a logout, a turn-off or a deletion overtakes a registration that is still underway (waiting for the
 *   token, or for its answer): nothing is registered after it, and a registration that went out meanwhile is removed
 *   again.
 */
public class PushDevice(
    private val services: Services,
    private val permission: PushPermission,
    private val tokens: PushTokens,
    private val memory: PushMemory,
    private val scope: CoroutineScope,
) {
    /** FCM renewed the token (`FirebaseMessagingService.onNewToken`): registered again for the account it is remembered for, while it is signed in. */
    public fun tokenChanged(): Job = TODO("not built yet")
}

/** What the region says about notifications on this device. */
public enum class PushStatus {
    /** [PushTokens.available] is `false`, or no token could be had: [StringKey.PushUnavailable], no button. */
    Unavailable,

    /** The permission is [PushPermissionState.Denied]: [StringKey.PushDenied], no button to turn on (the app does not ask again). */
    Denied,

    /** [StringKey.PushOff] with "Turn on notifications on this device" ([StringKey.PushTurnOn]). */
    Off,

    /** [StringKey.PushOn] with "Turn off notifications on this device" ([StringKey.PushTurnOff]). */
    On,
}

/**
 * The region "Notifications on this device" ([StringKey.PushTitle], with [StringKey.SettingsPushAbout]: which
 * notifications come is chosen under "Notifications").
 *
 * @property status `null` while loading.
 * @property words the sentence of [status] (see [PushStatus]).
 * @property message an alert: [StringKey.PushNotAnswered] (the system's question was closed without an answer),
 *   [StringKey.SettingsPushNotOn] (with [reason]), [StringKey.SettingsPushNotOff], [StringKey.PushNotRegistered] (on, but the
 *   server could not be told: they may not arrive; the app tries again at the next start).
 * @property reason the words of the problem after [message], when there is one.
 * @property working a turn-on or turn-off is on its way.
 */
public data class NotificationsState(
    val status: PushStatus? = null,
    val words: Text? = null,
    val message: Text? = null,
    val reason: Text? = null,
    val working: Boolean = false,
)

/**
 * The region of the settings for notifications on this device. Opening it asks the system for nothing (no question)
 * and the server for nothing but the registration again described at [PushDevice], which is part of the job of
 * [SettingsModel.start] (one request for the start of the app and the settings together: a registration of the same
 * account and token that went out in this process already is not sent again).
 *
 * - [turnOn]: unavailable: nothing (no question). Otherwise the permission: [PushPermissionState.Denied] says so;
 *   [PushPermissionState.CanAsk] shows the system's question ([PushPermission.request]) as the first thing; then the
 *   token (none: [PushStatus.Unavailable] and [StringKey.SettingsPushNotOn]), then the registration ([PushDevice]).
 *   Success: [PushStatus.On].
 * - [turnOff]: forgets the account as the one who turned them on, sends `POST /devices/remove {"deviceId"}`, deletes the
 *   token. The token is deleted also when the server cannot be told (nothing arrives any more; the server deletes a
 *   device whose token FCM calls gone). [PushStatus.Off].
 */
public class NotificationsModel internal constructor() {
    public val state: StateFlow<NotificationsState> get() = TODO("not built yet")

    public fun turnOn(): Job = TODO("not built yet")

    public fun turnOff(): Job = TODO("not built yet")
}

/**
 * Where a tapped notification leads (FR-NOTIF-02; HLD §6.3 "Notifications"): by its `type` alone, a pure function.
 * `check_in_reminder`, `streak_at_risk`, `nudge`, and any type this version does not know (also `null`) lead to
 * [Route.Home]; `duel_invitation`, `duel_started`, `duel_result` to [Route.Duels]; `league_overtaken` to
 * [Route.Leagues]; `reaction` to [Route.Feed]; `badge_earned` to [Route.Progress]. The ids a push carries (of the
 * friend, of the duel) are never shown, kept or passed on: :app hands over the `type` and nothing else
 * ([AppModel.openFromPush]).
 */
public fun routeOfPush(type: String?): Route = TODO("not built yet")
