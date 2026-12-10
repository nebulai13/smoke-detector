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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
// the logs (health data) are protected by the app's sandbox only. At a logout it is compacted (`VACUUM`), so that the
// deleted rows do not linger in free pages.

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
     * Rewrites the database file without its free pages (`VACUUM`), then empties the write-ahead log into it: rows
     * deleted by a `clear` (the logs of a user who logged out: health data) do not linger in free pages or in the log
     * until SQLite happens to reuse them. Between two transactions of this store (it holds their lock), never inside one
     * (SQLite refuses `VACUUM` there). A connection of Room that is reading at that moment makes SQLite answer "busy":
     * then it fails, and the data is left as `clear` left it.
     */
    suspend fun compact() = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            val db = database.openHelper.writableDatabase
            db.execSQL("VACUUM")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        }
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

    override suspend fun logbookFor(userId: String): Logbook = mutex.withLock {
        // The id names a file: only what an id of the server can be (a UUID).
        require(ACCOUNT_ID.matches(userId)) { "Not an account id." }
        open.getOrPut(userId) {
            val database = Room.databaseBuilder(context.applicationContext, LogbookDatabase::class.java, logbookStoreName(userId)).build()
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
            store.compact()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.log("The logbook could not be compacted after the logout (${e.javaClass.simpleName}).")
        }
    }

    private companion object {
        val ACCOUNT_ID = Regex("^[A-Za-z0-9-]{1,64}$")
    }
}
