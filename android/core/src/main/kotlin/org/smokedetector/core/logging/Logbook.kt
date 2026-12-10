package org.smokedetector.core.logging

import org.smokedetector.core.api.Api
import java.time.Instant

/**
 * Offline-first logging (HLD §5.1, §6.1; FR-LOG-02, -03, -07, NFR-03), ported from `web/src/core/logging/logbook.ts`.
 *
 * A log is written to the outbox on the device first ([LogbookStore]) and sent later by [sync], in batches of at most
 * [SYNC_BATCH_SIZE] (`POST /logs/sync`). The server stores items by their id, so an item sent twice (an answer lost on
 * the way back) is stored once.
 *
 * - A log counts as sent from the moment its batch leaves, because the server may have it from then on. Reading a batch
 *   and marking it as sent is one step of the store, so a log that is deleted at the very moment it goes out gets its
 *   deletion queued. A log that was corrected on this device counts as known to the server too.
 * - Accepted items leave the outbox. Refused items leave it too and are kept with their reason (FR-LOG-07). An item the
 *   answer does not mention stays pending. An item corrected while its batch was in the air stays pending (the
 *   correction is newer).
 * - Without a connection everything stays and goes out unchanged later. A failure of the server ([org.smokedetector.core.api.ApiProblem],
 *   also an answer that is not what the contract says) keeps everything pending and is thrown.
 * - A sync sends only what was pending when it started. Overlapping calls of one logbook are one sync. Two logbooks
 *   over the same store in this process (the app in front and a background worker) take turns, so an old item cannot
 *   overtake its correction. [clear] while a request is in the air: nothing of its answer is kept, the run of before
 *   takes no further batch (an item made after the clear never goes out with it), and a [sync] called after the clear
 *   starts a run of its own instead of joining the one of before.
 * - What this version does not know in an answer does not block the outbox: an item status it does not know leaves
 *   that item pending (sent again later, harmless by its id) and the rest of the batch is taken as answered; an
 *   unknown refusal reason is [RejectReason.Unknown]; a day it cannot read (an unknown status, say) is left out of
 *   [SyncOutcome.days]; unknown members are ignored. Only an answer without the `results` and `days` arrays is
 *   `unexpected_response`.
 *
 * Differences from the web core: the store is an interface (Room in `:app` later, [InMemoryLogbookStore] for tests)
 * instead of IndexedDB; "tabs" become logbooks over the same store; ids are UUIDv7 instead of v4.
 */
public interface Logbook {
    /**
     * Stores the log as pending, with a new id and `now` when no time is given. Sends nothing. Throws
     * [IllegalArgumentException] for a log the server could never take (a count outside 1 to 50, a time outside the
     * years 1 to 9999), so it cannot block the outbox for everything behind it.
     */
    public suspend fun log(input: LogInput): Log

    /**
     * Replaces what is pending for the id, or queues the correction as a new item for it. The id then counts as known
     * to the server (a log from another device is corrected here), so a later [remove] sends a deletion. Checks like
     * [log].
     */
    public suspend fun correct(id: String, productType: ProductType, count: Int, smokedAt: Instant): Log

    /** Drops a pending log that never went out; queues a deletion otherwise (once: a pending deletion stays as it is). */
    public suspend fun remove(id: String)

    /** How many items wait to be sent. */
    public suspend fun pending(): Int

    /** Sends what is pending. Throws `ApiProblem` when the server fails; everything then stays pending. */
    public suspend fun sync(): SyncOutcome

    /** The refused items, for the user to see (FR-LOG-07). */
    public suspend fun rejections(): List<Rejected>

    public suspend fun dismissRejection(id: String)

    /** Empties outbox, rejections and what is known about sent logs: at logout and account deletion. */
    public suspend fun clear()
}

/** The most items one `POST /logs/sync` takes (`LogSyncRequest.items.maxItems`). */
public const val SYNC_BATCH_SIZE: Int = 200

/**
 * Makes the logbook of one user.
 *
 * @param api the API of that user (`apiFor(userId)`): what one user has not sent yet is never sent with another
 *   user's token.
 * @param store the store of that user ([logbookStoreName]).
 * @param now the clock, for a log without a time.
 * @param newId makes the id of a new log. Default [newLogId].
 */
public fun createLogbook(
    api: Api,
    store: LogbookStore,
    now: () -> Instant = { Instant.now() },
    newId: () -> String = { newLogId() },
): Logbook = StoreLogbook(api, store, now, newId)

/**
 * A new id for a log: a UUIDv7 (RFC 9562) in its lower-case text form, made on the device. Its first 48 bits are the
 * Unix time in milliseconds, so ids sort roughly by when they were made; the rest is random.
 */
public fun newLogId(): String {
    val millis = System.currentTimeMillis()
    val random = ByteArray(10).also { idRandom.nextBytes(it) }
    val bytes = ByteArray(16)
    for (index in 0 until 6) bytes[index] = (millis ushr (8 * (5 - index))).toByte()
    random.copyInto(bytes, destinationOffset = 6)
    // Version 7 in the high nibble of byte 6, the variant 10 in the two high bits of byte 8.
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}

private val idRandom = java.security.SecureRandom()

/**
 * The name of the store of one user's logbook on the device (the Room database file later): every user has a logbook
 * of their own, also on a shared phone (FR-ACC-08). Contains the user id.
 */
public fun logbookStoreName(userId: String): String = "smoke-detector-logbook-$userId"
