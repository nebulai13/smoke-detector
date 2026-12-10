import Foundation
import SmokeDetectorCore
import XCTest

// The logbook's file store (the second audit, finding C2; HLD §6.5): what a file adds to the store contract
// (`LogbookStoreContractTests`): it survives a restart, the sequence never goes back, a failed write changes nothing,
// a file that cannot be read is moved aside instead of blocking the logbook for ever, and a file of an older build
// still opens. A "restart" is a new `FileLogbookStore` over the same directory.

final class FileLogbookStoreTests: XCTestCase {
    private var directory: URL!

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("logbook-file-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
        for name in (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? [] {
            try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: directory.appendingPathComponent(name).path)
        }
        try? FileManager.default.removeItem(at: directory)
    }

    private func open(_ onUnreadable: (@Sendable (URL) -> Void)? = nil) throws -> FileLogbookStore {
        try FileLogbookStore(userId: storeOwner, directory: directory, onUnreadable: onUnreadable)
    }

    private var file: URL {
        FileLogbookStore.file(of: storeOwner, in: directory)
    }

    private func log(_ number: Int) -> LogItem {
        LogbookStoreContract.log(number)
    }

    /// The files in the directory whose name says they were moved aside.
    private func movedAside() throws -> [String] {
        try FileManager.default.contentsOfDirectory(atPath: directory.path).filter { $0.contains(".corrupt") }.sorted()
    }

    /// Permissions only stop a user who is not root: skip when they do not.
    private func skipUnlessPermissionsHold(_ path: String) throws {
        if FileManager.default.isWritableFile(atPath: path) {
            throw XCTSkip("running as root: file permissions do not stop a write here")
        }
    }

    func test_NFR_03_what_the_file_holds_survives_a_restart() async throws {
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)
        try await store.enqueue(log(2), markKnown: true)
        try await store.settle(removing: [], rejections: [.deletion(of: log(3).id, reason: .dayFinalized)])

        let again = try open()

