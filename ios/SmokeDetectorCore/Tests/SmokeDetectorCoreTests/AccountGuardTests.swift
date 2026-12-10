import Foundation
import SmokeDetectorCore
import XCTest

// Whose token the session holds, and the guard that keeps one account's requests from going out with another
// account's token (HLD §6.1, §6.2; NFR-03), ported from `web/src/app/account-guard.test.ts`, one test per web test
// (the nine cases of the web's `it.each` are nine tests), in the same order.

private let anna = "0193a000-0000-7000-8000-00000000000a"
private let bob = "0193a000-0000-7000-8000-00000000000b"

private func sessionOf(_ userId: String, refresh: String = "refresh-1") -> JSONValue {
    sessionAnswer(access: tokenFor(userId), refresh: refresh)
}

private func services(_ device: Device) -> Services {
    Services(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: device.flags) { _ in InMemoryLogbookStore() }
}

private let dashboard: JSONValue = ["today": ["date": "2026-12-02"], "progress": [:]]

// MARK: - Whose token it is

final class WhoseTokenItIsTests: XCTestCase {
    func test_NFR_03_reads_the_user_from_the_payload_of_the_token() {
        XCTAssertEqual(AccessToken.userId(of: tokenFor(anna)), anna)
    }

    func test_NFR_03_no_token_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: nil))
    }

    func test_NFR_03_an_empty_token_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: ""))
    }

    func test_NFR_03_a_token_that_is_no_JWT_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "access-1"))
    }

    func test_NFR_03_a_payload_that_is_no_base64url_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.%%%.c"))
    }

    func test_NFR_03_a_payload_that_is_no_JSON_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.\(btoa("not json")).c"))
    }

    func test_NFR_03_a_payload_that_is_no_object_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.\(btoa(#""text""#)).c"))
    }

    func test_NFR_03_a_payload_without_a_subject_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.\(btoa(#"{"iat":1}"#)).c"))
    }

    func test_NFR_03_a_subject_that_is_no_text_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.\(btoa(#"{"sub":7}"#)).c"))
    }

    func test_NFR_03_an_empty_subject_names_nobody() {
        XCTAssertNil(AccessToken.userId(of: "a.\(btoa(#"{"sub":""}"#)).c"))
    }

    func test_NFR_03_a_payload_with_characters_outside_ASCII_is_read_as_UTF_8() {
        let payload = base64URL(#"{"sub":"ä-1","name":"Zoë"}"#)

        XCTAssertEqual(AccessToken.userId(of: "a.\(payload).c"), "ä-1")
    }

    func test_NFR_03_the_session_says_whose_token_it_holds_and_tells_when_that_changes() async throws {
        let device = Device(refreshToken: "refresh-0")
        let services = services(device)
        let heard = Locked<[String?]>([])
        services.session.onUserChange { userId in heard.withLock { $0.append(userId) } }
        XCTAssertNil(services.session.userId)

        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(anna)) }
        _ = try await services.session.restore()
        XCTAssertEqual(services.session.userId, anna)

        // The same user again is no change.
        _ = try await services.session.refresh()
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(bob)) }
        _ = try await services.session.refresh()

        XCTAssertEqual(services.session.userId, bob)
        XCTAssertEqual(heard.value, [anna, bob])
    }
}

// MARK: - The API of one account

final class APIOfOneAccountTests: XCTestCase {
    func test_NFR_03_sends_with_the_token_of_that_account() async throws {
        let device = Device(refreshToken: "refresh-0")
        let services = services(device)
        let seen = Locked<String?>(nil)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(anna)) }
        device.transport.on("GET", "/me/dashboard") { request in
            seen.value = header("Authorization", of: request)
            return Reply.json(dashboard)
        }
        _ = try await services.session.restore()

        _ = try await services.api(for: anna).send(Endpoint(.get, "/me/dashboard", as: JSONValue.self))

        XCTAssertEqual(seen.value, "Bearer \(tokenFor(anna))")
    }

    func test_NFR_03_sends_nothing_with_the_token_of_somebody_else() async throws {
        let device = Device(refreshToken: "refresh-0")
        let services = services(device)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(bob)) }
        _ = try await services.session.restore()

        // No handler for the dashboard: a request would fail the test in another way.
        let error = await failure { try await services.api(for: anna).send(Endpoint(.get, "/me/dashboard", as: JSONValue.self)) }

        XCTAssertEqual(error as? WrongAccountError, WrongAccountError(), "\(String(describing: error))")
    }

    func test_NFR_03_a_token_that_becomes_somebody_elses_while_a_request_is_renewed_is_not_used_for_the_second_try() async throws {
        let device = Device(refreshToken: "refresh-0")
        let services = services(device)
        let seen = Locked<[String?]>([])
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(anna)) }
        device.transport.on("POST", "/logs/sync") { request in
            seen.withLock { $0.append(header("Authorization", of: request)) }
            // Anna's token is not good any more (it ran out).
            return Reply.problem(401, "unauthorized")
        }
        _ = try await services.session.restore()
        // The renewal answers with Bob's token. (On the web: he logged in in another tab. On a device: the
        // server answered for another account, which the guard must stop all the same.)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionOf(bob, refresh: "refresh-2")) }

        let error = await failure {
            try await services.api(for: anna).send(Endpoint(
                .post,
                "/logs/sync",
                body: LogSyncRequest(items: [LogItem(id: "0193a000-0000-7000-8000-0000000000aa", smokedAt: "2026-12-02T08:00:00Z", productType: .cigarette, count: 1)]),
                as: LogSyncResult.self
            ))
        }

        XCTAssertEqual(error as? WrongAccountError, WrongAccountError(), "\(String(describing: error))")
        // Once, with Anna's token. Never with Bob's.
        XCTAssertEqual(seen.value, ["Bearer \(tokenFor(anna))"])
    }

    func test_NFR_03_a_token_that_names_nobody_is_not_held_back() async throws {
        let device = Device(refreshToken: "refresh-0")
        let services = services(device)
        let asked = Locked(0)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: "access-1")) }
        device.transport.on("GET", "/me/dashboard") { _ in
            asked.withLock { $0 += 1 }
            return Reply.json(dashboard)
        }
        _ = try await services.session.restore()

        _ = try await services.api(for: anna).send(Endpoint(.get, "/me/dashboard", as: JSONValue.self))

        XCTAssertEqual(asked.value, 1)
    }
}
