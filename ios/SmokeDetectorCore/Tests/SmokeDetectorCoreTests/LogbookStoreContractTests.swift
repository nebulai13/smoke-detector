import Foundation
import SmokeDetectorCore
import XCTest

// What every `LogbookStore` must do (the protocol's comments, which `LogbookTests` relies on through `Logbook`), as one
// list of checks that each store runs: `InMemoryLogbookStore` (the tests') and `FileLogbookStore` (the app's). Written
// after the second audit (finding C2): the file store had no tests in the repository. `LogbookTests` is not changed:
// it keeps testing `Logbook` over the in-memory store, and these checks make sure the file store behaves the same at
// the protocol, where `Logbook` meets it.

/// The user whose logbook the file stores of the tests hold.
let storeOwner = "0193a000-0000-7000-8000-00000000000a"

/// The checks, for a store made by `make`.
struct LogbookStoreContract {
    let make: () async throws -> any LogbookStore

    static func log(_ number: Int, product: ProductType = .cigarette) -> LogItem {
        LogItem(id: "0193a000-0000-7000-8000-\(String(format: "%012d", number))", smokedAt: "2026-12-02T08:00:00Z", productType: product, count: 1)
    }

    func entriesAreAppendedWithRisingSequenceNumbers() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        try await store.enqueue(Self.log(2), markKnown: false)

        let pending = try await store.pendingCount()
        let last = try await store.lastSeq()
        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(pending, 2)
        XCTAssertEqual(all.map(\.item.id), [Self.log(1).id, Self.log(2).id])
        guard all.count == 2 else {
            return XCTFail("two entries, not \(all.count)")
        }
        XCTAssertLessThan(all[0].seq, all[1].seq)
        XCTAssertEqual(last, all.last?.seq)
    }

    func anEntryOfAnIdReplacesWhatWasPendingForItWithAHigherSequenceNumber() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        try await store.enqueue(Self.log(2), markKnown: false)
        let before = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        try await store.enqueue(Self.log(1, product: .vape), markKnown: false)

        let after = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(after.map(\.item.id), [Self.log(2).id, Self.log(1).id])
        XCTAssertEqual(after.last?.item.productType, .vape)
        XCTAssertGreaterThan(after.last?.seq ?? 0, before.map(\.seq).max() ?? .max)
    }

    func removingALogThatNeverWentOutDropsIt() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)

        try await store.remove(id: Self.log(1).id)

        let pending = try await store.pendingCount()
        XCTAssertEqual(pending, 0)
    }

    func removingALogThatWasTakenForSendingQueuesADeletion() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        _ = try await store.takeBatch(after: 0, upTo: .max, limit: 10)

        try await store.remove(id: Self.log(1).id)

        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(all.map(\.item), [.deletion(of: Self.log(1).id)])
    }

    func removingALogNothingIsPendingForQueuesADeletion() async throws {
        // A log of another device, or one this device sent and settled long ago.
        let store = try await make()

        try await store.remove(id: Self.log(7).id)

        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(all.map(\.item), [.deletion(of: Self.log(7).id)])
    }

    func removingTwiceQueuesOneDeletion() async throws {
        let store = try await make()
        try await store.remove(id: Self.log(1).id)
        let first = try await store.takeBatch(after: 0, upTo: .max, limit: 10)

        try await store.remove(id: Self.log(1).id)

        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(all, first)
    }

    func aCorrectionMarkedKnownIsDeletedWithADeletion() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: true)

        try await store.remove(id: Self.log(1).id)

        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(all.map(\.item), [.deletion(of: Self.log(1).id)])
    }

    func aBatchKeepsToItsBoundsOldestFirst() async throws {
        let store = try await make()
        for number in 1...5 {
            try await store.enqueue(Self.log(number), markKnown: false)
        }
        let all = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        guard all.count == 5 else {
            return XCTFail("five entries, not \(all.count)")
        }

        let middle = try await store.takeBatch(after: all[0].seq, upTo: all[3].seq, limit: 2)

        XCTAssertEqual(middle, Array(all[1...2]))
    }

    func settlingRemovesTheSettledEntriesAndKeepsTheRejectionsByIdButNotAReplacedEntry() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: false)
        try await store.enqueue(Self.log(2), markKnown: false)
        let batch = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        // Log 2 is corrected while its batch is on its way: the correction has another seq and stays.
        try await store.enqueue(Self.log(2, product: .pipe), markKnown: true)
        let refused = Rejected(Log(id: Self.log(1).id, smokedAt: "2026-12-02T08:00:00Z", productType: .cigarette, count: 1), reason: .dayFinalized)

        try await store.settle(removing: batch.map(\.seq), rejections: [refused])
        try await store.settle(removing: [], rejections: [Rejected(id: refused.id, log: refused.log, reason: .dayFull)])

        let left = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        let kept = try await store.rejections()
        XCTAssertEqual(left.map(\.item.productType), [.pipe])
        XCTAssertEqual(kept.map(\.reason), [.dayFull])
    }

    func rejectionsAreKeptInOrderUntilDismissed() async throws {
        let store = try await make()
        try await store.settle(removing: [], rejections: [.deletion(of: Self.log(1).id, reason: .dayFinalized), .deletion(of: Self.log(2).id, reason: .notYours)])

        try await store.dismissRejection(id: Self.log(1).id)

        let kept = try await store.rejections()
        XCTAssertEqual(kept, [.deletion(of: Self.log(2).id, reason: .notYours)])
    }

    func clearingLeavesNothingAndNeverGivesASequenceNumberAgain() async throws {
        let store = try await make()
        try await store.enqueue(Self.log(1), markKnown: true)
        try await store.settle(removing: [], rejections: [.deletion(of: Self.log(3).id, reason: .dayFinalized)])
        let before = try await store.lastSeq() ?? 0

        try await store.clear()

        let pending = try await store.pendingCount()
        let kept = try await store.rejections()
        let last = try await store.lastSeq()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(kept, [])
        XCTAssertNil(last)
        // The next entry gets a sequence number above every one given before the clear.
        try await store.enqueue(Self.log(2), markKnown: false)
        let next = try await store.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertGreaterThan(next.first?.seq ?? 0, before)
    }
}

