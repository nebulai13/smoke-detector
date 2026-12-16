import Foundation

// Offline-first logging (HLD §5.1, §6.1; FR-LOG-02, -03, -07, NFR-03). Mirrors
// `web/src/core/logging/logbook.ts`. A log is written to the outbox on the device first and sent by `sync()`. The
// server stores items by their id, so an item sent twice (an answer lost on the way back) is stored once.
//
// Different from the web core:
// - Storage is not IndexedDB but a `LogbookStore`. The app keeps it in a file per user (`FileLogbookStore`); this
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

/// One item of the outbox. `seq` orders the outbox; a replaced item gets a new, higher one. A `seq` is never given
/// twice in the life of a store, also not after `clear()` (see `LogbookStore`).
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
/// the app's implementation (`FileLogbookStore`, a file per user).
///
/// Sequence numbers: every entry gets a `seq` higher than every `seq` the store has given before, and `clear()` does
/// not reset the counter (it keeps counting from where it was, or from a value above it). The logbook relies on it: a
/// run of `sync()` takes only entries up to the `seq` that was last when it began, so an item made after a `clear()`
/// can never be taken by a run that began before it, whatever the timing.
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

    // MARK: slice 4: what the audit of the dashboard round found (A4, A5, A6)
    //
    // A6, `known` does not grow without bound: `settle` also forgets the id of every settled entry that has no other
    // entry pending (an entry of the id with another `seq`, a correction made while its batch was on its way, keeps it
    // known). That changes nothing for a later `remove`: an id that is neither pending nor known gets a deletion all
    // the same (the rule of `remove` above), and a correction marks its id known again.

    /// Deletes everything of this logbook on the device (A4: logout and account deletion): in memory it is empty
    /// afterwards (outbox, known ids, rejections; the sequence of this instance is not lowered), and a file store also
    /// deletes its file, every file of this user moved aside (`.corrupt`, `.corrupt-2`, …) and its leftover temporary
    /// files. Throws when something could not be deleted; whoever calls it at a logout goes on all the same and reports
    /// it (`StorageReport.eraseFailed`).
    func erase() async throws

    /// `true` once (the first call) when the store started empty because what it kept could not be decoded (A5: the
    /// logs that waited are lost, and the user is told); `false` otherwise and after that.
    func takeLossNotice() async -> Bool

    /// The ids that have an entry in the outbox now (a log or a deletion), read without changing anything. Throws
    /// `PendingIdsUnknown` from a store that cannot tell (the default).
    func pendingIds() async throws -> Set<String>
}

/// What a `LogbookStore` that does not tell its pending ids throws (the default of `pendingIds()`).
public struct PendingIdsUnknown: Error, Equatable, Sendable {
    public init() {}
}

extension LogbookStore {
    public func pendingIds() async throws -> Set<String> {
        throw PendingIdsUnknown()
    }
}

