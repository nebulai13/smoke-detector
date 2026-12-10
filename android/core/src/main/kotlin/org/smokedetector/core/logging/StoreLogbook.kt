package org.smokedetector.core.logging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.api.Api
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.api.text
import org.smokedetector.core.api.unexpectedResponse
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * The logbook over a [LogbookStore]: see [Logbook] for the rules (ported from `web/src/core/logging/logbook.ts`).
 *
 * Concurrency:
 * - Every step on the store is one [LogbookStore.transaction], so [remove] and [correct] see a batch either before it
 *   was read or after it was marked as sent, never in between.
 * - A sync holds the store's [LogbookStore.syncLock] for its whole run, so two logbooks over one store take turns.
 * - Overlapping [sync] calls of this logbook share one run, which runs in [background] rather than in the coroutine of
 *   the first caller: one caller that is cancelled (a screen closed) must not cancel the run the others are waiting for,
 *   and an answer that has arrived must still be recorded (otherwise its items would be sent once more; harmless by
 *   their ids, but wasted). The run ends by itself: every request has a time limit.
 * - [lock] guards the generation and the run in the air. [clear] raises the generation: a run of before keeps nothing
 *   of an answer that arrives later and takes no further batch, and the next [sync] starts a run of its own.
 * - The store's epoch covers a [clear] through another logbook over the same store, which this logbook's generation
 *   cannot see: an answer is written back only in a transaction that still sees the epoch its batch was read in.
 */
