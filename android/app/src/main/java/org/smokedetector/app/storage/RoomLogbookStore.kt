package org.smokedetector.app.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.smokedetector.core.api.Api
import org.smokedetector.core.logging.Log
import org.smokedetector.core.logging.LogItem
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.LogbookStore
import org.smokedetector.core.logging.LogbookTransaction
import org.smokedetector.core.logging.OutboxRecord
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.logging.RejectReason
import org.smokedetector.core.logging.Rejected
import org.smokedetector.core.logging.RejectedDeletion
import org.smokedetector.core.logging.RejectedLog
import org.smokedetector.core.logging.createLogbook
import org.smokedetector.core.logging.logbookStoreName
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.screens.Logbooks
import java.io.File
import java.io.IOException
import java.time.Instant

// The logbook of one account on the device (FR-LOG-02, NFR-03; HLD §6.4): Room, one database per account, named
// `logbookStoreName(userId)`. It keeps the promises of LogbookStore:
// - a transaction is all or nothing (Room's `withTransaction` rolls back when the block throws), and the transactions of
//   one store run one at a time (a Mutex in front of Room's own serialising of writers, so that reads are in it too);
// - the seq never goes back, also not after `clear` (the last seq given is kept in the table `meta`, which `clear` does
//   not empty);
// - the epoch is raised by `clear` in the same transaction and never reset (also in `meta`);
// - one `syncLock` per store object, and one store object per account and process (RoomLogbooks keeps them).
// The database lives in the app's `databases/` directory: never in a backup (`allowBackup="false"`). It is NOT encrypted:
// the logs (health data) are protected by the app's sandbox only. Deleted rows are overwritten with zeros
// (`PRAGMA secure_delete = ON` on the connection that writes), and at a logout the file is compacted (`VACUUM`, then the
// write-ahead log emptied), so that the deleted rows do not linger in free pages or in the log.

@Entity(tableName = "outbox", indices = [Index(value = ["id"], unique = true)])
internal data class OutboxRow(@PrimaryKey val seq: Long, val id: String, val item: String)

@Entity(tableName = "sent")
internal data class SentRow(@PrimaryKey val id: String)

/** A refused item: a log (with its members) or a deletion. [position] keeps the order in which they were refused. */
@Entity(tableName = "rejections")
internal data class RejectionRow(
    @PrimaryKey val id: String,
    val position: Long,
    val reason: String,
    val smokedAt: String?,
    val productType: String?,
    val count: Int?,
)

/** One row ([slot] 0): the last seq given and the epoch. Never emptied. */
@Entity(tableName = "meta")
internal data class MetaRow(@PrimaryKey val slot: Int = 0, val lastSeq: Long, val epoch: Long)

@Dao
internal interface LogbookDao {
    @Query("SELECT * FROM outbox WHERE seq > :after AND seq <= :upTo ORDER BY seq LIMIT :limit")
    suspend fun outbox(after: Long, upTo: Long, limit: Int): List<OutboxRow>

    @Query("SELECT MAX(seq) FROM outbox")
    suspend fun lastSeq(): Long?

    @Query("SELECT * FROM outbox WHERE id = :id")
    suspend fun pendingFor(id: String): OutboxRow?

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteFromOutboxById(id: String)

    @Insert
    suspend fun insertOutbox(row: OutboxRow)