/// A `LogbookStore` in memory: for the tests, and for previews of the app. Lost when the process ends. An actor, so
/// every call is one atomic step.
public actor InMemoryLogbookStore: LogbookStore {
    /// Oldest first: a new entry always has the highest `seq`.
    private var outbox: [OutboxEntry] = []
    private var lastGivenSeq: Int64 = 0
    /// The ids the server may know: sent at least once, or corrected here.
    private var known: Set<String> = []
    private var kept: [Rejected] = []

    public init() {}

    public func enqueue(_ item: LogItem, markKnown: Bool) async throws {
        outbox.removeAll { $0.item.id == item.id }
        append(item)
        if markKnown {
            known.insert(item.id)
        }
    }

    public func remove(id: String) async throws {
        let pending = outbox.first { $0.item.id == id }
        if pending?.item.deleted == true {
            // Already a deletion on the way (a double tap): it stays as it is.
            return
        }
        if pending != nil {
            outbox.removeAll { $0.item.id == id }
        }
        if known.contains(id) || pending == nil {
            append(.deletion(of: id))
        }
    }

    public func pendingCount() async throws -> Int {
        outbox.count
    }

    public func lastSeq() async throws -> Int64? {
        outbox.last?.seq
    }

    public func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        let batch = Array(outbox.lazy.filter { $0.seq > after && $0.seq <= upTo }.prefix(limit))
        for entry in batch {
            known.insert(entry.item.id)
        }
        return batch
    }

    public func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        let removing = Set(seqs)
        let settledIds = Set(outbox.filter { removing.contains($0.seq) }.map(\.item.id))
        outbox.removeAll { removing.contains($0.seq) }
        // A6: a settled id with nothing else pending is not kept as known.
        known.subtract(settledIds.subtracting(outbox.map(\.item.id)))
        for rejection in rejections {
            kept.removeAll { $0.id == rejection.id }
            kept.append(rejection)
        }
    }

    public func rejections() async throws -> [Rejected] {
        kept
    }

    public func dismissRejection(id: String) async throws {
        kept.removeAll { $0.id == id }
    }

    public func clear() async throws {
        outbox = []
        known = []
        kept = []
    }

    private func append(_ item: LogItem) {
        lastGivenSeq += 1
        outbox.append(OutboxEntry(seq: lastGivenSeq, item: item))
    }

    // MARK: slice 4

    /// What `clear()` does (nothing of it is on a disk).
    public func erase() async throws {
        try await clear()
    }

    /// Always `false`: nothing in memory is ever unreadable.
    public func takeLossNotice() async -> Bool {
        false
    }

    public func pendingIds() async throws -> Set<String> {
        Set(outbox.map(\.item.id))
    }
}

/// The logbook of one user.
///
/// Concurrency: the run of `sync()` that is under way is kept behind a lock, so that overlapping calls share it. The
/// network request of a batch is never made while anything is held. Settling a batch and `clear()` take turns
/// (`StoreTurns`): settling checks first that no `clear()` came since the run began, and that check and the write
/// are one turn, so an answer that arrives at the moment of a logout cannot bring back what was cleared.
public final class Logbook: Sendable {
    /// The most items one `POST /logs/sync` takes (`LogSyncRequest.items.maxItems`).
    public static let syncBatchSize = 200

    private let api: API
    private let store: any LogbookStore
    private let now: @Sendable () -> Date
    private let newId: @Sendable () -> String
    private let state = Protected(State())
    private let turns = StoreTurns()

    private struct State {
        /// Raised by `clear()`: the answer to a request sent before must not bring anything back.
        var generation = 0
        /// The run under way and the generation it began in: a run of before a `clear()` is not joined.
        var running: (id: Int, generation: Int, task: Task<SyncOutcome, any Error>)?
        var lastRunId = 0
    }

    /// - Parameters:
    ///   - api: The API bound to the user of this logbook (`Services.api(for:)`).
    ///   - now: The clock, for a log without a time.
    ///   - newId: Makes the id of a new log. Default: a UUIDv7 (lowercase) of `now()`.
    public init(
        api: API,
        store: any LogbookStore,
        now: @escaping @Sendable () -> Date = { Date() },
        newId: (@Sendable () -> String)? = nil
    ) {
        self.api = api
        self.store = store
        self.now = now
        self.newId = newId ?? { UUIDv7.make(at: now()) }
    }

    /// Stores the log as pending and sends nothing. Throws `InvalidLog` for a log the server could never take.
    @discardableResult
    public func log(_ input: LogInput) async throws -> Log {
        let smokedAt = try APIInstant.string(of: input.smokedAt ?? now())
        try checkCount(input.count)
        let log = Log(id: newId(), smokedAt: smokedAt, productType: input.productType, count: input.count)
        try await store.enqueue(LogItem(log), markKnown: false)
        return log
    }

