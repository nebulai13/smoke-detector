package org.smokedetector.core.logging

/**
 * Where the logbook of one user lives on the device (the IndexedDB database of the web core): the outbox, the ids
 * that may be known to the server, and the refused items. Room implements it in `:app` later; [InMemoryLogbookStore]
 * is the one for tests.
 *
 * Every change runs in a [transaction]: no other transaction of the same store sees a state in between (the logbook
 * relies on it, HLD §6.1: reading a batch and marking it as sent is one step).
 *
 * The tests use this interface only through [InMemoryLogbookStore]'s constructor, so its members may still change
 * while the logbook is built.
 */
public interface LogbookStore {
    public suspend fun <T> transaction(block: suspend LogbookTransaction.() -> T): T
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

    /** Empties outbox, sent ids and rejections. */
    public suspend fun clear()
}

/**
 * A [LogbookStore] in memory: for the tests of `:core`, and as the model of what Room has to do. What it holds lives
 * as long as the object: a new logbook over the same object is "the app started again".
 */
public class InMemoryLogbookStore : LogbookStore {
    override suspend fun <T> transaction(block: suspend LogbookTransaction.() -> T): T = TODO("not built yet")
}
