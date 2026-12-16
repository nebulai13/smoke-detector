package org.smokedetector.app.export

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// Older builds handed the data export to the share sheet from a file in `cacheDir/export/` (FR-ACC-07). The export is
// now saved where the user picks ([ExportSaver]) and never written to a file of the app's own; what an older build left
// in that folder (it died while the share sheet was open) is removed here.

object ExportFiles {
    private const val FOLDER = "export"

    /**
     * Deletes the folder `cacheDir/export` with everything in it, if it is there (at every start of the process, at a
     * logout and at the deletion of the account). Never throws; nothing of the files is read or logged.
     */
    suspend fun removeLeftovers(context: Context) {
        withContext(Dispatchers.IO) {
            try {
                val dir = File(context.applicationContext.cacheDir, FOLDER)
                if (dir.exists()) dir.deleteRecursively()
            } catch (_: SecurityException) {
                // Nothing to be done: the next start tries again.
            }
        }
    }
}