    @Query("DELETE FROM outbox WHERE seq = :seq")
    suspend fun deleteFromOutbox(seq: Long)

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun outboxSize(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markSent(row: SentRow)

    @Query("SELECT COUNT(*) FROM sent WHERE id = :id")
    suspend fun sentCount(id: String): Int

    @Upsert
    suspend fun putRejection(row: RejectionRow)

    @Query("SELECT * FROM rejections ORDER BY position")
    suspend fun rejections(): List<RejectionRow>

    @Query("SELECT position FROM rejections WHERE id = :id")
    suspend fun rejectionPosition(id: String): Long?

    @Query("SELECT COALESCE(MAX(position), 0) FROM rejections")
    suspend fun lastPosition(): Long

    @Query("DELETE FROM rejections WHERE id = :id")
    suspend fun deleteRejection(id: String)

    @Query("SELECT * FROM meta WHERE slot = 0")
    suspend fun meta(): MetaRow?

    @Upsert
    suspend fun putMeta(row: MetaRow)

    @Query("DELETE FROM outbox")
    suspend fun clearOutbox()

    @Query("DELETE FROM sent")
    suspend fun clearSent()

    @Query("DELETE FROM rejections")
    suspend fun clearRejections()
}

// The schema is exported to app/schemas (committed), so that a later version can be migrated and the migration tested.
// There is no destructive fallback: a version without its migration fails to open instead of losing logs.
@Database(entities = [OutboxRow::class, SentRow::class, RejectionRow::class, MetaRow::class], version = 1, exportSchema = true)
internal abstract class LogbookDatabase : RoomDatabase() {
    abstract fun dao(): LogbookDao
}

/** A [LogbookStore] over the Room database of one account. */
internal class RoomLogbookStore(private val database: LogbookDatabase) : LogbookStore {
    override val syncLock: Mutex = Mutex()
    private val oneAtATime = Mutex()

    override suspend fun <T> transaction(block: suspend LogbookTransaction.() -> T): T = oneAtATime.withLock {
        database.withTransaction { RoomTransaction(database.dao()).block() }
    }

    /**
     * Rewrites the database file without its free pages (`VACUUM`), then empties the write-ahead log into it
     * (`PRAGMA wal_checkpoint(TRUNCATE)`): rows deleted by a `clear` (the logs of a user who logged out: health data) do
     * not linger in free pages or in the log until SQLite happens to reuse them. Between two transactions of this store
     * (it holds their lock), never inside one (SQLite refuses `VACUUM` there).
     *
     * The checkpoint answers one row (busy, log, checkpointed). `busy` is not 0 when a connection of Room was reading
     * and the log could not be emptied: then it is tried again, up to [CHECKPOINT_TRIES] times with a short pause, and
     * the last answer is returned for the caller to report. A `VACUUM` that SQLite refuses as busy throws.
     */
    suspend fun compact(): Checkpoint = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            val db = database.openHelper.writableDatabase
            db.execSQL("VACUUM")
            var answer = Checkpoint(busy = 1, logPages = -1, checkpointedPages = -1, tries = 0)
            for (attempt in 1..CHECKPOINT_TRIES) {
                answer = db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { row ->
                    if (!row.moveToFirst()) {
                        Checkpoint(busy = 0, logPages = -1, checkpointedPages = -1, tries = attempt)
                    } else {
                        Checkpoint(busy = row.getInt(0), logPages = row.getInt(1), checkpointedPages = row.getInt(2), tries = attempt)
                    }
                }
                if (answer.busy == 0) break
                if (attempt < CHECKPOINT_TRIES) delay(CHECKPOINT_PAUSE_MS * attempt)
            }
            answer
        }
    }

    /**
     * Closes the database for good (before its files are deleted): waits for the transaction that runs, then closes.
     * A logbook that still holds this store fails from then on.
     */
    suspend fun close() = oneAtATime.withLock {
        withContext(Dispatchers.IO) { database.close() }
    }

    /**
     * The answer of the last `PRAGMA wal_checkpoint(TRUNCATE)` of [compact]: [busy] 0 when the log was emptied;
     * [logPages] and [checkpointedPages] as SQLite counts them (-1 when it did not say); [tries] how often it was asked.
     */
    data class Checkpoint(val busy: Int, val logPages: Int, val checkpointedPages: Int, val tries: Int)

    private companion object {
        const val CHECKPOINT_TRIES = 5
        const val CHECKPOINT_PAUSE_MS = 50L
    }
}

/**
 * Turns on `secure_delete` for the database when Room opens it: SQLite then overwrites deleted rows with zeros instead
 * of leaving them in free pages. The pragma holds per connection; it is set inside a transaction, so on the connection
 * that writes (the one every delete of a `clear` runs on). The answer (the value now in force) goes to [result]:
 * `true` when it is on. Android's own SQLite is usually built with it on already; this makes it sure.
 */
