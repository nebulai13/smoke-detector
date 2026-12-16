package org.smokedetector.core.logging

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

// The shapes of `api/openapi.yaml` the logbook works with, and its own results.

/** `ProductType` of the contract. */
@Serializable
public enum class ProductType {
    @SerialName("cigarette") Cigarette,
    @SerialName("rolled") Rolled,
    @SerialName("cigar") Cigar,
    @SerialName("pipe") Pipe,
    @SerialName("shisha") Shisha,
    @SerialName("vape") Vape,
    @SerialName("heated_tobacco") HeatedTobacco,
    @SerialName("other") Other,
}

/** `Day` of the contract: a local day of the user as the server sees it now. */
@Serializable
public data class Day(
    /** `YYYY-MM-DD`. */
    val date: String,
    val count: Int,
    val limit: Int,
    val remaining: Int,
    val checkedIn: Boolean,
    val status: DayStatus,
)

@Serializable
public enum class DayStatus {
    @SerialName("provisional") Provisional,
    @SerialName("final") Final,
}

/**
 * `LogItem` of the contract: a log (`smokedAt`, `productType` and `count`, all three) or a deletion (`deleted: true`
 * and nothing else). Members that are `null` are left out of the JSON.
 */
@Serializable
public data class LogItem(
    val id: String,
    /** `YYYY-MM-DDTHH:MM:SSZ`, UTC, whole seconds. */
    val smokedAt: String? = null,
    val productType: ProductType? = null,
    val count: Int? = null,
    val deleted: Boolean? = null,
)

/** A log as the device made it. */
public data class Log(
    /** A UUIDv7 made on the device ([newLogId]), never used for another log. */
    val id: String,
    /** UTC, whole seconds (a fraction is dropped when the log is made). */
    val smokedAt: Instant,
    val productType: ProductType,
    /** Sessions of this log, 1 to 50. */
    val count: Int,
)

/** What a new log is made of. */
public data class LogInput(
    val productType: ProductType,
    /** Sessions of this log, a whole number from 1 to 50. */
    val count: Int = 1,
    /** `null`: now. */
    val smokedAt: Instant? = null,
)

/** `LogItemResult.reason` of the contract, and [Unknown] when the server gave none. */
@Serializable
public enum class RejectReason {
    @SerialName("day_finalized") DayFinalized,
    @SerialName("in_future") InFuture,
    @SerialName("before_start") BeforeStart,
    @SerialName("day_full") DayFull,
    @SerialName("not_yours") NotYours,
    @SerialName("unknown") Unknown,
}

/** An item the server refused, kept for the user to see until dismissed (FR-LOG-07). */
public sealed interface Rejected {
    public val id: String
    public val reason: RejectReason
}

/** A log the server refused. */
public data class RejectedLog(val log: Log, override val reason: RejectReason) : Rejected {
    override val id: String get() = log.id
}

/** A deletion the server refused. */
public data class RejectedDeletion(override val id: String, override val reason: RejectReason) : Rejected

public enum class SyncStatus {
    Synced,

    /** The connection broke (or a request got no answer in time): the rest stays pending. */
    Offline,
}

/**
 * What a sync achieved. With [SyncStatus.Offline], what the server answered to the batches before the connection broke
 * is in it all the same. [days] holds each day once (the last answer about it), ordered by date.
 */
public data class SyncOutcome(
    val status: SyncStatus,
    val accepted: Int,
    val rejected: List<Rejected>,
    val days: List<Day>,
)