    /// Replaces what is pending for the id, or queues the correction as a new item for it. The id then counts as
    /// known to the server (a log from another device is corrected here), so a later `remove` sends a deletion.
    @discardableResult
    public func correct(id: String, productType: ProductType, count: Int, smokedAt: Date) async throws -> Log {
        let instant = try APIInstant.string(of: smokedAt)
        try checkCount(count)
        let log = Log(id: id, smokedAt: instant, productType: productType, count: count)
        try await store.enqueue(LogItem(log), markKnown: true)
        return log
    }

    /// Drops a pending log that never went out; queues a deletion otherwise (once: a pending deletion stays as it
    /// is).
    public func remove(id: String) async throws {
        try await store.remove(id: id)
    }

    /// How many items wait to be sent.
    public func pending() async throws -> Int {
        try await store.pendingCount()
    }

    /// Sends what was pending when it started, in batches of `syncBatchSize`, oldest first. A batch counts as sent
    /// (its ids as known to the server) from the moment it is read. Accepted and refused items leave the outbox;
    /// refused ones are kept as rejections. Overlapping calls share one run, unless a `clear()` came between them:
    /// a sync after a `clear()` runs itself.
    ///
    /// An answer of a newer server does not block the outbox (NFR-12): an item whose `status` this version does not
    /// know counts as not answered and stays pending (sent again later; the server stores items by id), a day whose
    /// `status` it does not know is left out of `days`, members it does not know are ignored, and an unknown
    /// `reason` is `RejectReason.unknown`. Throws `APIProblem` when the server
    /// fails or answers what the contract does not say (then what is left stays pending), and
    /// `WrongAccountError` when the session's token is another user's.
    public func sync() async throws -> SyncOutcome {
        let running = state.withLock { state -> Task<SyncOutcome, any Error> in
            // A run that began before a `clear()` sends nothing more and settles nothing: a sync asked after the
            // clear runs on its own (the old run stops after the request it has in the air).
            if let running = state.running, running.generation == state.generation {
                return running.task
            }
            state.lastRunId += 1
            let id = state.lastRunId
            let task = Task {
                defer {
                    self.state.withLock { state in
                        if state.running?.id == id {
                            state.running = nil
                        }
                    }
                }
                return try await self.sendBatches()
            }
            state.running = (id, state.generation, task)
            return task
        }
        return try await running.value
    }

    public func rejections() async throws -> [Rejected] {
        try await store.rejections()
    }

    public func dismissRejection(id: String) async throws {
        try await store.dismissRejection(id: id)
    }

    /// Empties outbox, rejections and what is known about sent logs: at logout and account deletion. The answer of
    /// a request sent before brings nothing back.
    public func clear() async throws {
        state.withLock { $0.generation += 1 }
        try await turns.take { try await self.store.clear() }
    }

    // MARK: slice 4: the audit of the dashboard round

    /// What `clear()` does, and then the store deletes everything it keeps on the device (`LogbookStore.erase()`, A4):
    /// at logout and account deletion, so that nothing of the account's logs stays on the device. The answer of a
    /// request sent before brings nothing back. Throws what the store throws.
    public func erase() async throws {
        state.withLock { $0.generation += 1 }
        try await turns.take { try await self.store.erase() }
    }

    /// The store's `takeLossNotice()` (A5): `true` once when logs that waited on the device were lost.
    public func takeLossNotice() async -> Bool {
        await store.takeLossNotice()
    }

    /// The ids with an entry in the outbox now (`LogbookStore.pendingIds()`): which logs the server may not have yet.
    public func pendingIds() async throws -> Set<String> {
        try await store.pendingIds()
    }

    // MARK: - Inside

