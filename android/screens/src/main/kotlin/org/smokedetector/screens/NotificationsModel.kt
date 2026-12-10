package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import org.smokedetector.core.session.SessionStatus
import java.util.UUID

// Slice 4: notifications on this device (SRS FR-NOTIF-01 to FR-NOTIF-03, NFR-03, LEG-03; HLD §4.15, §6.2
// "Notifications in this browser", which this follows for a phone; the web's `core/push/webPush.ts` and
// `screens/settings/PushSection.tsx`).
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
 * - **A session that ends by itself** (a refused renewal, `Session.end()`): [AppModel] asks [sessionEnded]; the token is
 *   deleted and the account forgotten at once, without a request.
 */
public class PushDevice(
    private val services: Services,
    private val permission: PushPermission,
    private val tokens: PushTokens,
    private val memory: PushMemory,
    private val scope: CoroutineScope,
) {
    // How it keeps its state across the app, the settings and FCM at once:
    // - [epoch] is raised (under [lock], never across a suspension) by everything that ends notifications here: a
    //   logout, a turn-off, a deletion, the end of another account's registration, a permission taken back. A
    //   registration reads it when it begins and looks again after every suspension (the token, the device id, the
    //   owner written, the answer): when it changed, or the session is no longer the account that asked, it stops, and
    //   one that went out meanwhile is removed again. So nothing that waits can register after a logout.
    // - Registrations take turns on [registering] (a Mutex): the start of the app and the settings never send two at
    //   once, and [registered] (the account and token that went out in this process) lets the second one see that
    //   nothing is left to do. What ends notifications never waits for that Mutex: a logout is not held up by a
    //   registration that waits for its token.
    // - [PushMemory], [PushTokens], [PushPermission] and the server are called outside [lock] only.
    private val lock = Any()
    private val registering = Mutex()
    private val own = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + CoroutineExceptionHandler { _, error -> ScreensLog.caught("PushDevice", error) })

    // Guarded by `lock`.
    private var epoch = 0L
    private var registered: Pair<String, String>? = null

    /** FCM renewed the token (`FirebaseMessagingService.onNewToken`): registered again for the account it is remembered for, while it is signed in. */
    public fun tokenChanged(): Job = own.launch {
        if (!tokens.available()) return@launch
        val owner = ownerOrNull() ?: return@launch
        if (!signedInAs(owner) || permission.state() != PushPermissionState.Granted) return@launch
        register(owner, fresh = false)
    }

    // --- for the app and the settings (internal) ---

    /** What happened to a registration. */
    internal sealed interface Outcome {
        data object Registered : Outcome

        /** No token could be had: nothing was asked of the server, nothing remembered. */
        data object NoToken : Outcome

        /** A logout, a turn-off or a deletion came first, or the session is somebody else's now: nothing is left. */
        data object Overtaken : Outcome

        class Failed(val error: Throwable) : Outcome
    }

    internal fun available(): Boolean = tokens.available()

    internal fun permissionState(): PushPermissionState = permission.state()

    internal suspend fun requestPermission(): PushPermissionState = permission.request()

    internal suspend fun ownerOrNull(): String? = try {
        memory.owner()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * An account is loaded (the start of the app, a login, the settings): another account's registration is ended (the
     * token deleted, nobody remembered; no request, no question); the own one is registered again (once per account and
     * token in this process), or removed when the permission was taken back. A device remembered for nobody is left
     * alone. [Outcome.Failed] when the own registration could not be sent again (it stays; the next start tries again).
     */
    internal suspend fun accountLoaded(userId: String): Outcome? {
        val owner = ownerOrNull() ?: return null
        if (owner != userId) {
            raise()
            withContext(NonCancellable) {
                deleteToken()
                forget(owner)
            }
            return null
        }
        if (!tokens.available()) return null
        return when (permission.state()) {
            PushPermissionState.Granted -> register(userId, fresh = false)
            PushPermissionState.Denied -> {
                removeDevice(userId)
                null
            }
            // Not granted now, but the system can ask: nothing is asked here (the button only); left as it is.
            PushPermissionState.CanAsk -> null
        }
    }

    /**
     * Registers this device for [userId]: the token, the device id (made once), the owner remembered, then
     * `POST /devices`. [fresh]: turned on by the user now (a failure forgets the owner and deletes the token: no
     * registration is left that the server knows nothing of); otherwise a registration again (one that went out in this
     * process for the same account and token is not sent again, and a failure keeps it as it was).
     */
    internal suspend fun register(userId: String, fresh: Boolean): Outcome = registering.withLock {
        val began = synchronized(lock) { epoch }
        fun overtaken() = synchronized(lock) { epoch != began } || !signedInAs(userId)

        val token = try {
            tokens.token()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withLock Outcome.NoToken
        if (overtaken()) return@withLock Outcome.Overtaken
        if (!fresh && synchronized(lock) { registered == (userId to token) }) return@withLock Outcome.Registered
        val deviceId = try {
            memory.deviceId() ?: UUID.randomUUID().toString().also { memory.setDeviceId(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock Outcome.Failed(e)
        }
        if (overtaken()) return@withLock Outcome.Overtaken
        // Whose choice it is, before the request leaves.
        try {
            memory.setOwner(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock Outcome.Failed(e)
        }
        if (overtaken()) {
            // What overtook it may have read the owner before it was written: not left behind.
            withContext(NonCancellable) { forget(userId) }
            return@withLock Outcome.Overtaken
        }
        val body = buildJsonObject {
            put("deviceId", deviceId)
            put("platform", "android")
            put("token", token)
        }
        val failure = try {
            services.apiFor(userId).post("/devices", body)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        withContext(NonCancellable) {
            when {
                overtaken() -> {
                    // A registration that went out meanwhile is removed again (best effort: the session may be gone).
                    if (failure == null) send(userId, "/devices/remove", deviceId)
                    deleteToken()
                    forget(userId)
                    Outcome.Overtaken
                }
                failure == null -> {
                    synchronized(lock) { registered = userId to token }
                    Outcome.Registered
                }
                fresh -> {
                    forget(userId)
                    deleteToken()
                    Outcome.Failed(failure)
                }
                else -> Outcome.Failed(failure)
            }
        }
    }

    /**
     * Turned off by the user: nobody remembered, `POST /devices/remove`, the token deleted (also when the server cannot
     * be told). The failure of the request, `null` when it went through.
     */
    internal suspend fun turnOff(userId: String): Throwable? {
        raise()

        return withContext(NonCancellable) {
            val deviceId = deviceIdOrNull()
            forget(userId)
            val failure = if (deviceId == null) null else send(userId, "/devices/remove", deviceId)
            deleteToken()
            failure
        }
    }

    /** [userId] logs out: when this device is remembered for it, `POST /devices/remove` first, then the token deleted. Never throws. */
    internal suspend fun loggingOut(userId: String) {
        raise()
        if (ownerOrNull() != userId) return
        removeDevice(userId)
    }

    /** [userId] was deleted: the server deleted its devices with it; the token is deleted and the account forgotten, without a request. */
    internal suspend fun accountDeleted(userId: String) {
        raise()
        if (ownerOrNull() != userId) return
        withContext(NonCancellable) {
            deleteToken()
            forget(userId)
        }
    }

    /**
     * The session of [userId] ended by itself (a refused renewal, `Session.end()` from elsewhere): when this device is
     * remembered for it, the token is deleted and the account forgotten, without a request (the session is gone; the
     * server deletes the device when FCM calls the token gone). Nothing when the session is that account's again by now
     * (a new login came first: its registration is not overtaken). Never throws.
     */
    internal suspend fun sessionEnded(userId: String) {
        if (signedInAs(userId)) return
        raise()
        if (ownerOrNull() != userId) return
        withContext(NonCancellable) {
            deleteToken()
            forget(userId)
        }
    }

    // --- inside ---

    /** Overtakes every registration that is underway. */
    private fun raise() = synchronized(lock) {
        epoch += 1
        registered = null
    }

    private suspend fun removeDevice(userId: String) {
        raise()
        withContext(NonCancellable) {
            val deviceId = deviceIdOrNull()
            if (deviceId != null) send(userId, "/devices/remove", deviceId)
            deleteToken()
            forget(userId)
        }
    }

    private fun signedInAs(userId: String): Boolean =
        services.session.status() == SessionStatus.SignedIn && services.session.userId() == userId

    /** `{"deviceId": …}` to [path] with [userId]'s API; its failure, `null` when it went through. */
    private suspend fun send(userId: String, path: String, deviceId: String): Throwable? = try {
        services.apiFor(userId).post(path, buildJsonObject { put("deviceId", deviceId) })
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }

    private suspend fun deviceIdOrNull(): String? = try {
        memory.deviceId()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun deleteToken() {
        try {
            tokens.delete()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** Nobody is remembered any more, when it is still [userId] (a later choice of somebody else is not undone). */
    private suspend fun forget(userId: String) {
        try {
            if (memory.owner() == userId) memory.setOwner(null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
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
public class NotificationsModel internal constructor(
    private val push: PushDevice?,
    private val me: Me,
    scope: CoroutineScope,
) {
    // Its state under [lock]; the device and the server are asked outside it. One turn-on or turn-off at a time
    // ([NotificationsState.working]). The work runs in [own], a child job of the settings' scope that [close] cancels;
    // what the device must not be left halfway in (a turn-off, a failed registration) is the [PushDevice]'s, which
    // finishes it whatever happens to this region.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val own = CoroutineScope(scope.coroutineContext + job + CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("NotificationsModel", error)
        unexpected()
    })
    private var alive = true

    private val _state = MutableStateFlow(NotificationsState())

    public val state: StateFlow<NotificationsState> = _state.asStateFlow()

    /**
     * Turn on: unavailable, nothing. Otherwise the permission ([PushPermissionState.Denied] says so; the system's question
     * when it can ask, as the first thing), then the token and the registration.
     */
    public fun turnOn(): Job {
        val device = push ?: return doneJob()
        if (!begin()) return doneJob()

        return own.launch {
            if (!device.available()) {
                finish(PushStatus.Unavailable)
                return@launch
            }
            val permission = when (device.permissionState()) {
                PushPermissionState.CanAsk -> device.requestPermission()
                else -> device.permissionState()
            }
            when (permission) {
                PushPermissionState.Denied -> finish(PushStatus.Denied)
                // The question was closed without an answer: nothing is on, the button stays.
                PushPermissionState.CanAsk -> finish(PushStatus.Off, words(StringKey.PushNotAnswered))
                PushPermissionState.Granted -> when (val outcome = device.register(me.id, fresh = true)) {
                    PushDevice.Outcome.Registered -> finish(PushStatus.On)
                    PushDevice.Outcome.NoToken -> finish(PushStatus.Unavailable, words(StringKey.SettingsPushNotOn))
                    PushDevice.Outcome.Overtaken -> finish(PushStatus.Off)
                    is PushDevice.Outcome.Failed -> finish(PushStatus.Off, words(StringKey.SettingsPushNotOn), reasonOf(outcome.error))
                }
            }
        }
    }

    /** Turn off: nobody remembered, the device removed from the server, the token deleted (also when the server cannot be told). */
    public fun turnOff(): Job {
        val device = push ?: return doneJob()
        if (!begin()) return doneJob()

        return own.launch {
            val failure = device.turnOff(me.id)
            if (failure == null) finish(PushStatus.Off) else finish(PushStatus.Off, words(StringKey.SettingsPushNotOff), reasonOf(failure))
        }
    }

    /**
     * What the region says when the settings open: asks the system nothing; the own registration again ([PushDevice],
     * one request for the start of the app and the settings together).
     */
    internal suspend fun load() {
        val device = push
        if (device == null || !device.available()) {
            show(PushStatus.Unavailable)
            return
        }
        val outcome = device.accountLoaded(me.id)
        val status = when {
            device.permissionState() == PushPermissionState.Denied -> PushStatus.Denied
            device.ownerOrNull() == me.id -> PushStatus.On
            else -> PushStatus.Off
        }
        // On, but the server could not be told: they may not arrive (the next start tries again).
        val notRegistered = status == PushStatus.On && outcome is PushDevice.Outcome.Failed
        show(status, if (notRegistered) words(StringKey.PushNotRegistered) else null, (outcome as? PushDevice.Outcome.Failed)?.error?.takeIf { notRegistered }?.let(::reasonOf))
    }

    internal fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }

    private fun begin(): Boolean = synchronized(lock) {
        if (!alive || _state.value.working) return false
        _state.value = _state.value.copy(working = true, message = null, reason = null)
        true
    }

    private fun finish(status: PushStatus, message: Text? = null, reason: Text? = null) = show(status, message, reason)

    private fun show(status: PushStatus, message: Text? = null, reason: Text? = null) = synchronized(lock) {
        if (!alive) return@synchronized
        _state.value = NotificationsState(status = status, words = words(wordsOf(status)), message = message, reason = reason, working = false)
    }

    private fun unexpected() = synchronized(lock) {
        if (!alive) return@synchronized
        _state.value = _state.value.copy(working = false, message = words(StringKey.ProblemUnexpected))
    }

    private companion object {
        fun wordsOf(status: PushStatus): StringKey = when (status) {
            PushStatus.Unavailable -> StringKey.PushUnavailable
            PushStatus.Denied -> StringKey.PushDenied
            PushStatus.Off -> StringKey.PushOff
            PushStatus.On -> StringKey.PushOn
        }

        fun reasonOf(error: Throwable): Text = explain(error).message ?: words(StringKey.ProblemUnexpected)
    }
}

/**
 * Where a tapped notification leads (FR-NOTIF-02; HLD §6.3 "Notifications"): by its `type` alone, a pure function.
 * `check_in_reminder`, `streak_at_risk`, `nudge`, and any type this version does not know (also `null`) lead to
 * [Route.Home]; `duel_invitation`, `duel_started`, `duel_result` to [Route.Duels]; `league_overtaken` to
 * [Route.Leagues]; `reaction` to [Route.Feed]; `badge_earned` to [Route.Progress]. The ids a push carries (of the
 * friend, of the duel) are never shown, kept or passed on: :app hands over the `type` and nothing else
 * ([AppModel.openFromPush]).
 */
public fun routeOfPush(type: String?): Route = when (type) {
    "duel_invitation", "duel_started", "duel_result" -> Route.Duels
    "league_overtaken" -> Route.Leagues
    "reaction" -> Route.Feed
    "badge_earned" -> Route.Progress
    // `check_in_reminder`, `streak_at_risk`, `nudge`, and anything this version does not know.
    else -> Route.Home
}