internal class SecureDelete(private val result: (Boolean) -> Unit) : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        val on = try {
            db.beginTransaction()
            try {
                val value = db.query("PRAGMA secure_delete = ON").use { row -> if (row.moveToFirst()) row.getInt(0) else -1 }
                db.setTransactionSuccessful()
                value == 1
            } finally {
                db.endTransaction()
            }
        } catch (_: RuntimeException) {
            false
        }
        result(on)
    }
}

private class RoomTransaction(private val dao: LogbookDao) : LogbookTransaction {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun outbox(after: Long, upTo: Long, limit: Int): List<OutboxRecord> =
        if (upTo <= after || limit <= 0) emptyList() else dao.outbox(after, upTo, limit).map { it.toRecord() }

    override suspend fun lastSeq(): Long? = dao.lastSeq()

    override suspend fun pendingFor(id: String): OutboxRecord? = dao.pendingFor(id)?.toRecord()

    override suspend fun append(item: LogItem): OutboxRecord {
        dao.deleteFromOutboxById(item.id)
        val meta = meta()
        val seq = meta.lastSeq + 1
        dao.putMeta(meta.copy(lastSeq = seq))
        dao.insertOutbox(OutboxRow(seq, item.id, json.encodeToString(LogItem.serializer(), item)))
        return OutboxRecord(seq, item)
    }

    override suspend fun deleteFromOutbox(seq: Long) = dao.deleteFromOutbox(seq)

    override suspend fun outboxSize(): Int = dao.outboxSize()

    override suspend fun markSent(id: String) = dao.markSent(SentRow(id))

    override suspend fun isSent(id: String): Boolean = dao.sentCount(id) > 0

    override suspend fun putRejection(rejected: Rejected) {
        // A rejection of the same id keeps its place, as in the store in memory.
        val position = dao.rejectionPosition(rejected.id) ?: (dao.lastPosition() + 1)
        val row = when (rejected) {
            is RejectedLog -> RejectionRow(
                rejected.id,
                position,
                rejected.reason.name,
                rejected.log.smokedAt.toString(),
                rejected.log.productType.name,
                rejected.log.count,
            )
            is RejectedDeletion -> RejectionRow(rejected.id, position, rejected.reason.name, null, null, null)
        }
        dao.putRejection(row)
    }

    override suspend fun rejections(): List<Rejected> = dao.rejections().map { row ->
        val reason = RejectReason.entries.firstOrNull { it.name == row.reason } ?: RejectReason.Unknown
        val product = ProductType.entries.firstOrNull { it.name == row.productType }
        if (row.smokedAt != null && product != null && row.count != null) {
            RejectedLog(Log(row.id, Instant.parse(row.smokedAt), product, row.count), reason)
        } else {
            RejectedDeletion(row.id, reason)
        }
    }

    override suspend fun deleteRejection(id: String) = dao.deleteRejection(id)

    override suspend fun clear() {
        dao.clearOutbox()
        dao.clearSent()
        dao.clearRejections()
        val meta = meta()
        dao.putMeta(meta.copy(epoch = meta.epoch + 1))
    }

    override suspend fun epoch(): Long = meta().epoch

    private suspend fun meta(): MetaRow = dao.meta() ?: MetaRow(lastSeq = 0, epoch = 0)

    private fun OutboxRow.toRecord() = OutboxRecord(seq, json.decodeFromString(LogItem.serializer(), item))
}

/**
 * The logbook of each account, one per account and process (so that the logbooks of one account share one store and
 * its `syncLock`), opened when it is first asked for and kept open while the process lives.
 */
class RoomLogbooks(private val context: Context, private val apiFor: (String) -> Api, private val logger: CoreLogger) : Logbooks {
    private val mutex = Mutex()
    private val open = HashMap<String, Pair<Logbook, RoomLogbookStore>>()

    /** The accounts whose logbook was [erase]d in this process: their database is never opened again. */
    private val erased = HashSet<String>()

