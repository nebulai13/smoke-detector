package org.smokedetector.app.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.smokedetector.screens.ExportFile
import java.io.File
import java.io.IOException

// The data export handed to the share sheet (FR-ACC-07, NFR-03: the export is never kept on the device). The bytes are
// written to ONE file in `cacheDir/export/` (the only folder the FileProvider serves, see res/xml/export_paths.xml),
// its `content://` URI goes to the share sheet with a read grant for that one intent, and the folder is emptied when
// the share sheet comes back and at every start of the process (in case the app died while the sheet was open).
// Nothing of the bytes is logged.

object ExportFiles {
    /** The FileProvider's authority (declared in the manifest with `exported="false"`, `grantUriPermissions="true"`). */
    private const val AUTHORITY_SUFFIX = ".export"
    private const val FOLDER = "export"

    private fun folder(context: Context): File = File(context.applicationContext.cacheDir, FOLDER)

    /**
     * Writes [export] as the only file of the folder (anything left there before is removed first) and answers the
     * intent of the share sheet: `ACTION_SEND` of [ExportFile.mimeType] with the file's URI as `EXTRA_STREAM` and as the
     * intent's `ClipData`, `FLAG_GRANT_READ_URI_PERMISSION` on it and on the chooser around it (the app that is chosen
     * may read this one URI while its activity lives; nothing may write it). Throws [IOException] when the file cannot
     * be written (the cache is full); then nothing is left in the folder.
     */
    suspend fun shareIntent(context: Context, export: ExportFile, title: String): Intent {
        val file = withContext(Dispatchers.IO) {
            val dir = folder(context)
            clean(dir)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("The export folder cannot be made.")
            // The name is the model's fixed one; only its last part is used, so nothing can leave the folder.
            val target = File(dir, File(export.fileName).name)
            try {
                target.writeBytes(export.bytes)
            } catch (e: IOException) {
                clean(dir)
                throw e
            }
            target
        }
        val uri: Uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = export.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(export.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Empties the export folder (the share sheet came back, or the process starts). Never throws. */
    suspend fun clean(context: Context) {
        withContext(Dispatchers.IO) { clean(folder(context)) }
    }

    private fun clean(dir: File) {
        try {
            dir.listFiles()?.forEach { it.delete() }
        } catch (_: SecurityException) {
            // Nothing to be done: the next start tries again.
        }
    }
}
