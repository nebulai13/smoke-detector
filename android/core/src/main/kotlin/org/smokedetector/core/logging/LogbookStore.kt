package org.smokedetector.core.logging

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Where the logbook of one user lives on the device (the IndexedDB database of the web core): the outbox, the ids
 * that may be known to the server, and the refused items. Room implements it in `:app` later; [InMemoryLogbookStore]
 * is the one for tests.
 *
 * Every change runs in a [transaction]: no other transaction of the same store sees a state in between (the logbook
 * relies on it, HLD §6.1: reading a batch and marking it as sent is one step).
 *
 * The tests use this interface only through [InMemoryLogbookStore]'s constructor, so its members may still change
 * when Room implements it.
 */
public interface LogbookStore {
    /**
     * Runs [block] as one transaction: all of it or nothing of it is kept (a [block] that throws changes nothing), and
     * no other transaction of this store runs in between.
     */
    public suspend fun <T> transaction(block: suspend LogbookTransaction.() -> T): T

    /**
     * Held by a sync of any logbook over this store for its whole run (all its batches), so that two logbooks of one
     * user (the app in front and a background worker) take turns, and an old item cannot overtake its correction (the
     * web core uses Web Locks for its tabs). One per store object: the app keeps one store object per user and process.
     */
    public val syncLock: Mutex
}

/** An item waiting in the outbox. [seq] gives the order; a replaced item gets a new, higher one. */
public data class OutboxRecord(val seq: Long, val item: LogItem) {
    val id: String get() = item.id
}

/** What one transaction of a [LogbookStore] can do. */
public interface LogbookTransaction {
    /** The outbox records with a seq in (`after`, `upTo`], oldest first, at most [limit]. */
    public suspend fun outbox(after: Long = 0, upTo: Long = Long.MAX_VALUE, limit: Int = Int.MAX_VALUE): List<OutboxRecord>

    /** The highest seq in the outbox, `null` when it is empty. */
    public suspend fun lastSeq(): Long?

    /** The record pending for the id, if any (at most one per id). */
    public suspend fun pendingFor(id: String): OutboxRecord?

    /** Puts the item at the end of the outbox, in place of what was pending for its id. */
    public suspend fun append(item: LogItem): OutboxRecord

    public suspend fun deleteFromOutbox(seq: Long)

    public suspend fun outboxSize(): Int

    /** Notes the id as possibly known to the server (sent at least once, or corrected here). */
    public suspend fun markSent(id: String)

    public suspend fun isSent(id: String): Boolean

    public suspend fun putRejection(rejected: Rejected)

    public suspend fun rejections(): List<Rejected>

    public suspend fun deleteRejection(id: String)

    /**
     * Empties outbox, sent ids and rejections, and raises the [epoch] in the same transaction.
     */
    public suspend fun clear()

    /**
     * How many times this store was cleared. Two logbooks over one store each know only their own clears, so a sync
     * reads the epoch in the transaction that takes its batch and writes the answer back only in a transaction that
     * still sees the same epoch: a [clear] through another logbook while the batch was in the air then keeps every
     * result of that answer out of the cleared store (no rejection, nothing marked sent, nothing deleted). A store must
     * keep the epoch for as long as it keeps its data (Room: a column of its own, never reset).
     */
    public suspend fun epoch(): Long
}

/**
 * A [LogbookStore] in memory: for the tests of `:core`, and as the model of what Room has to do. What it holds lives
 * as long as the object: a new logbook over the same object is "the app started again".
 */
public class InMemoryLogbookStore : LogbookStore {
    override val syncLock: Mutex = Mutex()

    // One transaction at a time; each works on a copy that replaces the state only when the block succeeds.
    private val transactions = Mutex()
    private var state = State()

    override suspend fun <T> transaction(block: suspend LogbookTransaction.() -> T): T = transactions.withLock {
        val working = state.copy()
        val result = Transaction(working).block()
        state = working
        result
    }

    private class State(
        /** The outbox by seq: iterates oldest first. */
        val outbox: java.util.TreeMap<Long, LogItem> = java.util.TreeMap(),
        /** The seq pending for each id. */
        val seqById: HashMap<String, Long> = HashMap(),
        val sent: HashSet<String> = HashSet(),
        val rejections: LinkedHashMap<String, Rejected> = LinkedHashMap(),
        /** The last seq given. Never goes back, also not at [LogbookTransaction.clear], as IndexedDB's key generator. */
        var lastSeqGiven: Long = 0,
        /** How often it was cleared; raised by [LogbookTransaction.clear], never reset. */
        var epoch: Long = 0,
    ) {
        fun copy(): State = State(java.util.TreeMap(outbox), HashMap(seqById), HashSet(sent), LinkedHashMap(rejections), lastSeqGiven, epoch)
    }

    private class Transaction(private val state: State) : LogbookTransaction {
        override suspend fun outbox(after: Long, upTo: Long, limit: Int): List<OutboxRecord> {
            if (upTo <= after) return emptyList()
            return state.outbox.subMap(after, false, upTo, true).entries.asSequence().take(limit).map { (seq, item) -> OutboxRecord(seq, item) }.toList()
        }

        override suspend fun lastSeq(): Long? = if (state.outbox.isEmpty()) null else state.outbox.lastKey()

        override suspend fun pendingFor(id: String): OutboxRecord? = state.seqById[id]?.let { seq -> OutboxRecord(seq, state.outbox.getValue(seq)) }

        override suspend fun append(item: LogItem): OutboxRecord {
            state.seqById.remove(item.id)?.let { state.outbox.remove(it) }
            state.lastSeqGiven += 1
            val seq = state.lastSeqGiven
            state.outbox[seq] = item
            state.seqById[item.id] = seq
            return OutboxRecord(seq, item)
        }

        override suspend fun deleteFromOutbox(seq: Long) {
            val item = state.outbox.remove(seq) ?: return
            if (state.seqById[item.id] == seq) state.seqById.remove(item.id)
        }

        override suspend fun outboxSize(): Int = state.outbox.size

        override suspend fun markSent(id: String) {
            state.sent += id
        }

        override suspend fun isSent(id: String): Boolean = id in state.sent

        override suspend fun putRejection(rejected: Rejected) {
            state.rejections[rejected.id] = rejected
        }

        override suspend fun rejections(): List<Rejected> = state.rejections.values.toList()

        override suspend fun deleteRejection(id: String) {
            state.rejections.remove(id)
        }

        override suspend fun epoch(): Long = state.epoch

        override suspend fun clear() {
            state.outbox.clear()
            state.seqById.clear()
            state.sent.clear()
            state.rejections.clear()
            state.epoch += 1
        }
    }
}
