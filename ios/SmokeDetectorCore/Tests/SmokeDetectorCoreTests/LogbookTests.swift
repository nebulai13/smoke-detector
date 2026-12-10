import Foundation
import SmokeDetectorCore
import XCTest

// Offline-first logging (HLD §5.1, FR-LOG-01 to -03, -07, NFR-03), ported from
// `web/src/core/logging/logbook.test.ts`, one test per web test, in the same order: a log is stored on the device
// first and sent when there is a connection. Nothing the user logged is lost, and nothing is sent twice in a way
// that could count twice.
//
// Storage: `InMemoryLogbookStore` in place of IndexedDB (the app's SwiftData store cannot run on Linux).
// Dropped: "NFR-03: two tabs take turns, so an old item cannot overtake its correction" (no tabs, no Web Locks).

private let now = "2026-11-17T12:00:00Z"
private let day = Day(date: "2026-11-17", count: 1, limit: 9, remaining: 8, checkedIn: false, status: .provisional)
private let dayJSON: JSONValue = ["date": "2026-11-17", "count": 1, "limit": 9, "remaining": 8, "checkedIn": false, "status": "provisional"]

/// The id of the n-th log of a test logbook.
private func id(_ number: Int) -> String {
    "00000000-0000-4000-8000-\(String(repeating: "0", count: 12 - String(number).count))\(number)"
}

/// The items of a `POST /logs/sync`.
private func items(of request: HTTPRequest) -> [JSONValue] {
    if case let .array(items)? = body(of: request)?["items"] {
        return items
    }
    return []
}

private func itemId(_ item: JSONValue) -> String {
    if case let .string(id)? = item["id"] {
        return id
    }
    return ""
}

/// The answer of a server that accepts every item.
private func acceptAll(_ items: [JSONValue], days: [JSONValue] = [dayJSON]) -> HTTPResponse {
    Reply.json(["results": .array(items.map { ["id": .string(itemId($0)), "status": "accepted"] }), "days": .array(days)])
}

/// What a test logbook is made of.
private struct Given {
    let logbook: Logbook
    let store: InMemoryLogbookStore
    let device: Device
    let session: Session
    let clock: Locked<Date>
    /// The items of every `POST /logs/sync`, in order.
    let batches: Locked<[[JSONValue]]>

    func travel(to text: String) {
        clock.value = instant(text)
    }
}

