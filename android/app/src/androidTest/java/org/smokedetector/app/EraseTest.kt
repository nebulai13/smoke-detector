package org.smokedetector.app

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What a deleted account leaves on the device: no file that names it, wherever Room or SQLite put one. */
class EraseTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SmokeDetectorApp

    private fun naming(id: String): List<String> =
        app.dataDir.walkTopDown().filter { id in it.name }.map { it.relativeTo(app.dataDir).path }.sorted().toList()

    @Test
    fun FR_ACC_08_NFR_06_an_erased_logbook_leaves_no_file_and_the_other_accounts_stays() = runBlocking {
        val gone = "00000000-0000-7000-8000-000000000001"
        val stays = "00000000-0000-7000-8000-000000000002"
        for (id in listOf(gone, stays)) assertEquals(0, app.logbooks.logbookFor(id).pending())
        assertTrue("the logbook has files", naming(gone).isNotEmpty())
        val others = naming(stays)

        app.logbooks.erase(gone)

        assertEquals(emptyList<String>(), naming(gone))
        assertTrue("the other account's files are untouched", naming(stays).containsAll(others.filter { "databases" in it }))
    }
}
