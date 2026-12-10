import Foundation
import SmokeDetectorCore
import XCTest

// What the audit of the dashboard round found in the logbook's storage (slice 4; findings A3 to A6). Failing until it
// is built:
// - A3: a file that cannot be READ is left alone (its logs are not lost); only one that cannot be DECODED is moved
//   aside. (The existing test `FileLogbookStoreTests.test_NFR_03_a_file_that_cannot_be_read_…` was changed with it.)
// - A4: `erase()` deletes everything of the user's logbook on the device: the file, the files moved aside, leftover
//   temporary files of the store; nothing of another user.
// - A5: a store that started empty because its file could not be decoded says so once (`takeLossNotice()`), and what
//   the app logs about it names no file and no user.
// - A6: `known` does not grow without bound: settled ids are pruned, and `remove` / `correct` still do the right thing.

/// A store that hands every call to an `InMemoryLogbookStore` and notes the erasures.
final class ErasureNotingStore: LogbookStore, @unchecked Sendable {
    let inner = InMemoryLogbookStore()
    private let erased = Locked(0)

    var erasures: Int { erased.value }

    func enqueue(_ item: LogItem, markKnown: Bool) async throws { try await inner.enqueue(item, markKnown: markKnown) }
    func remove(id: String) async throws { try await inner.remove(id: id) }
    func pendingCount() async throws -> Int { try await inner.pendingCount() }
    func lastSeq() async throws -> Int64? { try await inner.lastSeq() }
    func takeBatch(after: Int64, upTo: Int64, limit: Int) async throws -> [OutboxEntry] {
        try await inner.takeBatch(after: after, upTo: upTo, limit: limit)
    }
    func settle(removing seqs: [Int64], rejections: [Rejected]) async throws {
        try await inner.settle(removing: seqs, rejections: rejections)
    }
    func rejections() async throws -> [Rejected] { try await inner.rejections() }
    func dismissRejection(id: String) async throws { try await inner.dismissRejection(id: id) }
    func clear() async throws { try await inner.clear() }
    func erase() async throws {
        erased.withLock { $0 += 1 }
        try await inner.erase()
    }
    func takeLossNotice() async -> Bool { await inner.takeLossNotice() }
}

final class FileLogbookStorageAuditTests: XCTestCase {
    private var directory: URL!
    private let otherUser = "0193a000-0000-7000-8000-00000000b0b0"

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("logbook-audit-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
        for name in (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? [] {
            try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: directory.appendingPathComponent(name).path)
        }
        try? FileManager.default.removeItem(at: directory)
    }

    private func open(_ userId: String = storeOwner, onUnreadable: (@Sendable (URL) -> Void)? = nil) throws -> FileLogbookStore {
        try FileLogbookStore(userId: userId, directory: directory, onUnreadable: onUnreadable)
    }

    private func file(of userId: String = storeOwner) -> URL {
        FileLogbookStore.file(of: userId, in: directory)
    }

    private func log(_ number: Int, product: ProductType = .cigarette) -> LogItem {
        LogbookStoreContract.log(number, product: product)
    }

    private func names() throws -> [String] {
        try FileManager.default.contentsOfDirectory(atPath: directory.path).sorted()
    }

    /// The ids the file says the server may know.
    private func knownOnDisk() throws -> [String] {
        let written = try JSONSerialization.jsonObject(with: Data(contentsOf: file())) as? [String: Any]
        return try XCTUnwrap(written?["known"] as? [String], "the file has no list `known`")
    }

    // MARK: A3

    func test_NFR_03_a_file_that_could_not_be_read_once_still_has_its_logs_when_it_can_be_read_again() async throws {
        let first = try open()
        try await first.enqueue(log(1), markKnown: false)
        try await first.enqueue(log(2), markKnown: false)
        try FileManager.default.setAttributes([.posixPermissions: 0o000], ofItemAtPath: file().path)
        if FileManager.default.isReadableFile(atPath: file().path) {
            throw XCTSkip("running as root: file permissions do not stop a read here")
        }

        let refused = await failure { try self.open() }
        XCTAssertNotNil(refused, "the store opened a file it could not read as an empty logbook")
        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file().path)