    private func sendBatches() async throws -> SyncOutcome {
        let started = state.withLock { $0.generation }
        let isCurrent: @Sendable () -> Bool = { self.state.withLock { $0.generation } == started }
        var accepted = 0
        var rejected: [Rejected] = []
        var days: [String: Day] = [:]
        let outcome = { (status: SyncOutcome.Status) in
            SyncOutcome(status: status, accepted: accepted, rejected: rejected, days: days.values.sorted { $0.date < $1.date })
        }

        // Only what is pending now: an item logged or corrected during the run is for the next one.
        guard let upTo = try await store.lastSeq() else {
            return outcome(.synced)
        }
        var after: Int64 = 0
        while after < upTo, isCurrent() {
            // Read and marked as sent in one step: once the request is in the air the server may know the log, and
            // `remove` must send a deletion for it instead of only forgetting it here.
            let batch = try await store.takeBatch(after: after, upTo: upTo, limit: Self.syncBatchSize)
            guard let last = batch.last else {
                break
            }
            after = last.seq

            let answer: SyncAnswer
            do {
                answer = try await api.send(Endpoint(
                    .post,
                    "/logs/sync",
                    body: LogSyncRequest(items: batch.map(\.item)),
                    as: SyncAnswer.self
                ))
            } catch is NetworkError {
                // No connection, or no answer in time: the rest stays pending, unchanged, for the next sync.
                return outcome(.offline)
            }

            var results: [String: LogItemResult] = [:]
            for case let result? in answer.results.map(\.value) {
                results[result.id] = result
            }
            var settled: [Int64] = []
            var refused: [Rejected] = []
            var acceptedHere = 0
            for entry in batch {
                // No answer for it: it stays pending for the next sync.
                guard let result = results[entry.item.id] else {
                    continue
                }
                // By its seq: an item that was corrected meanwhile has a new seq and stays pending.
                settled.append(entry.seq)
                switch result.status {
                case .accepted:
                    acceptedHere += 1
                case .rejected:
                    refused.append(Rejected(entry.item, reason: RejectReason(rawValue: result.reason ?? "") ?? .unknown))
                }
            }
            let (removing, keeping) = (settled, refused)
            let kept = try await turns.take {
                // Cleared while the request was in the air: nothing of it is kept.
                guard isCurrent() else {
                    return false
                }
                try await self.store.settle(removing: removing, rejections: keeping)
                return true
            }
            guard kept else {
                return SyncOutcome(status: .synced, accepted: 0, rejected: [], days: [])
            }
            accepted += acceptedHere
            rejected += refused
            for case let day? in answer.days.map(\.value) {
                days[day.date] = day
            }
        }
        return outcome(.synced)
    }

    private func checkCount(_ count: Int) throws {
        // An item the server cannot read fails the whole request (422) and would block the outbox.
        guard (1...50).contains(count) else {
            throw InvalidLog(reason: "count must be a whole number from 1 to 50")
        }
    }
}

/// `LogSyncResult` as this version reads it: a result or a day it cannot read (a `status` of a newer server) is
/// `nil` and left out, instead of failing the whole answer. The arrays themselves are required, as in the contract.
private struct SyncAnswer: Decodable, Sendable {
    var results: [Lenient<LogItemResult>]
    var days: [Lenient<Day>]
}

/// One element that is `nil` when it does not decode.
private struct Lenient<Value: Decodable & Sendable>: Decodable, Sendable {
    var value: Value?

    init(from decoder: any Decoder) throws {
        value = try? Value(from: decoder)
    }
}

extension LogItem {
    /// The item that sends a log.
    init(_ log: Log) {
        self.init(id: log.id, smokedAt: log.smokedAt, productType: log.productType, count: log.count)
    }
}

extension Rejected {
    /// The rejection of an item: of a log, or of a deletion.
    init(_ item: LogItem, reason: RejectReason) {
        if item.deleted != true, let smokedAt = item.smokedAt, let productType = item.productType, let count = item.count {
            self.init(Log(id: item.id, smokedAt: smokedAt, productType: productType, count: count), reason: reason)
        } else {
            self = .deletion(of: item.id, reason: reason)
        }
    }
}

/// Short steps on the store that must not overlap, across their `await`s, first come first served.
private actor StoreTurns {
    private var busy = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    nonisolated func take<Result: Sendable>(_ step: @Sendable () async throws -> Result) async throws -> Result {
        await begin()
        do {
            let result = try await step()
            await end()
            return result
        } catch {
            await end()
            throw error
        }
    }

    private func begin() async {
        guard busy else {
            busy = true
            return
        }
        await withCheckedContinuation { waiting.append($0) }
    }

    private func end() {
        if waiting.isEmpty {
            busy = false
        } else {
            // The turn passes straight to the next one: `busy` stays set.
            waiting.removeFirst().resume()
        }
    }
}