        let pending = try await again.pendingCount()
        let kept = try await again.rejections()
        XCTAssertEqual(pending, 2)
        XCTAssertEqual(kept, [.deletion(of: log(3).id, reason: .dayFinalized)])
        // What was known to the server is still known: removing log 2 sends its deletion, log 1 is simply dropped.
        try await again.remove(id: log(1).id)
        try await again.remove(id: log(2).id)
        let left = try await again.takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(left.map(\.item), [.deletion(of: log(2).id)])
    }

    func test_NFR_03_the_sequence_never_goes_back_also_after_clear_and_a_restart() async throws {
        let store = try open()
        for number in 1...3 {
            try await store.enqueue(log(number), markKnown: false)
        }
        let highest = try await store.lastSeq() ?? .max
        try await store.clear()

        let again = try open()
        try await again.enqueue(log(4), markKnown: false)
        let next = try await again.lastSeq() ?? 0
        XCTAssertGreaterThan(next, highest)
        try await again.clear()
        let third = try open()
        try await third.enqueue(log(5), markKnown: false)
        let last = try await third.lastSeq() ?? 0
        XCTAssertGreaterThan(last, next)
    }

    func test_NFR_03_a_write_that_fails_changes_nothing_in_memory_or_on_disk() async throws {
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)
        try FileManager.default.setAttributes([.posixPermissions: 0o400], ofItemAtPath: file.path)
        try FileManager.default.setAttributes([.posixPermissions: 0o500], ofItemAtPath: directory.path)
        try skipUnlessPermissionsHold(directory.path)

        let error = await failure { try await store.enqueue(self.log(2), markKnown: false) }

        XCTAssertNotNil(error, "a write the disk refused did not throw")
        let pending = try await store.pendingCount()
        XCTAssertEqual(pending, 1, "the refused log is in memory all the same")
        try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
        let again = try open()
        let onDisk = try await again.pendingCount()
        XCTAssertEqual(onDisk, 1)
    }

    func test_NFR_03_a_file_that_cannot_be_decoded_is_moved_aside_kept_and_reported_once_and_the_store_starts_empty() async throws {
        let garbage = Data("{ this is not a logbook".utf8)
        try garbage.write(to: file)
        let reported = Locked<[URL]>([])

        let store = try open { place in reported.withLock { $0.append(place) } }

        let pending = try await store.pendingCount()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(reported.value.count, 1, "reported \(reported.value.count) times")
        XCTAssertEqual(reported.value.first?.lastPathComponent, file.lastPathComponent + ".corrupt")
        XCTAssertEqual(try reported.value.first.map { try Data(contentsOf: $0) }, garbage, "the file was not kept as it was")
        // The store works, and the next start finds a good file and reports nothing.
        try await store.enqueue(log(1), markKnown: false)
        let again = try open { place in reported.withLock { $0.append(place) } }
        let afterRestart = try await again.pendingCount()
        XCTAssertEqual(afterRestart, 1)
        XCTAssertEqual(reported.value.count, 1)
    }

    // Changed in slice 4 (the audit of the dashboard round, A3). It was "a file that cannot be read is moved aside too"
    // and expected the store to start empty: a file that cannot be READ is not broken, its unsent logs may be fine, so
    // it is left alone and opening the store fails (the next open tries again). Only a file that cannot be decoded is
    // moved aside (the test above).
    func test_NFR_03_a_file_that_cannot_be_read_is_left_alone_and_opening_the_store_fails() async throws {
        try Data("{}".utf8).write(to: file)
        try FileManager.default.setAttributes([.posixPermissions: 0o000], ofItemAtPath: file.path)
        if FileManager.default.isReadableFile(atPath: file.path) {
            throw XCTSkip("running as root: file permissions do not stop a read here")
        }
        let reported = Locked(0)

        let error = await failure { try self.open { _ in reported.withLock { $0 += 1 } } }

        XCTAssertNotNil(error, "a store over a file it cannot read opened as if it were empty")
        XCTAssertEqual(reported.value, 0)
        XCTAssertEqual(try movedAside(), [])
        XCTAssertTrue(FileManager.default.fileExists(atPath: file.path), "the file is gone")
    }

    func test_NFR_03_a_file_moved_aside_is_never_overwritten_by_the_next_one() async throws {
        try Data("first broken file".utf8).write(to: file)
        _ = try open()
        try Data("second broken file".utf8).write(to: file)
        _ = try open()

        let kept = try movedAside().map { try String(contentsOf: directory.appendingPathComponent($0), encoding: .utf8) }
        XCTAssertEqual(Set(kept), ["first broken file", "second broken file"])
    }

    func test_NFR_12_a_file_of_an_older_build_without_a_field_added_later_still_opens() async throws {
        // Version 1 without `kept` (optional when read: absent is empty).
        let item = #"{"id":"\#(log(1).id)","smokedAt":"2026-12-02T08:00:00Z","productType":"cigarette","count":1}"#
        try Data(#"{"version":1,"outbox":[{"seq":4,"item":\#(item)}],"lastGivenSeq":4,"known":[]}"#.utf8).write(to: file)
        let reported = Locked(0)

        let store = try open { _ in reported.withLock { $0 += 1 } }

        let pending = try await store.pendingCount()
        let kept = try await store.rejections()
        let last = try await store.lastSeq()
        XCTAssertEqual(pending, 1)
        XCTAssertEqual(kept, [])
        XCTAssertEqual(last, 4)
        XCTAssertEqual(reported.value, 0, "a good old file was moved aside")
    }

    func test_NFR_12_a_file_without_a_version_reads_as_version_1() async throws {
        // What the uncompiled app store wrote: no `version`.
        let item = #"{"id":"\#(log(1).id)","smokedAt":"2026-12-02T08:00:00Z","productType":"cigarette","count":1}"#
        try Data(#"{"outbox":[{"seq":2,"item":\#(item)}],"lastGivenSeq":2,"known":["\#(log(1).id)"],"kept":[]}"#.utf8).write(to: file)

        let store = try open()

        let pending = try await store.pendingCount()
        XCTAssertEqual(pending, 1)
        try await store.enqueue(log(2), markKnown: false)
        let last = try await store.lastSeq()
        XCTAssertEqual(last, 3)
    }

    func test_NFR_12_the_file_says_its_version() async throws {
        let store = try open()
        try await store.enqueue(log(1), markKnown: false)

        let written = try JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any]

        XCTAssertEqual(written?["version"] as? Int, FileLogbookStore.fileVersion)
        XCTAssertEqual(FileLogbookStore.fileVersion, 1)
        for member in ["outbox", "lastGivenSeq", "known", "kept"] {
            XCTAssertNotNil(written?[member], "the file has no \(member)")
        }
    }

    func test_NFR_03_a_logbook_over_the_file_sends_after_a_restart_what_waited_before_it() async throws {
        let device = Device()
        let sent = Locked<[JSONValue]>([])
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/logs/sync") { request in
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                sent.withLock { $0 += items }
                results = items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }
            }
            return Reply.json(["results": .array(results), "days": []])
        }
        let session = device.newSession()
        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
        let first = Logbook(api: device.newAPI(session), store: try open())
        let made = try await first.log(LogInput(productType: .rolled))

        let again = Logbook(api: device.newAPI(session), store: try open())
        let outcome = try await again.sync()

        XCTAssertEqual(outcome.accepted, 1)
        XCTAssertEqual(sent.value.compactMap { if case let .string(id)? = $0["id"] { id } else { nil } }, [made.id])
        let left = try await again.pending()
        XCTAssertEqual(left, 0)
    }
}