        let again = try open()
        let pending = try await again.pendingCount()
        XCTAssertEqual(pending, 2, "the logs that waited are lost")
        XCTAssertEqual(try names().filter { $0.contains(".corrupt") }, [])
        let notice = await again.takeLossNotice()
        XCTAssertFalse(notice, "nothing was lost, yet the store says so")
    }

    // MARK: A4

    func test_NFR_03_erasing_deletes_the_file_the_files_moved_aside_and_leftover_temporary_files_of_this_user_only() async throws {
        let mine = file().lastPathComponent
        let theirs = file(of: otherUser).lastPathComponent
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)
        for name in ["\(mine).corrupt", "\(mine).corrupt-2", "\(mine).tmp-3F2A", "\(theirs)", "\(theirs).corrupt", "\(theirs).tmp-77"] {
            try Data("left over".utf8).write(to: directory.appendingPathComponent(name))
        }

        try await store.erase()

        XCTAssertEqual(try names(), [theirs, "\(theirs).corrupt", "\(theirs).tmp-77"].sorted())
        let pending = try await store.pendingCount()
        let kept = try await store.rejections()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(kept, [])
        // Nothing comes back with the next start.
        let again = try open()
        let afterRestart = try await again.pendingCount()
        XCTAssertEqual(afterRestart, 0)
    }

    func test_NFR_03_a_logbook_that_cannot_be_opened_can_still_be_erased() async throws {
        let mine = file().lastPathComponent
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)
        try Data("broken before".utf8).write(to: directory.appendingPathComponent("\(mine).corrupt"))
        try FileManager.default.setAttributes([.posixPermissions: 0o000], ofItemAtPath: file().path)

        try FileLogbookStore.erase(userId: storeOwner, directory: directory)

        XCTAssertEqual(try names(), [])
        // Erasing what is not there is no error.
        XCTAssertNoThrow(try FileLogbookStore.erase(userId: storeOwner, directory: directory))
    }

    func test_NFR_03_after_erasing_the_store_keeps_working_and_never_gives_a_sequence_number_twice() async throws {
        let store = try open()
        try await store.enqueue(log(1), markKnown: true)
        let before = try await store.lastSeq() ?? .max

        try await store.erase()
        try await store.enqueue(log(2), markKnown: false)

        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(batch.map(\.item.id), [log(2).id])
        XCTAssertGreaterThan(batch.first?.seq ?? 0, before)
    }

    // MARK: A5

    func test_NFR_03_a_store_that_lost_its_logs_says_so_once_and_a_good_file_says_nothing() async throws {
        try Data("{ not a logbook".utf8).write(to: file())

        let store = try open()

        let first = await store.takeLossNotice()
        let second = await store.takeLossNotice()
        XCTAssertTrue(first, "the store started empty without saying that logs were lost")
        XCTAssertFalse(second, "said twice")
        try await store.enqueue(log(1), markKnown: false)
        let again = try open()
        let afterRestart = await again.takeLossNotice()
        XCTAssertFalse(afterRestart)
    }

    func test_NFR_03_a_logbook_hands_on_the_notice_of_its_store() async throws {
        try Data("{ not a logbook".utf8).write(to: file())
        let device = Device()
        let logbook = Logbook(api: device.newAPI(device.newSession()), store: try open())

        let first = await logbook.takeLossNotice()
        let second = await logbook.takeLossNotice()

        XCTAssertTrue(first)
        XCTAssertFalse(second)
    }

    func test_NFR_06_what_the_app_logs_about_its_storage_names_no_file_and_no_user() {
        for report in StorageReport.allCases {
            let line = report.logLine
            XCTAssertFalse(line.trimmingCharacters(in: .whitespaces).isEmpty, "\(report) has no line")
            XCTAssertFalse(line.contains("/"), "\(report): a path")
            XCTAssertFalse(line.contains(".json"), "\(report): a file name")
            XCTAssertFalse(line.lowercased().contains("logbook-"), "\(report): a file name")
            XCTAssertNil(line.range(of: "[0-9a-f]{8}-[0-9a-f]{4}", options: .regularExpression), "\(report): an id")
        }
        XCTAssertNotEqual(StorageReport.logsLost.logLine, StorageReport.eraseFailed.logLine)
    }

    // MARK: A6

    func test_NFR_03_ids_that_are_settled_and_no_longer_pending_are_not_kept_as_known() async throws {
        let store = try open()
        for number in 1...3 {
            try await store.enqueue(log(number), markKnown: false)
        }
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(try knownOnDisk().count, 3, "a batch that left marks its ids as known")

        try await store.settle(removing: batch.map(\.seq), rejections: [])

        XCTAssertEqual(try knownOnDisk(), [], "settled ids stay known for ever")
    }

    func test_NFR_03_an_id_settled_while_its_correction_waits_stays_known_and_removing_it_sends_a_deletion() async throws {
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        // Corrected while its batch was on its way (not marked known by the correction itself).
        try await store.enqueue(log(1, product: .vape), markKnown: false)
        try await store.settle(removing: batch.map(\.seq), rejections: [])
        XCTAssertEqual(try knownOnDisk(), [log(1).id])

        try await store.remove(id: log(1).id)

        let left = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(left.map(\.item), [.deletion(of: log(1).id)])
    }
}

