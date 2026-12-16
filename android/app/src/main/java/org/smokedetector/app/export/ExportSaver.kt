package org.smokedetector.app.export

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.ActivityResultLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.smokedetector.screens.DataExportModel
import org.smokedetector.screens.ExportFile
import java.io.IOException
import java.lang.ref.WeakReference

/**
 * The data export saved where the user picks (FR-ACC-07, NFR-03: the app keeps no copy of it): the system's "save as"
 * picker (`ACTION_CREATE_DOCUMENT` through `ActivityResultContracts.CreateDocument("application/json")`, the suggested
 * name [ExportFile.fileName]) and the bytes written to the document the user chose. No file of the app's own, no
 * `FileProvider`, no other app gets a grant.
 *
 * One per process. The activity registers the picker's launcher in `onCreate` and [attach]es it (like the notification
 * permission), so the answer reaches the activity that is shown also after a rotation; the settings call [save] with
 * their [DataExportModel]. The model keeps the export ready until it hears [DataExportModel.handedOver] or
 * [DataExportModel.handOverFailed]; the export is read from the model only when the picker answers ([chosen]), so an
 * export the model dropped meanwhile (the screen was left) is not written.
 *
 * - A document was chosen: the bytes are written to `openOutputStream(uri, "w")` on [scope] in `Dispatchers.IO`, then
 *   `handedOver()`. A write that fails: `handOverFailed()` (the model keeps the export, the button saves it again), and
 *   the document the picker made is deleted if the provider allows it (it may hold a part of the data).
 * - The picker was cancelled (no URI), or no app can show it: `handOverFailed()`.
 * - Nothing waits for the answer any more (the process was restarted behind the picker, or the model dropped the
 *   export): the empty document the picker made is deleted if the provider allows it.
 *
 * Nothing of the bytes or the URI is logged.
 */
class ExportSaver(private val context: Context, private val scope: CoroutineScope) {
    // Main thread only (the activity's callbacks and the composable's calls).
    private var activity: WeakReference<Activity>? = null
    private var launcher: ActivityResultLauncher<String>? = null

    /** The model whose export the picker is open for; taken when the picker answers. */
    private var waiting: DataExportModel? = null

    /** The last export the picker was opened for (by identity): a recomposition does not open it a second time. */
    private var askedFor: WeakReference<ExportFile>? = null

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

    /**
     * [export] of [model] is ready and was not offered yet: the picker opens (once per export; a rotation or coming
     * back to the screen does not open it again). Main thread.
     */
    fun offer(model: DataExportModel, export: ExportFile) {
        if (askedFor?.get() === export) return
        save(model, export)
    }

    /** Opens the picker for [export] of [model] (the button, when the export is ready again after a failure). */
    fun save(model: DataExportModel, export: ExportFile) {
        askedFor = WeakReference(export)
        val ask = launcher
        if (ask == null) {
            model.handOverFailed()
            return
        }
        waiting = model
        try {
            ask.launch(export.fileName)
        } catch (_: ActivityNotFoundException) {
            // No app can show the picker (a device without a documents UI).
            waiting = null
            model.handOverFailed()
        } catch (_: IllegalStateException) {
            // The launcher is not registered (any more).
            waiting = null
            model.handOverFailed()
        }
    }

    /** The picker's answer: the document chosen, or `null` when it was cancelled. Main thread. */
    fun chosen(uri: Uri?) {
        val model = waiting
        waiting = null
        if (model == null) {
            if (uri != null) scope.launch { withContext(Dispatchers.IO) { deleteQuietly(uri) } }
            return
        }
        if (uri == null) {
            model.handOverFailed()
            return
        }
        val export = model.state.value.export
        if (export == null) {
            scope.launch { withContext(Dispatchers.IO) { deleteQuietly(uri) } }
            return
        }
        scope.launch {
            val written = withContext(Dispatchers.IO) { write(uri, export.bytes) }
            if (written) model.handedOver() else model.handOverFailed()
        }
    }

    /** Writes [bytes] to [uri]; `false` (and the document deleted, if allowed) when it cannot be written. */
    private fun write(uri: Uri, bytes: ByteArray): Boolean {
        try {
            val out = context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("No stream.")
            out.use { it.write(bytes) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // IOException, FileNotFoundException, SecurityException (the grant is gone), a provider's own exception.
            deleteQuietly(uri)
            return false
        }
    }

    private fun deleteQuietly(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The provider does not allow it, or the document is gone already.
        }
    }
}