    override suspend fun logbookFor(userId: String): Logbook = mutex.withLock {
        // The id names a file: only what an id of the server can be (a UUID).
        require(ACCOUNT_ID.matches(userId)) { "Not an account id." }
        check(userId !in erased) { "This account's logbook was erased." }
        open.getOrPut(userId) {
            val database = Room.databaseBuilder(context.applicationContext, LogbookDatabase::class.java, logbookStoreName(userId))
                .addCallback(SecureDelete { on -> if (!on) logger.log("The logbook's database did not turn on secure_delete.") })
                .build()
            val store = RoomLogbookStore(database)
            createLogbook(apiFor(userId), store) to store
        }.first
    }

    /**
     * After the account's logbook was cleared at a logout: [RoomLogbookStore.compact] on its database, if this process
     * has it open (the logout clears it through [logbookFor], so it is). Never throws. Why not delete the file instead:
     * the store object stays cached for the process (one store and one sync lock per account), and a sync of that
     * logbook may still be finishing; closing and deleting the database under it would break that sync, while `VACUUM`
     * between two transactions is safe.
     */
    suspend fun compact(userId: String) {
        val store = mutex.withLock { open[userId]?.second } ?: return
        try {
            val checkpoint = store.compact()
            if (checkpoint.busy != 0) {
                // Numbers only: never anything of the data.
                logger.log(
                    "The logbook's write-ahead log could not be emptied after the logout (busy ${checkpoint.busy} after " +
                        "${checkpoint.tries} tries; log ${checkpoint.logPages} pages, checkpointed ${checkpoint.checkpointedPages}).",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.log("The logbook could not be compacted after the logout (${e.javaClass.simpleName}).")
        }
    }

    /**
     * Erases the logbook of [userId] from this device for good, for an account that was deleted (FR-ACC-08, NFR-03;
     * [Logbooks.erase]). Under the lock, in this order:
     *
     * 1. The account is marked as erased: from now on [logbookFor] of it throws for as long as the process lives, so
     *    neither the dashboard's sync nor the background sync can open (and so make) the database again.
     * 2. The database this process holds open for it is closed (after the transaction that runs, if any), and only once
     *    the close succeeded is it dropped from the cache. A [Logbook] handed out earlier for this account fails from
     *    then on. When the close throws, the entry stays in the cache (so a later [erase] closes it again), no file is
     *    deleted, and the failure goes up to the caller; the account stays marked as erased.
     * 3. Its files are deleted with `Context.deleteDatabase(logbookStoreName(userId))`, which removes the database
     *    file and, next to it, its `-journal`, `-shm` and `-wal` files (and SQLite's `-mj*` master journals). Only
     *    this account's name is passed: another account's database is never touched. Room also keeps an empty lock file
     *    of that name in the cache folder, which nobody deletes: its name holds the account's id, so it goes too.
     *
     * Throws what the close threw (see 2.), or [IOException] when the file is still there afterwards (the deletion of the account goes on all the same,
     * see [org.smokedetector.screens.DeleteAccountModel]). Not for a logout: there the store stays cached and is cleared
     * and compacted instead (see [compact]), because a sync of that logbook may still be finishing.
     */
    override suspend fun erase(userId: String) {
        mutex.withLock {
            require(ACCOUNT_ID.matches(userId)) { "Not an account id." }
            erased += userId
            // Dropped from the cache only after the close succeeded: a close that throws leaves the entry, and goes up.
            open[userId]?.second?.close()
            open.remove(userId)
            val name = logbookStoreName(userId)
            val gone = withContext(Dispatchers.IO) {
                val app = context.applicationContext
                app.deleteDatabase(name)
                val file = app.getDatabasePath(name)
                val locks = app.cacheDir.walkTopDown().filter { it.name == "$name.lck" }.toList()
                locks.forEach { it.delete() }
                SIDE_FILES.none { File(file.path + it).exists() } && !file.exists() && locks.none { it.exists() }
            }
            if (!gone) throw IOException("The logbook's files could not all be deleted.")
        }
    }

    private companion object {
        val ACCOUNT_ID = Regex("^[A-Za-z0-9-]{1,64}$")

        /** The files SQLite keeps next to a database; `deleteDatabase` removes them, and [erase] checks it did. */
        val SIDE_FILES = listOf("-journal", "-shm", "-wal")
    }
}