final class LogbookTests: XCTestCase {
    /// A logbook on an empty store, whose ids are "…0001", "…0002", … and whose clock stands still.
    private func givenALogbook(
        timeout: Duration = .seconds(30),
        _ answer: (@Sendable ([JSONValue]) async throws -> HTTPResponse)? = nil
    ) async throws -> Given {
        let device = Device()
        let batches = Locked<[[JSONValue]]>([])
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/logs/sync") { request in
            let sent = items(of: request)
            batches.withLock { $0.append(sent) }
            return try await answer?(sent) ?? acceptAll(sent)
        }
        let session = device.newSession()
        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
        let store = InMemoryLogbookStore()
        let clock = Locked(instant(now))
        let nextId = Locked(0)
        let logbook = Logbook(
            api: device.newAPI(session, timeout: timeout),
            store: store,
            now: { clock.value },
            newId: {
                id(nextId.withLock { number -> Int in
                    number += 1
                    return number
                })
            }
        )
        return Given(logbook: logbook, store: store, device: device, session: session, clock: clock, batches: batches)
    }

    func test_FR_LOG_02_a_log_is_stored_on_the_device_at_once_with_an_id_of_its_own_and_the_time_of_now() async throws {
        let given = try await givenALogbook()

        let logged = try await given.logbook.log(LogInput(productType: .rolled))

        XCTAssertEqual(logged, Log(id: id(1), smokedAt: "2026-11-17T12:00:00Z", productType: .rolled, count: 1))
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 1)
        // Nothing was sent yet: logging never waits for the network.
        XCTAssertEqual(given.batches.value, [])
    }

    func test_FR_LOG_03_a_log_can_be_back_dated_and_can_count_several_sessions() async throws {
        let given = try await givenALogbook()

        let logged = try await given.logbook.log(LogInput(productType: .shisha, count: 3, smokedAt: instant("2026-11-16T21:30:15.250Z")))

        XCTAssertEqual(logged, Log(id: id(1), smokedAt: "2026-11-16T21:30:15Z", productType: .shisha, count: 3))
    }

    func test_NFR_03_a_sync_sends_what_is_pending_oldest_first_and_forgets_what_the_server_accepted() async throws {
        let given = try await givenALogbook()
        try await given.logbook.log(LogInput(productType: .cigarette))
        given.travel(to: "2026-11-17T12:05:00Z")
        try await given.logbook.log(LogInput(productType: .vape, count: 2))

        let outcome = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [[
            ["id": .string(id(1)), "smokedAt": "2026-11-17T12:00:00Z", "productType": "cigarette", "count": 1],
            ["id": .string(id(2)), "smokedAt": "2026-11-17T12:05:00Z", "productType": "vape", "count": 2],
        ]])
        XCTAssertEqual(outcome, SyncOutcome(status: .synced, accepted: 2, rejected: [], days: [day]))
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_with_nothing_pending_a_sync_sends_nothing() async throws {
        let given = try await givenALogbook()

        let outcome = try await given.logbook.sync()

        XCTAssertEqual(outcome, SyncOutcome(status: .synced, accepted: 0, rejected: [], days: []))
        XCTAssertEqual(given.batches.value, [])
    }

    func test_NFR_03_without_a_connection_everything_stays_pending_and_is_sent_by_the_next_sync_unchanged() async throws {
        let online = Locked(false)
        let given = try await givenALogbook { items in
            guard online.value else {
                throw ConnectionLost()
            }
            return acceptAll(items)
        }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let offline = try await given.logbook.sync()
        online.value = true
        let later = try await given.logbook.sync()

        XCTAssertEqual(offline, SyncOutcome(status: .offline, accepted: 0, rejected: [], days: []))
        XCTAssertEqual(later.status, .synced)
        XCTAssertEqual(later.accepted, 1)
        // The same item with the same id both times: the server stores it once.
        let batches = given.batches.value
        XCTAssertEqual(batches.count, 2)
        XCTAssertEqual(batches.first, batches.last)
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_what_is_pending_survives_a_restart_of_the_app() async throws {
        // Adapted: the web closes and reopens the IndexedDB database. Here a new logbook (and a new session) is made
        // over the same store; that the app's SwiftData store survives a real restart cannot be tested on Linux.
        let given = try await givenALogbook()
        try await given.logbook.log(LogInput(productType: .cigarette))

        let session = given.device.newSession()
        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
        let again = Logbook(api: given.device.newAPI(session), store: given.store, now: { instant(now) }, newId: { id(99) })

        let pending = try await again.pending()
        XCTAssertEqual(pending, 1)
        _ = try await again.sync()
        XCTAssertEqual(given.batches.value, [[["id": .string(id(1)), "smokedAt": "2026-11-17T12:00:00Z", "productType": "cigarette", "count": 1]]])
    }

    func test_FR_LOG_07_a_log_the_server_refuses_leaves_the_outbox_and_is_kept_with_its_reason_for_the_user_to_see() async throws {
        let given = try await givenALogbook { items in
            Reply.json([
                "results": .array(items.map {
                    itemId($0) == id(1)
                        ? ["id": .string(itemId($0)), "status": "rejected", "reason": "day_finalized"]
                        : ["id": .string(itemId($0)), "status": "accepted"]
                }),
                "days": [dayJSON],
            ])
        }
        let refused = try await given.logbook.log(LogInput(productType: .pipe, count: 2, smokedAt: instant("2026-11-10T10:00:00Z")))
        try await given.logbook.log(LogInput(productType: .cigarette))

        let outcome = try await given.logbook.sync()

        XCTAssertEqual(outcome, SyncOutcome(status: .synced, accepted: 1, rejected: [Rejected(refused, reason: .dayFinalized)], days: [day]))
        // It will be refused every time: sending it again would be pointless.
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
        let kept = try await given.logbook.rejections()
        XCTAssertEqual(kept, [Rejected(refused, reason: .dayFinalized)])

        try await given.logbook.dismissRejection(id: id(1))

        let afterwards = try await given.logbook.rejections()
        XCTAssertEqual(afterwards, [])
    }

    func test_FR_LOG_03_a_log_that_was_sent_is_deleted_by_sending_its_id_as_deleted() async throws {
        let given = try await givenALogbook()
        try await given.logbook.log(LogInput(productType: .cigarette))
        _ = try await given.logbook.sync()

        try await given.logbook.remove(id: id(1))
        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value.dropFirst().first, [["id": .string(id(1)), "deleted": true]])
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_FR_LOG_03_a_log_that_was_never_sent_is_simply_taken_out_of_the_outbox() async throws {
        let given = try await givenALogbook()
        try await given.logbook.log(LogInput(productType: .cigarette))
        try await given.logbook.log(LogInput(productType: .vape))

        try await given.logbook.remove(id: id(1))
        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [[["id": .string(id(2)), "smokedAt": "2026-11-17T12:00:00Z", "productType": "vape", "count": 1]]])
    }

    func test_FR_LOG_03_a_correction_of_a_log_replaces_what_is_pending_for_its_id_or_is_sent_as_a_new_item_for_it() async throws {
        let given = try await givenALogbook()
        try await given.logbook.log(LogInput(productType: .cigarette))

        // Not sent yet: the pending item itself is corrected.
        try await given.logbook.correct(id: id(1), productType: .cigar, count: 2, smokedAt: instant("2026-11-17T11:00:00Z"))
        _ = try await given.logbook.sync()
        // Sent already: the correction goes out as an item with the same id.
        try await given.logbook.correct(id: id(1), productType: .cigar, count: 3, smokedAt: instant("2026-11-17T11:00:00Z"))
        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [
            [["id": .string(id(1)), "smokedAt": "2026-11-17T11:00:00Z", "productType": "cigar", "count": 2]],
            [["id": .string(id(1)), "smokedAt": "2026-11-17T11:00:00Z", "productType": "cigar", "count": 3]],
        ])
    }

    func test_FR_LOG_02_more_than_200_pending_items_go_out_in_batches_of_200_in_order() async throws {
        let given = try await givenALogbook()
        for _ in 1...205 {
            try await given.logbook.log(LogInput(productType: .cigarette))
        }

        let outcome = try await given.logbook.sync()

        let batches = given.batches.value
        XCTAssertEqual(batches.map(\.count), [200, 5])
        XCTAssertEqual(batches.first.map { itemId($0[0]) }, id(1))
        XCTAssertEqual(batches.last.map { itemId($0[4]) }, id(205))
        XCTAssertEqual(outcome.status, .synced)
        XCTAssertEqual(outcome.accepted, 205)
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_two_syncs_at_the_same_moment_are_one_nothing_is_sent_twice() async throws {
        let given = try await givenALogbook { items in
            try await Task.sleep(for: .milliseconds(20))
            return acceptAll(items)
        }
        try await given.logbook.log(LogInput(productType: .cigarette))

        async let first = given.logbook.sync()
        async let second = given.logbook.sync()
        let outcomes = try await [first, second]

        XCTAssertEqual(given.batches.value.count, 1)
        XCTAssertEqual(outcomes[0], outcomes[1])
    }

    func test_NFR_03_a_log_made_while_a_sync_is_on_its_way_stays_pending_for_the_next_one() async throws {
        let inFlight = Locked<Logbook?>(nil)
        let given = try await givenALogbook { items in
            // The user taps "+1" again while the request is in the air.
            if let logbook = inFlight.withLock({ value -> Logbook? in
                defer { value = nil }
                return value
            }) {
                try await logbook.log(LogInput(productType: .vape))
            }
            return acceptAll(items)
        }
        inFlight.value = given.logbook
        try await given.logbook.log(LogInput(productType: .cigarette))

        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [[["id": .string(id(1)), "smokedAt": "2026-11-17T12:00:00Z", "productType": "cigarette", "count": 1]]])
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_03_a_failure_of_the_server_keeps_everything_pending_and_is_passed_on() async throws {
        let given = try await givenALogbook { _ in Reply.problem(503, "service_unavailable") }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let error = await failure { try await given.logbook.sync() }

        XCTAssertEqual((error as? APIProblem)?.status, 503, "\(String(describing: error))")
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 1)
    }

    func test_FR_ACC_08_clearing_the_logbook_leaves_nothing_of_the_user_on_the_device() async throws {
        let given = try await givenALogbook { items in
            Reply.json(["results": .array(items.map { ["id": .string(itemId($0)), "status": "rejected", "reason": "in_future"] }), "days": []])
        }
        try await given.logbook.log(LogInput(productType: .cigarette))
        _ = try await given.logbook.sync()
        try await given.logbook.log(LogInput(productType: .cigarette))

        try await given.logbook.clear()

        let pending = try await given.logbook.pending()
        let rejections = try await given.logbook.rejections()
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(rejections, [])
    }

    func test_NFR_03_what_the_server_answered_before_the_connection_broke_is_not_thrown_away() async throws {
        let requests = Locked(0)
        let given = try await givenALogbook { items in
            let number = requests.withLock { count -> Int in
                count += 1
                return count
            }
            guard number == 1 else {
                throw ConnectionLost()
            }
            return acceptAll(items)
        }
        for _ in 1...205 {
            try await given.logbook.log(LogInput(productType: .cigarette))
        }

        let outcome = try await given.logbook.sync()

        XCTAssertEqual(outcome, SyncOutcome(status: .offline, accepted: 200, rejected: [], days: [day]))
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 5)
    }

    func test_NFR_03_an_answer_that_is_not_what_the_contract_says_keeps_everything_pending() async throws {
        let given = try await givenALogbook { _ in Reply.json([:]) }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let error = await failure { try await given.logbook.sync() }

        XCTAssertEqual((error as? APIProblem)?.type, APIProblem.unexpectedResponse, "\(String(describing: error))")
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_03_a_log_the_server_could_never_take_is_refused_when_it_is_made_not_when_it_blocks_the_outbox() async throws {
        let given = try await givenALogbook()
        let year10000 = Date(timeIntervalSince1970: 253_402_300_800) // +010000-01-01T00:00:00Z
        let yearMinus1 = Date(timeIntervalSince1970: -62_198_755_200) // -000001-01-01T00:00:00Z
        let noNumber = Date(timeIntervalSince1970: .nan)

        for smokedAt in [year10000, yearMinus1, noNumber] {
            let error = await failure { try await given.logbook.log(LogInput(productType: .cigarette, smokedAt: smokedAt)) }
            XCTAssertTrue(error is InvalidLog, "\(smokedAt): \(String(describing: error))")
        }
        // The web test also tries 1.5: a count is an `Int` here, so that case cannot be written.
        for count in [0, 51] {
            let error = await failure { try await given.logbook.log(LogInput(productType: .cigarette, count: count)) }
            XCTAssertTrue(error is InvalidLog, "\(count): \(String(describing: error))")
        }

        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_FR_LOG_03_a_log_that_is_deleted_while_it_is_being_sent_does_not_stay_on_the_server() async throws {
        // A server that applies what it gets, in the order it gets it. A deleted log stays deleted.
        let stored = Locked<[String: String]>([:])
        let apply: @Sendable ([JSONValue]) async throws -> HTTPResponse = { items in
            stored.withLock { logs in
                for item in items {
                    let key = itemId(item)
                    if item["deleted"] == true {
                        if logs[key] != nil {
                            logs[key] = "deleted"
                        }
                    } else if logs[key] != "deleted" {
                        logs[key] = "live"
                    }
                }
            }
            return acceptAll(items)
        }

        for removeFirst in [false, true] {
            stored.value = [:]
            let given = try await givenALogbook(apply)
            let log = try await given.logbook.log(LogInput(productType: .cigarette))

            // The user deletes the log at the very moment the outbox goes out.
            if removeFirst {
                async let removing: Void = given.logbook.remove(id: log.id)
                async let syncing = given.logbook.sync()
                _ = try await (removing, syncing)
            } else {
                async let syncing = given.logbook.sync()
                async let removing: Void = given.logbook.remove(id: log.id)
                _ = try await (syncing, removing)
            }
            _ = try await given.logbook.sync()

            XCTAssertNotEqual(stored.value[log.id], "live", removeFirst ? "removed first" : "sync first")
            let pending = try await given.logbook.pending()
            XCTAssertEqual(pending, 0, removeFirst ? "removed first" : "sync first")
        }
    }

    // Dropped: "NFR-03: two tabs take turns, so an old item cannot overtake its correction" (no tabs on iOS; one
    // logbook per user per process, see `Services.logbook(for:)`).

    func test_FR_ACC_08_every_user_has_a_logbook_of_their_own_on_the_device() async throws {
        // Adapted: the web names an IndexedDB database after the user; here `Services` asks for a store per user.
        let anna = "00000000-0000-7000-8000-000000000001"
        let bob = "00000000-0000-7000-8000-000000000002"
        let device = Device()
        let sent = Locked(0)
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/logs/sync") { request in
            sent.withLock { $0 += 1 }
            return acceptAll(items(of: request))
        }
        let opened = Locked<[String]>([])
        let services = Services(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: device.flags) { userId in
            opened.withLock { $0.append(userId) }
            return InMemoryLogbookStore()
        }
        try await services.session.logIn(LogInRequest(email: "bob@example.org", password: "pw"))
        let annas = try services.logbook(for: anna)
        let bobs = try services.logbook(for: bob)

        try await annas.log(LogInput(productType: .cigarette))

        // What Anna has not sent yet is not Bob's to send, also on a shared device.
        XCTAssertEqual(opened.value, [anna, bob])
        let bobsPending = try await bobs.pending()
        XCTAssertEqual(bobsPending, 0)
        _ = try await bobs.sync()
        XCTAssertEqual(sent.value, 0)
        let annasPending = try await annas.pending()
        XCTAssertEqual(annasPending, 1)
        // The same logbook for the same user, so that its syncs take turns.
        XCTAssertTrue(try services.logbook(for: anna) === annas)
        XCTAssertEqual(opened.value, [anna, bob])
    }

    func test_FR_LOG_03_a_log_this_device_only_corrected_is_known_to_the_server_so_deleting_it_sends_the_deletion() async throws {
        let given = try await givenALogbook()
        // A log from another device, shown from the server and corrected here.
        try await given.logbook.correct(id: id(77), productType: .cigarette, count: 2, smokedAt: instant(now))

        try await given.logbook.remove(id: id(77))
        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [[["id": .string(id(77)), "deleted": true]]])
    }

    func test_FR_LOG_03_deleting_the_same_log_twice_still_sends_the_deletion() async throws {
        let given = try await givenALogbook()

        // A double tap on "delete" for a log the server has.
        try await given.logbook.remove(id: id(77))
        try await given.logbook.remove(id: id(77))
        _ = try await given.logbook.sync()

        XCTAssertEqual(given.batches.value, [[["id": .string(id(77)), "deleted": true]]])
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_a_sync_whose_request_hangs_gives_up_as_offline_and_does_not_block_the_next_sync() async throws {
        let hang = Locked(true)
        let given = try await givenALogbook(timeout: .milliseconds(40)) { items in
            if hang.value {
                return try await Reply.hang()
            }
            return acceptAll(items)
        }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let stalled = try await given.logbook.sync()
        hang.value = false
        let later = try await given.logbook.sync()

        XCTAssertEqual(stalled, SyncOutcome(status: .offline, accepted: 0, rejected: [], days: []))
        XCTAssertEqual(later.status, .synced)
        XCTAssertEqual(later.accepted, 1)
        XCTAssertEqual(given.batches.value.count, 2, "the stalled request and the one that went through")
    }

    // New on the native client.

    func test_FR_LOG_02_a_log_gets_a_UUIDv7_made_on_the_device_from_the_time_it_is_logged() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
        let logbook = Logbook(api: device.newAPI(session), store: InMemoryLogbookStore(), now: { instant(now) })

        let first = try await logbook.log(LogInput(productType: .cigarette))
        let second = try await logbook.log(LogInput(productType: .cigarette))

        let pattern = #"^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"#
        for logged in [first, second] {
            XCTAssertNotNil(logged.id.range(of: pattern, options: .regularExpression), logged.id)
            // The first 48 bits are the Unix time in milliseconds (RFC 9562).
            let milliseconds = UInt64(instant(now).timeIntervalSince1970 * 1000)
            let prefix = String(logged.id.replacingOccurrences(of: "-", with: "").prefix(12))
            XCTAssertEqual(UInt64(prefix, radix: 16), milliseconds, logged.id)
        }
        XCTAssertNotEqual(first.id, second.id)
    }

    func test_FR_ACC_08_a_logbook_sends_nothing_with_the_token_of_another_user_and_keeps_its_logs() async throws {
        let anna = "0193a000-0000-7000-8000-00000000000a"
        let bob = "0193a000-0000-7000-8000-00000000000b"
        let device = Device(refreshToken: "refresh-0")
        // Bob's session: the token names him.
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: tokenFor(bob))) }
        let services = Services(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: device.flags) { _ in
            InMemoryLogbookStore()
        }
        _ = try await services.session.restore()
        let annas = try services.logbook(for: anna)
        try await annas.log(LogInput(productType: .cigarette))

        let error = await failure { try await annas.sync() }

        XCTAssertTrue(error is WrongAccountError, "\(String(describing: error))")
        XCTAssertEqual(device.transport.calls, ["POST /auth/refresh"])
        let pending = try await annas.pending()
        XCTAssertEqual(pending, 1)
    }

    // Audit finding 8: `clear()` and the run of `sync()` that began before it, and answers of a newer server.

    func test_NFR_03_a_sync_after_clear_does_not_join_the_run_from_before_and_sends_the_new_log() async throws {
        let gate = Gate()
        let firstRequest = Locked(true)
        let asked = Locked(false)
        let given = try await givenALogbook { items in
            if firstRequest.withLock({ value -> Bool in
                defer { value = false }
                return value
            }) {
                asked.value = true
                await gate.wait()
            }
            return acceptAll(items)
        }
        try await given.logbook.log(LogInput(productType: .cigarette))
        let stale = Task { try await given.logbook.sync() }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the first sync sent nothing")

        // A logout and a new login (or simply a clear), then a new log, while the old request is still in the air.
        try await given.logbook.clear()
        let fresh = try await given.logbook.log(LogInput(productType: .vape))
        let next = Task { try await given.logbook.sync() }
        await gate.open()
        let outcome = try await next.value
        _ = try? await stale.value

        let sentIds = given.batches.value.flatMap { $0.map(itemId) }
        XCTAssertTrue(sentIds.contains(fresh.id), "a sync after clear() joined the run from before it and did not send the new log")
        XCTAssertEqual(outcome.status, .synced)
        XCTAssertEqual(outcome.accepted, 1, "the sync after clear() reported the stale run's outcome")
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
    }

    func test_NFR_03_an_item_made_after_clear_never_goes_out_with_the_run_that_began_before_it() async throws {
        let gate = Gate()
        let firstRequest = Locked(true)
        let asked = Locked(false)
        let given = try await givenALogbook { items in
            if firstRequest.withLock({ value -> Bool in
                defer { value = false }
                return value
            }) {
                asked.value = true
                await gate.wait()
            }
            return acceptAll(items)
        }
        // Two batches: the run would go on with a second one after the first answer.
        for _ in 1...201 {
            try await given.logbook.log(LogInput(productType: .cigarette))
        }
        let stale = Task { try await given.logbook.sync() }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the first sync sent nothing")

        try await given.logbook.clear()
        let fresh = try await given.logbook.log(LogInput(productType: .vape))
        await gate.open()
        _ = try? await stale.value

        // The run from before the clear sent its first batch and nothing more.
        XCTAssertEqual(given.batches.value.count, 1, "the run from before clear() went on")
        XCTAssertFalse(given.batches.value.flatMap { $0.map(itemId) }.contains(fresh.id))
        _ = try await given.logbook.sync()
        XCTAssertEqual(given.batches.value.last.map { $0.map(itemId) }, [fresh.id])
    }

    func test_NFR_03_the_in_memory_store_never_gives_a_sequence_number_twice_also_not_after_clear() async throws {
        let store = InMemoryLogbookStore()
        try await store.enqueue(.deletion(of: id(1)), markKnown: false)
        try await store.enqueue(.deletion(of: id(2)), markKnown: false)
        let before = try await store.lastSeq()

        try await store.clear()
        try await store.enqueue(.deletion(of: id(3)), markKnown: false)
        let after = try await store.lastSeq()

        XCTAssertGreaterThan(try XCTUnwrap(after), try XCTUnwrap(before))
    }

    // Decided per field, for an answer of a newer server (NFR-12: the API may grow; this version must not stop):
    // - an item `status` this version does not know: that item counts as not answered and stays pending (sending it
    //   again is harmless: the server stores items by id); the other items of the batch are settled as usual.
    // - a day `status` this version does not know: the items are settled; that day is left out of `days` (the screens
    //   read the days from the server anyway).
    // - a product type: the contract's `LogSyncResult` carries none. Members this version does not know (a
    //   `productType` in a result, say) are ignored.
    // - a `reason` this version does not know is `RejectReason.unknown` (already so).
    func test_NFR_03_an_answer_with_a_status_this_version_does_not_know_does_not_block_the_outbox() async throws {
        let unknownDay: JSONValue = ["date": "2026-11-16", "count": 2, "limit": 9, "remaining": 7, "checkedIn": true, "status": "archived"]
        let firstSync = Locked(true)
        let given = try await givenALogbook { items in
            guard firstSync.withLock({ value -> Bool in
                defer { value = false }
                return value
            }) else {
                return acceptAll(items)
            }
            return Reply.json([
                "results": .array(items.map { item in
                    itemId(item) == id(1)
                        ? ["id": .string(itemId(item)), "status": "deferred"]
                        : ["id": .string(itemId(item)), "status": "accepted", "productType": "snus"]
                }),
                "days": [dayJSON, unknownDay],
            ])
        }
        try await given.logbook.log(LogInput(productType: .cigarette))
        try await given.logbook.log(LogInput(productType: .vape))

        let error = await failure { try await given.logbook.sync() }
        XCTAssertNil(error, "an answer with a status this version does not know failed the sync: \(String(describing: error))")
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 1, "only the item with the unknown status stays pending")

        let later = try await given.logbook.sync()
        XCTAssertEqual(given.batches.value.last.map { $0.map(itemId) }, [id(1)])
        XCTAssertEqual(later.accepted, 1)
        let left = try await given.logbook.pending()
        XCTAssertEqual(left, 0)
    }

    func test_NFR_03_a_day_with_a_status_this_version_does_not_know_is_left_out_and_the_items_are_settled() async throws {
        let unknownDay: JSONValue = ["date": "2026-11-16", "count": 2, "limit": 9, "remaining": 7, "checkedIn": true, "status": "archived"]
        let given = try await givenALogbook { items in acceptAll(items, days: [dayJSON, unknownDay]) }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let error = await failure { try await given.logbook.sync() }

        XCTAssertNil(error, "a day with a status this version does not know failed the sync: \(String(describing: error))")
        let pending = try await given.logbook.pending()
        XCTAssertEqual(pending, 0)
        let outcome = try? await given.logbook.sync()
        XCTAssertEqual(outcome?.status, .synced)
    }

    func test_NFR_03_the_days_of_an_answer_with_an_unknown_day_status_are_the_known_ones() async throws {
        let unknownDay: JSONValue = ["date": "2026-11-16", "count": 2, "limit": 9, "remaining": 7, "checkedIn": true, "status": "archived"]
        let given = try await givenALogbook { items in acceptAll(items, days: [dayJSON, unknownDay]) }
        try await given.logbook.log(LogInput(productType: .cigarette))

        let outcome = try? await given.logbook.sync()

        XCTAssertEqual(outcome, SyncOutcome(status: .synced, accepted: 1, rejected: [], days: [day]))
    }
}
