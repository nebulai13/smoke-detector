import Foundation

// Offline-first logging (HLD §5.1, §6.1; FR-LOG-02, -03, -07, NFR-03). Mirrors
// `web/src/core/logging/logbook.ts`. A log is written to the outbox on the device first and sent by `sync()`. The
// server stores items by their id, so an item sent twice (an answer lost on the way back) is stored once.
//
// Different from the web core:
// - Storage is not IndexedDB but a `LogbookStore`. The app will keep it in SwiftData (a store per user); this
//   package has `InMemoryLogbookStore` for the tests. What IndexedDB did in one transaction is one call of the
//   store, so every implementation must make each call atomic.
// - Ids are UUIDv7 made on the device (the web uses `crypto.randomUUID()`, a v4): lowercase, time-ordered.
// - There are no tabs, so there is no lock across tabs: one `Logbook` per user per process (see `Services`), and
//   its `sync()` runs once at a time. A background refresh (`BGAppRefreshTask`) uses the same instance.

/// A log as it is sent: `smokedAt` is UTC in whole seconds, `YYYY-MM-DDTHH:MM:SSZ`.
public struct Log: Codable, Equatable, Sendable {
    public var id: String
    public var smokedAt: String
    public var productType: ProductType
    public var count: Int

    public init(id: String, smokedAt: String, productType: ProductType, count: Int) {
        self.id = id
        self.smokedAt = smokedAt
        self.productType = productType
        self.count = count
    }
}

/// What the user logs.
public struct LogInput: Sendable, Equatable {
    public var productType: ProductType
    /// Sessions of this log, a whole number from 1 to 50.
    public var count: Int
    /// `nil`: now.
    public var smokedAt: Date?

    public init(productType: ProductType, count: Int = 1, smokedAt: Date? = nil) {
        self.productType = productType
        self.count = count
        self.smokedAt = smokedAt
    }
}

/// Why the server refused an item (`LogItemResult.reason`); `unknown` when it gave none, or one this app does not
/// know yet.
public enum RejectReason: String, Codable, Sendable, Equatable {
    case dayFinalized = "day_finalized"
    case inFuture = "in_future"
    case beforeStart = "before_start"
    case dayFull = "day_full"
    case notYours = "not_yours"
    case unknown
}

/// An item the server refused, kept for the user to see until dismissed (FR-LOG-07).
public struct Rejected: Codable, Equatable, Sendable {
    public var id: String
    /// The refused log; `nil` for a refused deletion.
    public var log: Log?
    public var reason: RejectReason

    public init(id: String, log: Log?, reason: RejectReason) {
        self.id = id
        self.log = log
        self.reason = reason
    }

    public init(_ log: Log, reason: RejectReason) {
        self.init(id: log.id, log: log, reason: reason)
    }

    /// A refused deletion.
    public static func deletion(of id: String, reason: RejectReason) -> Rejected {
        Rejected(id: id, log: nil, reason: reason)
    }
}

/// What a sync achieved. `offline` when the connection broke (or a request got no answer in time): what the server
/// answered to the batches before is in it all the same, the rest stays pending.
public struct SyncOutcome: Equatable, Sendable {
    public enum Status: String, Sendable, Equatable {
        case synced, offline
    }

    public var status: Status
    public var accepted: Int
    public var rejected: [Rejected]
    /// The days of the answers, one per date (the last answer wins), oldest first.
    public var days: [Day]

    public init(status: Status, accepted: Int, rejected: [Rejected], days: [Day]) {
        self.status = status
        self.accepted = accepted
        self.rejected = rejected
        self.days = days
    }
}

/// A log the server could never take (a count outside 1…50, a time outside the years 0001…9999, a time that is no
/// number): refused when it is made, so it cannot block the outbox for everything behind it (web: `RangeError`).
public struct InvalidLog: Error, Equatable, Sendable {
    public var reason: String

    public init(reason: String) {
        self.reason = reason
    }
}

/// One item of the outbox. `seq` orders the outbox; a replaced item gets a new, higher one.
public struct OutboxEntry: Codable, Equatable, Sendable {
    public var seq: Int64
    public var item: LogItem

    public init(seq: Int64, item: LogItem) {
        self.seq = seq
        self.item = item
    }
}