/// The same rules at the protocol (A4, A6), for each store.
extension LogbookStoreContract {
    func erasingLeavesNothing() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: true)
        try await store.settle(removing: [], rejections: [.deletion(of: Self.log(3).id, reason: .dayFinalized)])

        try await store.erase()

        let pending = try await store.pendingCount()
        let kept = try await store.rejections()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(kept, [])
        // What was known is forgotten too: a log of the same id now simply leaves the outbox again.
        try await store.enqueue(Self.log(1), markKnown: false)
        try await store.remove(id: Self.log(1).id)
        let after = try await store.pendingCount()
        XCTAssertEqual(after, 0, "a known id survived the erasure")
    }

    func aSettledIdIsStillDeletedByALaterRemove() async throws {
        // The audit: `remove` already queues a deletion when nothing is pending, so pruning `known` is safe.
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        try await store.settle(removing: batch.map(\.seq), rejections: [])

        try await store.remove(id: Self.log(1).id)

        let left = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(left.map(\.item), [.deletion(of: Self.log(1).id)])
    }

    func aCorrectionOfASettledIdIsDeletedWithADeletion() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        try await store.settle(removing: batch.map(\.seq), rejections: [])
        // `Logbook.correct` marks the id known again.
        try await store.enqueue(Self.log(1, product: .pipe), markKnown: true)

        try await store.remove(id: Self.log(1).id)

        let left = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(left.map(\.item), [.deletion(of: Self.log(1).id)])
    }

    func anIdSettledWhileANewerEntryWaitsStaysKnown() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        try await store.enqueue(Self.log(1, product: .vape), markKnown: false)
        try await store.settle(removing: batch.map(\.seq), rejections: [])

        try await store.remove(id: Self.log(1).id)

        let left = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(left.map(\.item), [.deletion(of: Self.log(1).id)], "the server may have the log, and no deletion was queued")
    }
}

final class InMemoryLogbookStoreAuditContractTests: XCTestCase {
    private let contract = LogbookStoreContract { InMemoryLogbookStore() }

    func test_FR_ACC_08_erasing_leaves_nothing() async throws { try await contract.erasingLeavesNothing() }
    func test_FR_LOG_03_a_settled_id_is_still_deleted_by_a_later_remove() async throws { try await contract.aSettledIdIsStillDeletedByALaterRemove() }
    func test_FR_LOG_03_a_correction_of_a_settled_id_is_deleted_with_a_deletion() async throws { try await contract.aCorrectionOfASettledIdIsDeletedWithADeletion() }
    func test_FR_LOG_03_an_id_settled_while_a_newer_entry_waits_stays_known() async throws { try await contract.anIdSettledWhileANewerEntryWaitsStaysKnown() }
}

final class FileLogbookStoreAuditContractTests: XCTestCase {
    private var directory: URL!

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("logbook-audit-contract-\(UUID().uuidString)", isDirectory: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: directory)
    }

    private var contract: LogbookStoreContract {
        let directory = directory!
        return LogbookStoreContract { try FileLogbookStore(userId: storeOwner, directory: directory) }
    }

    func test_FR_ACC_08_erasing_leaves_nothing() async throws { try await contract.erasingLeavesNothing() }
    func test_FR_LOG_03_a_settled_id_is_still_deleted_by_a_later_remove() async throws { try await contract.aSettledIdIsStillDeletedByALaterRemove() }
    func test_FR_LOG_03_a_correction_of_a_settled_id_is_deleted_with_a_deletion() async throws { try await contract.aCorrectionOfASettledIdIsDeletedWithADeletion() }
    func test_FR_LOG_03_an_id_settled_while_a_newer_entry_waits_stays_known() async throws { try await contract.anIdSettledWhileANewerEntryWaitsStaysKnown() }
}

final class LogbookEraseTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    func test_NFR_03_erasing_a_logbook_erases_its_store_and_leaves_nothing_waiting() async throws {
        let device = Device()
        let store = ErasureNotingStore()
        let logbook = Logbook(api: device.newAPI(device.newSession()), store: store)
        try await logbook.log(LogInput(productType: .cigarette))

        try await logbook.erase()

        XCTAssertEqual(store.erasures, 1)
        let pending = try await logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_an_answer_that_arrives_after_the_erasure_brings_nothing_back() async throws {
        let device = Device()
        let gate = Gate()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/logs/sync") { request in
            await gate.wait()
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                results = items.map { ["id": $0["id"] ?? .null, "status": "rejected", "reason": "day_finalized"] }
            }
            return Reply.json(["results": .array(results), "days": []])
        }
        let session = device.newSession()
        try await session.logIn(login)
        let store = ErasureNotingStore()
        let logbook = Logbook(api: device.newAPI(session), store: store)
        try await logbook.log(LogInput(productType: .cigarette))
        let syncing = Task { try await logbook.sync() }
        let sent = await eventually { device.transport.calls.contains("POST /logs/sync") }
        XCTAssertTrue(sent)

        try await logbook.erase()
        await gate.open()
        _ = try? await syncing.value

        let kept = try await logbook.rejections()
        let pending = try await logbook.pending()
        XCTAssertEqual(kept, [], "a refusal of before the erasure was kept")
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(store.erasures, 1)
    }
}
