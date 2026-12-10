package org.smokedetector.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.smokedetector.app.export.ExportFiles
import org.smokedetector.app.export.ExportSaver
import org.smokedetector.app.push.AndroidPushPermission
import org.smokedetector.app.push.NoPushTokens
import org.smokedetector.app.storage.KeystoreTokenStore
import org.smokedetector.app.storage.PrefsAccountDeviceData
import org.smokedetector.app.storage.PrefsDeviceFlags
import org.smokedetector.app.storage.PrefsLastAccountStore
import org.smokedetector.app.storage.PrefsLastProductStore
import org.smokedetector.app.storage.PrefsPushMemory
import org.smokedetector.app.storage.PrefsShownBadgesStore
import org.smokedetector.app.storage.RoomLogbooks
import org.smokedetector.app.sync.BackgroundSyncSchedule
import org.smokedetector.core.Services
import org.smokedetector.core.createServices
import org.smokedetector.core.logging.SyncTriggers
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.LastAccountStore
import org.smokedetector.screens.LastProductStore
import org.smokedetector.screens.PushDevice
import org.smokedetector.screens.ScreensLog
import org.smokedetector.screens.ShownBadgesStore
import java.io.File

/**
 * The process: one set of services, one [AppModel], the device storage, and the watches that feed them. Everything
 * here lives as long as the process, on [scope] (`SupervisorJob` + `Dispatchers.Default`): the app model is the shell
 * of every screen and must not end with an activity (a rotation, the back button).
 *
 * Sending the outbox is the dashboard's ([org.smokedetector.screens.DashboardModel] starts the core's auto sync on
 * [triggers] while it is shown); the process only feeds the triggers. While the app is closed, WorkManager sends what
 * waits ([BackgroundSyncSchedule]): scheduled when the app goes to the background with logs of the remembered account
 * waiting (and by the dashboard when a sync of its visit ends with logs left waiting), cancelled when the account is
 * gone (a logout, an ended session, the deletion of the account).
 *
 * The data export is saved through the system's "save as" picker ([exportSaver]); the folder `cacheDir/export` that
 * older builds shared it from is deleted at every start and whenever the account goes (a logout, an ended session, the
 * deletion of the account).
 */
class SmokeDetectorApp : Application() {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var services: Services
        private set

    lateinit var appModel: AppModel
        private set

    /** The connection coming back and the app coming to the front, for the dashboard. */
    lateinit var triggers: SyncTriggers
        private set

    /** The product each account logged last on this device. */
    lateinit var lastProduct: LastProductStore
        private set

    /** The logbook of each account (one store per account and process); "More" asks it before a logout. */
    lateinit var logbooks: RoomLogbooks
        private set

    /** The account last signed in (for the background sync). */
    lateinit var lastAccount: LastAccountStore
        private set

    /** The badges this device showed to each account (the progress screen). */
    lateinit var shownBadges: ShownBadgesStore
        private set

    /** The system's permission for notifications; the activity attaches its launcher to it. */
    lateinit var pushPermission: AndroidPushPermission
        private set

    /** The data export's "save as" picker; the activity attaches its launcher to it. */
    lateinit var exportSaver: ExportSaver
        private set

    private val cameToFront = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun onCreate() {
        super.onCreate()
        // Diagnostics only in a debug build; the core never hands a token or a password to the logger.
        val logger = if (BuildConfig.DEBUG) CoreLogger { android.util.Log.i("SmokeDetector", it) } else CoreLogger.NONE
        // The screen models report what they caught (the class name only) to the same logger, set once, before any
        // model exists.
        ScreensLog.logger = logger
        services = createServices(
            BuildConfig.API_BASE_URL,
            KeystoreTokenStore(File(noBackupFilesDir, "refresh-token"), logger),
            PrefsDeviceFlags(this),
            logger = logger,
        )
        val logbooks = RoomLogbooks(this, services::apiFor, logger).also { logbooks = it }
        val accountNotes = PrefsAccountDeviceData(this, logger)
        // At a logout: the per-account notes (the product logged last among them), then the logbook's file compacted,
        // so that the logs deleted by the logout do not linger in its free pages.
        val accountData = AccountDeviceData { userId ->
            accountNotes.forget(userId)
            logbooks.compact(userId)
        }
        lastProduct = PrefsLastProductStore(this)
        shownBadges = PrefsShownBadgesStore(this)
        lastAccount = PrefsLastAccountStore(this)
        val device = DeviceMemory(lastAccount, logbooks, accountData)
        exportSaver = ExportSaver(this, scope)
        scope.launch { ExportFiles.removeLeftovers(this@SmokeDetectorApp) }
        val connectivity = ConnectivityWatch(this).also { it.start() }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    cameToFront.tryEmit(Unit)
                }

                override fun onStop(owner: LifecycleOwner) {
                    scope.launch { scheduleIfLogsWait() }
                }
            },
        )
        triggers = object : SyncTriggers {
            override val connectionBack: Flow<Unit> = connectivity.connectionBack
            override val cameToFront: Flow<Unit> = this@SmokeDetectorApp.cameToFront.asSharedFlow()
        }
        appModel = AppModel(services, device, scope, connectivity.connectionBack)
        pushPermission = AndroidPushPermission(this)
        // Notifications on this device: one per process, given to the app model before it starts. Without a Firebase
        // project there is no token (NoPushTokens), and the settings say so.
        appModel.usePush(PushDevice(services, pushPermission, NoPushTokens, PrefsPushMemory(this), scope))
        cleanUpWhenAccountGoes()
        appModel.start()
    }

    /**
     * The app went to the background: when the remembered account has logs waiting, the background sync is scheduled
     * (it sends them once there is a connection, also after the app was closed). Asks only the logbook of that account;
     * a logbook that cannot be opened (or was erased) schedules nothing.
     */
    private suspend fun scheduleIfLogsWait() {
        try {
            val userId = lastAccount.read() ?: return
            if (logbooks.logbookFor(userId).pending() > 0) BackgroundSyncSchedule.logsWaiting(this)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Nothing to schedule that could be known.
        }
    }

    /**
     * An account that was loaded is gone (a logout, an ended session, the deletion of the account): the background sync
     * is cancelled, and a leftover export folder of an older build is deleted. The sync would send nothing for another
     * account anyway (`syncInBackground` checks the session), but nothing of the account that left should stay
     * scheduled or on the device.
     */
    private fun cleanUpWhenAccountGoes() {
        scope.launch {
            var before: String? = null
            appModel.account.collect { me ->
                if (before != null && me == null) {
                    BackgroundSyncSchedule.cancel(this@SmokeDetectorApp)
                    launch { ExportFiles.removeLeftovers(this@SmokeDetectorApp) }
                }
                before = me?.id
            }
        }
    }
}