/// The storage of one user's logbook: the outbox, the ids the server may know ("sent"), and the rejections. Every
/// method is one atomic step (what was one IndexedDB transaction on the web). Survives a restart of the app in
/// the app's implementation (SwiftData).
public protocol LogbookStore: Sendable {
    /// Puts the item at the end of the outbox (a new `seq`), in place of what was pending for its id. With
    /// `markKnown`, the id is marked as known to the server in the same step.
    func enqueue(_ item: LogItem, markKnown: Bool) async throws
    /// The deletion of a log, in one step: when a deletion of the id is pending already, nothing changes. Otherwise
    /// a pending item of the id is dropped, and a deletion is queued when the id is known to the server or nothing
    /// was pending for it.
    func remove(id: String) async throws
    /// How many items wait to be sent.
    func pendingCount() async throws -> Int
    /// The highest `seq` in the outbox, `nil` when it is empty.
    func lastSeq() async throws -> Int64?
    /// Up to `limit` entries with `after < seq <= upTo`, oldest first, and marks their ids as known to the server,
    /// in one step.
    func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry]
    /// Removes the entries with these `seq`s from the outbox and keeps the rejections (by id, replacing one kept
    /// before), in one step. An entry that was replaced meanwhile has another `seq` and stays.
    func settle(removing seqs: [Int64], rejections: [Rejected]) async throws
    /// The rejections kept, in the order they were kept.
    func rejections() async throws -> [Rejected]
    func dismissRejection(id: String) async throws
    /// Empties the outbox, the known ids and the rejections.
    func clear() async throws
}

/// A `LogbookStore` in memory: for the tests, and for previews of the app. Lost when the process ends.
public actor InMemoryLogbookStore: LogbookStore {
    public init() {}

    public func enqueue(_ item: LogItem, markKnown: Bool) async throws { throw NotBuiltYet() }
    public func remove(id: String) async throws { throw NotBuiltYet() }
    public func pendingCount() async throws -> Int { throw NotBuiltYet() }
    public func lastSeq() async throws -> Int64? { throw NotBuiltYet() }
    public func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] { throw NotBuiltYet() }
    public func settle(removing seqs: [Int64], rejections: [Rejected]) async throws { throw NotBuiltYet() }
    public func rejections() async throws -> [Rejected] { throw NotBuiltYet() }
    public func dismissRejection(id: String) async throws { throw NotBuiltYet() }
    public func clear() async throws { throw NotBuiltYet() }
}

/// The logbook of one user.
public final class Logbook: Sendable {
    /// The most items one `POST /logs/sync` takes (`LogSyncRequest.items.maxItems`).
    public static let syncBatchSize = 200

    /// - Parameters:
    ///   - api: The API bound to the user of this logbook (`Services.api(for:)`).
    ///   - now: The clock, for a log without a time.
    ///   - newId: Makes the id of a new log. Default: a UUIDv7 (lowercase) of `now()`.
    public init(
        api: API,
        store: any LogbookStore,
        now: @escaping @Sendable () -> Date = { Date() },
        newId: (@Sendable () -> String)? = nil
    ) {}

    /// Stores the log as pending and sends nothing. Throws `InvalidLog` for a log the server could never take.
    @discardableResult
    public func log(_ input: LogInput) async throws -> Log {
        throw NotBuiltYet()
    }

    /// Replaces what is pending for the id, or queues the correction as a new item for it. The id then counts as
    /// known to the server (a log from another device is corrected here), so a later `remove` sends a deletion.
    @discardableResult
    public func correct(id: String, productType: ProductType, count: Int, smokedAt: Date) async throws -> Log {
        throw NotBuiltYet()
    }

    /// Drops a pending log that never went out; queues a deletion otherwise (once: a pending deletion stays as it
    /// is).
    public func remove(id: String) async throws {
        throw NotBuiltYet()
    }

    /// How many items wait to be sent.
    public func pending() async throws -> Int {
        throw NotBuiltYet()
    }

    /// Sends what was pending when it started, in batches of `syncBatchSize`, oldest first. A batch counts as sent
    /// (its ids as known to the server) from the moment it is read. Accepted and refused items leave the outbox;
    /// refused ones are kept as rejections. Overlapping calls share one run. Throws `APIProblem` when the server
    /// fails or answers what the contract does not say (then what is left stays pending), and
    /// `WrongAccountError` when the session's token is another user's.
    public func sync() async throws -> SyncOutcome {
        throw NotBuiltYet()
    }

    public func rejections() async throws -> [Rejected] {
        throw NotBuiltYet()
    }

    public func dismissRejection(id: String) async throws {
        throw NotBuiltYet()
    }

    /// Empties outbox, rejections and what is known about sent logs: at logout and account deletion. The answer of
    /// a request sent before brings nothing back.
    public func clear() async throws {
        throw NotBuiltYet()
    }
}
