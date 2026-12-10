package org.smokedetector.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.smokedetector.app.storage.KeystoreTokenStore
import org.smokedetector.app.storage.PrefsAccountDeviceData
import org.smokedetector.app.storage.PrefsDeviceFlags
import org.smokedetector.app.storage.PrefsLastAccountStore
import org.smokedetector.app.storage.RoomLogbooks
import org.smokedetector.core.Services
import org.smokedetector.core.createServices
import org.smokedetector.core.logging.SyncTriggers
import org.smokedetector.core.logging.startAutoSync
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.Route
import java.io.File

/**
 * The process: one set of services, one [AppModel], the device storage, and the watches that feed them. Everything
 * here lives as long as the process, on [scope] (`SupervisorJob` + `Dispatchers.Default`): the app model is the shell
 * of every screen and must not end with an activity (a rotation, the back button).
 */
class SmokeDetectorApp : Application() {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var services: Services
        private set

    lateinit var appModel: AppModel
        private set

    private lateinit var logbooks: RoomLogbooks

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
        logbooks = RoomLogbooks(this, services::apiFor)
        val device = DeviceMemory(PrefsLastAccountStore(this), logbooks, PrefsAccountDeviceData(this, logger))
        val connectivity = ConnectivityWatch(this).also { it.start() }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    cameToFront.tryEmit(Unit)
                }
            },
        )
        appModel = AppModel(services, device, scope, connectivity.connectionBack)
        appModel.start()
        syncWhileHome(connectivity.connectionBack)
    }

    /**
     * Sends the outbox of the account on the home screen at once, when the connection comes back and when the app comes
     * to the front (`startAutoSync`, NFR-03). Only on [Route.Home]: before the onboarding the server takes no logs, and
     * signed out nothing may be sent. Stopped (by `collectLatest`) as soon as the route or the account changes.
     * WorkManager's periodic sync comes with a later part of step 10.
     */
    private fun syncWhileHome(connectionBack: Flow<Unit>) {
        val triggers = object : SyncTriggers {
            override val connectionBack: Flow<Unit> = connectionBack
            override val cameToFront: Flow<Unit> = this@SmokeDetectorApp.cameToFront.asSharedFlow()
        }
        scope.launch {
            combine(appModel.route, appModel.account) { route, account -> if (route == Route.Home) account?.id else null }
                .distinctUntilChanged()
                .collectLatest { userId ->
                    if (userId == null) return@collectLatest
                    // A logbook that cannot be opened now is tried again at the next visit of the home screen.
                    val logbook = runCatching { logbooks.logbookFor(userId) }.getOrNull() ?: return@collectLatest
                    coroutineScope {
                        startAutoSync(this, triggers, { logbook.sync() })
                        awaitCancellation()
                    }
                }
        }
    }
}