final class InMemoryLogbookStoreContractTests: XCTestCase {
    private let contract = LogbookStoreContract { InMemoryLogbookStore() }

    func test_NFR_03_entries_are_appended_with_rising_sequence_numbers() async throws { try await contract.entriesAreAppendedWithRisingSequenceNumbers() }
    func test_FR_LOG_03_an_entry_of_an_id_replaces_what_was_pending_for_it() async throws { try await contract.anEntryOfAnIdReplacesWhatWasPendingForItWithAHigherSequenceNumber() }
    func test_FR_LOG_03_removing_a_log_that_never_went_out_drops_it() async throws { try await contract.removingALogThatNeverWentOutDropsIt() }
    func test_FR_LOG_03_removing_a_log_that_was_taken_for_sending_queues_a_deletion() async throws { try await contract.removingALogThatWasTakenForSendingQueuesADeletion() }
    func test_FR_LOG_03_removing_a_log_nothing_is_pending_for_queues_a_deletion() async throws { try await contract.removingALogNothingIsPendingForQueuesADeletion() }
    func test_FR_LOG_03_removing_twice_queues_one_deletion() async throws { try await contract.removingTwiceQueuesOneDeletion() }
    func test_FR_LOG_03_a_correction_marked_known_is_deleted_with_a_deletion() async throws { try await contract.aCorrectionMarkedKnownIsDeletedWithADeletion() }
    func test_NFR_03_a_batch_keeps_to_its_bounds_oldest_first() async throws { try await contract.aBatchKeepsToItsBoundsOldestFirst() }
    func test_FR_LOG_07_settling_keeps_rejections_by_id_and_not_a_replaced_entry() async throws { try await contract.settlingRemovesTheSettledEntriesAndKeepsTheRejectionsByIdButNotAReplacedEntry() }
    func test_FR_LOG_07_rejections_are_kept_in_order_until_dismissed() async throws { try await contract.rejectionsAreKeptInOrderUntilDismissed() }
    func test_FR_ACC_08_clearing_leaves_nothing_and_never_gives_a_sequence_number_again() async throws { try await contract.clearingLeavesNothingAndNeverGivesASequenceNumberAgain() }
}

final class FileLogbookStoreContractTests: XCTestCase {
    private var directory: URL!

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("logbook-contract-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: directory)
    }

    private var contract: LogbookStoreContract {
        let directory = directory!
        return LogbookStoreContract { try FileLogbookStore(userId: storeOwner, directory: directory) }
    }

    func test_NFR_03_entries_are_appended_with_rising_sequence_numbers() async throws { try await contract.entriesAreAppendedWithRisingSequenceNumbers() }
    func test_FR_LOG_03_an_entry_of_an_id_replaces_what_was_pending_for_it() async throws { try await contract.anEntryOfAnIdReplacesWhatWasPendingForItWithAHigherSequenceNumber() }
    func test_FR_LOG_03_removing_a_log_that_never_went_out_drops_it() async throws { try await contract.removingALogThatNeverWentOutDropsIt() }
    func test_FR_LOG_03_removing_a_log_that_was_taken_for_sending_queues_a_deletion() async throws { try await contract.removingALogThatWasTakenForSendingQueuesADeletion() }
    func test_FR_LOG_03_removing_a_log_nothing_is_pending_for_queues_a_deletion() async throws { try await contract.removingALogNothingIsPendingForQueuesADeletion() }
    func test_FR_LOG_03_removing_twice_queues_one_deletion() async throws { try await contract.removingTwiceQueuesOneDeletion() }
    func test_FR_LOG_03_a_correction_marked_known_is_deleted_with_a_deletion() async throws { try await contract.aCorrectionMarkedKnownIsDeletedWithADeletion() }
    func test_NFR_03_a_batch_keeps_to_its_bounds_oldest_first() async throws { try await contract.aBatchKeepsToItsBoundsOldestFirst() }
    func test_FR_LOG_07_settling_keeps_rejections_by_id_and_not_a_replaced_entry() async throws { try await contract.settlingRemovesTheSettledEntriesAndKeepsTheRejectionsByIdButNotAReplacedEntry() }
    func test_FR_LOG_07_rejections_are_kept_in_order_until_dismissed() async throws { try await contract.rejectionsAreKeptInOrderUntilDismissed() }
    func test_FR_ACC_08_clearing_leaves_nothing_and_never_gives_a_sequence_number_again() async throws { try await contract.clearingLeavesNothingAndNeverGivesASequenceNumberAgain() }
}