/// The ids of new logs: UUIDv7 (RFC 9562), lowercase. The first 48 bits are the Unix time in milliseconds, so ids
/// sort by the time they were made; the rest is random.
enum UUIDv7 {
    static func make(at date: Date) -> String {
        let milliseconds = date.timeIntervalSince1970 * 1000
        let largest: UInt64 = 0xFFFF_FFFF_FFFF
        let time: UInt64 = !milliseconds.isFinite || milliseconds <= 0
            ? 0
            : milliseconds >= Double(largest) ? largest : UInt64(milliseconds)
        var bytes = (0..<16).map { _ in UInt8.random(in: 0...255) }
        for index in 0..<6 {
            bytes[index] = UInt8(truncatingIfNeeded: time >> (8 * UInt64(5 - index)))
        }
        bytes[6] = (bytes[6] & 0x0F) | 0x70 // version 7
        bytes[8] = (bytes[8] & 0x3F) | 0x80 // variant 10
        let hex = bytes.map { byte in
            let digits = String(byte, radix: 16)
            return digits.count == 1 ? "0" + digits : digits
        }
        return [hex[0..<4], hex[4..<6], hex[6..<8], hex[8..<10], hex[10..<16]].map { $0.joined() }.joined(separator: "-")
    }
}

/// The instants the API takes: UTC in whole seconds, `YYYY-MM-DDTHH:MM:SSZ`, years 0001 to 9999.
///
/// Computed by hand in the proleptic Gregorian calendar, as JavaScript's `toISOString` does, and not with a
/// `Calendar` or a date formatter: Foundation's Gregorian calendar switches to the Julian one before October 1582,
/// which would write another day for an old date.
enum APIInstant {
    /// `0001-01-01T00:00:00Z`.
    private static let earliest: Int64 = -62_135_596_800
    /// `10000-01-01T00:00:00Z`, the first second that cannot be written with four digits.
    private static let end: Int64 = 253_402_300_800

    /// Fractions of a second are dropped (towards the past). Throws `InvalidLog` for a time that is no number or
    /// lies outside the years 0001 to 9999.
    static func string(of date: Date) throws -> String {
        let interval = date.timeIntervalSince1970
        guard interval.isFinite else {
            throw InvalidLog(reason: "smokedAt must be a valid date")
        }
        let floored = interval.rounded(.down)
        guard floored >= Double(earliest), floored < Double(end) else {
            throw InvalidLog(reason: "smokedAt must lie in the years 0001 to 9999")
        }
        let seconds = Int64(floored)
        let days = seconds >= 0 ? seconds / 86_400 : (seconds - 86_399) / 86_400
        let secondOfDay = seconds - days * 86_400
        // Howard Hinnant's `civil_from_days`.
        let shifted = days + 719_468
        let era = (shifted >= 0 ? shifted : shifted - 146_096) / 146_097
        let dayOfEra = shifted - era * 146_097
        let yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        let dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        let monthIndex = (5 * dayOfYear + 2) / 153
        let day = dayOfYear - (153 * monthIndex + 2) / 5 + 1
        let month = monthIndex < 10 ? monthIndex + 3 : monthIndex - 9
        let year = yearOfEra + era * 400 + (month <= 2 ? 1 : 0)
        return "\(padded(year, 4))-\(padded(month, 2))-\(padded(day, 2))T"
            + "\(padded(secondOfDay / 3_600, 2)):\(padded(secondOfDay / 60 % 60, 2)):\(padded(secondOfDay % 60, 2))Z"
    }

    private static func padded(_ value: Int64, _ width: Int) -> String {
        let digits = String(value)
        return String(repeating: "0", count: max(0, width - digits.count)) + digits
    }
}
