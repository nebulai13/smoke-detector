package org.smokedetector.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.smokedetector.app.SmokeDetectorApp
import org.smokedetector.screens.BackgroundSyncResult
import org.smokedetector.screens.syncInBackground
import java.util.concurrent.TimeUnit

// Sending the waiting logs while the app is closed (FR-LOG-02, NFR-03; HLD §5.1): WorkManager runs [BackgroundSyncWorker]
// once there is a connection, and again later while logs still wait. What may be sent, and with whose token, is
// :screens' `syncInBackground`; this file only schedules it.

/**
 * Runs `syncInBackground` with the process's services, the remembered account and the logbooks (the process's
 * [SmokeDetectorApp], whose `onCreate` has run before any worker). [BackgroundSyncResult.Done] is `Result.success()`,
 * [BackgroundSyncResult.Retry] is `Result.retry()` (WorkManager waits with an exponential backoff, and the network
 * constraint again). It shows nothing (no notification: it is not expedited and not a foreground service) and logs
 * nothing; `syncInBackground` throws only for cancellation, which WorkManager handles.
 */
class BackgroundSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as SmokeDetectorApp

        return when (syncInBackground(app.services, app.lastAccount, app.logbooks)) {
            BackgroundSyncResult.Done -> Result.success()
            BackgroundSyncResult.Retry -> Result.retry()
        }
    }
}

/**
 * Schedules and cancels the background sync. One unique piece of work ([WORK_NAME]), a one-time request with a
 * `NetworkType.CONNECTED` constraint and an exponential backoff from 30 seconds (WorkManager's minimum is 10 s; its
 * maximum wait is 5 hours). No data goes with the request: the worker reads the remembered account itself.
 *
 * **KEEP:** a request that is already enqueued (waiting for the network or for its backoff) or running is left as it
 * is. A run sends everything the account has waiting, also what was logged after it was enqueued, and answers "retry"
 * while something still waits; REPLACE would cancel a run in the middle of a sync and start the backoff over each time a
 * log is left waiting.
 */
object BackgroundSyncSchedule {
    private const val WORK_NAME = "org.smokedetector.app.background-sync"

    /** Logs are left waiting: send them once there is a connection, also when the app is closed by then. */
    fun logsWaiting(context: Context) {
        val request = OneTimeWorkRequestBuilder<BackgroundSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** A logout or the deletion of the account: nothing of that account is sent in the background any more. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