internal class StoreLogbook(
    private val api: Api,
    private val store: LogbookStore,
    private val now: () -> Instant,
    private val newId: () -> String,
) : Logbook {
    private val lock = Any()
    private var generation = 0L
    private var running: Deferred<SyncOutcome>? = null
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("logbook-sync"))

    override suspend fun log(input: LogInput): Log {
        val log = toLog(newId(), input.productType, input.count, input.smokedAt ?: now())
        store.transaction { append(log.toItem()) }

        return log
    }

    override suspend fun correct(id: String, productType: ProductType, count: Int, smokedAt: Instant): Log {
        val log = toLog(id, productType, count, smokedAt)
        // A correction may be of a log this device never sent (one from another device, shown from the server): its
        // deletion must then reach the server too. In the same step as the item itself.
        store.transaction {
            append(log.toItem())
            markSent(id)
        }

        return log
    }

    override suspend fun remove(id: String) {
        store.transaction {
            val pending = pendingFor(id)
            // Already a deletion on the way (a double tap): it stays as it is.
            if (pending?.item?.deleted == true) return@transaction
            val sent = isSent(id)
            if (pending != null) deleteFromOutbox(pending.seq)
            // A log the server may know needs a deletion; one that never left only leaves the outbox. An id this device
            // knows nothing about is the server's (a log of another device): its deletion is sent.
            if (sent || pending == null) append(LogItem(id, deleted = true))
        }
    }

    override suspend fun pending(): Int = store.transaction { outboxSize() }

    override suspend fun sync(): SyncOutcome {
        val run = synchronized(lock) {
            running ?: run {
                val started = generation
                background.async(start = CoroutineStart.LAZY) { sendBatches(started) }.also { job ->
                    running = job
                    job.invokeOnCompletion { synchronized(lock) { if (running === job) running = null } }
                    job.start()
                }
            }
        }

        return run.await()
    }

    override suspend fun rejections(): List<Rejected> = store.transaction { rejections() }

    override suspend fun dismissRejection(id: String) {
        store.transaction { deleteRejection(id) }
    }

    override suspend fun clear() {
        synchronized(lock) {
            generation += 1
            running = null
        }
        store.transaction { clear() }
    }

    private fun stillCurrent(started: Long): Boolean = synchronized(lock) { generation == started }

    private suspend fun sendBatches(started: Long): SyncOutcome = store.syncLock.withLock { sendBatchesLocked(started) }

    private suspend fun sendBatchesLocked(started: Long): SyncOutcome {
        var accepted = 0
        val rejected = mutableListOf<Rejected>()
        val days = HashMap<String, Day>()
        fun outcome(status: SyncStatus) = SyncOutcome(status, accepted, rejected.toList(), days.values.sortedBy { it.date })
        val nothing = SyncOutcome(SyncStatus.Synced, 0, emptyList(), emptyList())

        // Cleared while this run waited for its turn.
        if (!stillCurrent(started)) return nothing
        // Only what is pending now: an item logged or corrected during the run is for the next one.
        val upTo = store.transaction { lastSeq() } ?: return outcome(SyncStatus.Synced)
        var after = 0L
        while (after < upTo && stillCurrent(started)) {
            // Read and marked as sent in one step: once the request is in the air, the server may know the log, and
            // remove() must send a deletion for it instead of only forgetting it here.
            // With the epoch of the store: a clear through another logbook while the batch is in the air shows as a
            // new epoch when the answer is written back.
            val (epoch, batch) = store.transaction {
                if (!stillCurrent(started)) return@transaction 0L to emptyList<OutboxRecord>()
                epoch() to outbox(after, upTo, SYNC_BATCH_SIZE).onEach { markSent(it.id) }
            }
            if (batch.isEmpty()) break
            after = batch.last().seq

            val response = try {
                api.post("/logs/sync", body = buildJsonObject { put("items", buildJsonArray { batch.forEach { add(it.item.toJson()) } }) })
            } catch (e: NetworkError) {
                return outcome(SyncStatus.Offline)
            }
            // Cleared while the request was in the air: nothing of it is kept.
            if (!stillCurrent(started)) return nothing
            // The only success of POST /logs/sync is 200; the body is not what the contract says.
            val answer = readAnswer(response) ?: throw unexpectedResponse(200)

            val written = store.transaction {
                // Cleared meanwhile, through this logbook or another over the same store: nothing of it is kept.
                if (!stillCurrent(started) || epoch() != epoch) return@transaction null
                var acceptedInBatch = 0
                val rejectedInBatch = mutableListOf<Rejected>()
                for (record in batch) {
                    // No answer for it, or an answer this version cannot read: it stays pending for the next sync.
                    val result = answer.results[record.id] ?: continue
                    when (result.status) {
                        "accepted" -> {
                            // By its seq: an item that was corrected meanwhile has a new seq and stays pending.
                            deleteFromOutbox(record.seq)
                            acceptedInBatch += 1
                        }
                        "rejected" -> {
                            // Removed or corrected while the batch was in the air: the user deleted it or sees the new
                            // version, and the deletion or the correction is still on its way. A refusal of the old one
                            // would only confuse; it is not kept.
                            if (pendingFor(record.id)?.seq != record.seq) continue
                            deleteFromOutbox(record.seq)
                            val rejection = rejectedFrom(record.item, result.reason)
                            rejectedInBatch += rejection
                            putRejection(rejection)
                        }
                        // A status this version does not know: pending, and sent again later (harmless by its id).
                        else -> Unit
                    }
                }
                acceptedInBatch to rejectedInBatch
            } ?: return nothing
            val (acceptedHere, rejectedHere) = written
            accepted += acceptedHere
            rejected += rejectedHere
            for (day in answer.days) days[day.date] = day
        }

        return outcome(SyncStatus.Synced)
    }

    private class ItemResult(val status: String, val reason: String?)

    private class SyncAnswer(val results: Map<String, ItemResult>, val days: List<Day>)

    /**
     * The answer of `POST /logs/sync`, `null` when it has no `results` and `days` arrays. What this version does not know
     * is tolerated (HLD §6.4): a result it cannot read is left out (its item stays pending), a day it cannot read is left
     * out, unknown members are ignored.
     */
    private fun readAnswer(response: JsonElement?): SyncAnswer? {
        val body = response as? JsonObject ?: return null
        val results = body["results"] as? JsonArray ?: return null
        val days = body["days"] as? JsonArray ?: return null
        val byId = HashMap<String, ItemResult>()
        for (entry in results) {
            val result = entry as? JsonObject ?: continue
            val id = result.text("id") ?: continue
            val status = result.text("status") ?: continue
            byId[id] = ItemResult(status, result.text("reason"))
        }
        val readable = days.mapNotNull { day ->
            try {
                lenient.decodeFromJsonElement(Day.serializer(), day)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        return SyncAnswer(byId, readable)
    }

    private companion object {
        val lenient = Json { ignoreUnknownKeys = true }

        val YEARS_THE_API_TAKES = 1..9999
        val COUNTS_THE_API_TAKES = 1..50

        /**
         * A log the server could never take fails the whole request (422) and would block the outbox for everything
         * behind it: refused here. The API takes `YYYY-MM-DDTHH:MM:SSZ` only, so the years 0001 to 9999, and 1 to 50
         * sessions. A fraction of a second is dropped.
         */
        fun toLog(id: String, productType: ProductType, count: Int, smokedAt: Instant): Log {
            require(count in COUNTS_THE_API_TAKES) { "count must be a whole number from 1 to 50" }
            require(smokedAt.atOffset(ZoneOffset.UTC).year in YEARS_THE_API_TAKES) { "smokedAt must lie in the years 0001 to 9999" }

            return Log(id, smokedAt.truncatedTo(ChronoUnit.SECONDS), productType, count)
        }

        fun Log.toItem(): LogItem = LogItem(id, smokedAt = smokedAt.toString(), productType = productType, count = count)

        /** `LogItem` of the contract; members that are `null` are left out. */
        fun LogItem.toJson(): JsonObject = buildJsonObject {
            put("id", id)
            smokedAt?.let { put("smokedAt", it) }
            productType?.let { put("productType", Json.encodeToJsonElement(ProductType.serializer(), it)) }
            count?.let { put("count", it) }
            deleted?.let { put("deleted", it) }
        }

        fun rejectedFrom(item: LogItem, reason: String?): Rejected {
            val because = when (reason) {
                "day_finalized" -> RejectReason.DayFinalized
                "in_future" -> RejectReason.InFuture
                "before_start" -> RejectReason.BeforeStart
                "day_full" -> RejectReason.DayFull
                "not_yours" -> RejectReason.NotYours
                // None given, or one this version does not know.
                else -> RejectReason.Unknown
            }
            val smokedAt = item.smokedAt
            val productType = item.productType
            val count = item.count
            if (item.deleted == true || smokedAt == null || productType == null || count == null) {
                return RejectedDeletion(item.id, because)
            }

            return RejectedLog(Log(item.id, Instant.parse(smokedAt), productType, count), because)
        }
    }
}
