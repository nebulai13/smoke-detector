package org.smokedetector.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.smokedetector.app.storage.KeystoreTokenStore
import org.smokedetector.app.storage.PrefsAccountDeviceData
import org.smokedetector.app.storage.PrefsDeviceFlags
import org.smokedetector.app.storage.PrefsLastAccountStore
import org.smokedetector.app.storage.PrefsLastProductStore
import org.smokedetector.app.storage.RoomLogbooks
import org.smokedetector.core.Services
import org.smokedetector.core.createServices
import org.smokedetector.core.logging.SyncTriggers
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.LastProductStore
import java.io.File

/**
 * The process: one set of services, one [AppModel], the device storage, and the watches that feed them. Everything
 * here lives as long as the process, on [scope] (`SupervisorJob` + `Dispatchers.Default`): the app model is the shell
 * of every screen and must not end with an activity (a rotation, the back button).
 *
 * Sending the outbox is the dashboard's ([org.smokedetector.screens.DashboardModel] starts the core's auto sync on
 * [triggers] while it is shown); the process only feeds the triggers. WorkManager's periodic sync comes later.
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

    private val cameToFront = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun onCreate() {
        super.onCreate()
        // Diagnostics only in a debug build; the core never hands a token or a password to the logger.
        val logger = if (BuildConfig.DEBUG) CoreLogger { android.util.Log.i("SmokeDetector", it) } else CoreLogger.NONE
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
        val device = DeviceMemory(PrefsLastAccountStore(this), logbooks, accountData)
        val connectivity = ConnectivityWatch(this).also { it.start() }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    cameToFront.tryEmit(Unit)
                }
            },
        )
        triggers = object : SyncTriggers {
            override val connectionBack: Flow<Unit> = connectivity.connectionBack
            override val cameToFront: Flow<Unit> = this@SmokeDetectorApp.cameToFront.asSharedFlow()
        }
        appModel = AppModel(services, device, scope, connectivity.connectionBack)
        appModel.start()
    }
}
