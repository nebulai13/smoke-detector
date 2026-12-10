import Foundation
import SmokeDetectorCore
import XCTest

// New on the native client (no web test to port): the refresh token is a value the app keeps in secure storage
// (`TokenStore`, the Keychain in the app) and sends in the JSON body, as `api/openapi.yaml` says for
// `refreshIn: body` (`Session.refreshToken`, `RefreshTokenRequest`; "Refresh. A refresh replaces the refresh
// token … always store the refresh token of the answer you get"). NFR-06.

final class SessionTokenStoreTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    private func signedIn(_ device: Device) async throws -> Session {
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(login)
        return session
    }

    func test_NFR_06_login_writes_the_refresh_token_of_the_answer_to_the_token_store_and_never_the_access_token() async throws {
        let device = Device()

        _ = try await signedIn(device)

        XCTAssertEqual(device.tokens.stored, "refresh-1")
        XCTAssertEqual(device.tokens.writes, ["refresh-1"])
    }

    func test_NFR_06_a_refresh_sends_the_stored_token_and_replaces_it_with_the_rotated_one() async throws {
        let device = Device(refreshToken: "refresh-0")
        let number = Locked(0)
        device.transport.on("POST", "/auth/refresh") { _ in
            let next = number.withLock { count -> Int in
                count += 1
                return count
            }
            return Reply.json(sessionAnswer(access: "access-\(next)", refresh: "refresh-\(next)"))
        }
        let session = device.newSession()

        _ = try await session.restore()
        _ = try await session.refresh()

        // Each refresh sends the token the one before stored: the old one is no good on the server any more.
        XCTAssertEqual(device.transport.sent.map { body(of: $0) }, [["refreshToken": "refresh-0"], ["refreshToken": "refresh-1"]])
        XCTAssertEqual(device.tokens.writes, ["refresh-1", "refresh-2"])
        XCTAssertEqual(device.tokens.stored, "refresh-2")
        XCTAssertEqual(session.accessToken, "access-2")
    }

    func test_NFR_06_a_refresh_the_server_refuses_removes_the_token_from_the_store() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }

        _ = try await session.refresh()

        XCTAssertNil(device.tokens.stored)
        XCTAssertEqual(device.tokens.writes, ["refresh-1", nil])
    }

    func test_NFR_06_a_refresh_without_an_answer_or_with_a_failure_of_the_server_keeps_the_stored_token() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }
        let offline = await failure { try await session.refresh() }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(503, "service_unavailable", headers: ["Retry-After": "5"]) }
        let down = await failure { try await session.refresh() }

        XCTAssertTrue(offline is NetworkError, "\(String(describing: offline))")
        XCTAssertEqual((down as? APIProblem)?.status, 503)
        XCTAssertEqual((down as? APIProblem)?.retryAfterSeconds, 5)
        // Says nothing about the token: it stays, and so does the user.
        XCTAssertEqual(device.tokens.writes, ["refresh-1"])
        XCTAssertEqual(session.status, .signedIn)
    }

    func test_NFR_06_a_delivered_logout_removes_the_token_from_the_store() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let session = try await signedIn(device)

        await session.logOut()

        XCTAssertNil(device.tokens.stored)
        XCTAssertFalse(device.flags.isLogoutOwed())
    }

    func test_NFR_06_an_undelivered_logout_keeps_the_token_until_the_logout_is_delivered_and_uses_it_for_nothing_else() async throws {
        let device = Device()
        let online = Locked(false)
        device.transport.on("POST", "/auth/logout") { _ in
            if online.value {
                return Reply.noContent()
            }
            throw ConnectionLost()
        }
        let session = try await signedIn(device)

        await session.logOut()

        // Kept, because the owed logout must carry it; noted as owed; and the user is signed out on the device.
        XCTAssertEqual(device.tokens.stored, "refresh-1")
        XCTAssertTrue(device.flags.isLogoutOwed())
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)

        online.value = true
        let restored = try await device.newSession().restore()

        XCTAssertEqual(restored, .signedOut)
        XCTAssertNil(device.tokens.stored)
        XCTAssertFalse(device.flags.isLogoutOwed())
        XCTAssertEqual(device.transport.calls, ["POST /auth/login", "POST /auth/logout", "POST /auth/logout"])
    }

    func test_NFR_06_without_a_stored_refresh_token_the_app_starts_signed_out_without_a_request() async throws {
        let device = Device()
        let session = device.newSession()

        let restored = try await session.restore()
        let renewed = try await session.refresh()

        XCTAssertEqual(restored, .signedOut)
        XCTAssertFalse(renewed)
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertEqual(device.transport.calls, [])
    }

    func test_NFR_06_logging_out_without_a_stored_token_sends_nothing_and_owes_nothing() async throws {
        let device = Device()
        let session = device.newSession()

        await session.logOut()

        XCTAssertEqual(session.status, .signedOut)
        XCTAssertEqual(device.transport.calls, [])
        XCTAssertFalse(device.flags.isLogoutOwed())
    }

    func test_NFR_06_a_session_answer_without_a_refresh_token_is_unexpected_and_signs_nobody_in() async throws {
        let device = Device()
        // What a server answers in cookie mode: no `refreshToken` in the body.
        device.transport.on("POST", "/auth/login") { _ in Reply.json(["accessToken": "access-1", "tokenType": "Bearer", "expiresIn": 900]) }
        let session = device.newSession()

        let error = await failure { try await session.logIn(self.login) }

        XCTAssertEqual((error as? APIProblem)?.type, APIProblem.unexpectedResponse)
        XCTAssertEqual((error as? APIProblem)?.status, 200)
        XCTAssertNotEqual(session.status, .signedIn)
        XCTAssertNil(session.accessToken)
        XCTAssertNil(device.tokens.stored)
    }

    func test_NFR_06_a_refresh_answer_that_arrives_after_a_new_login_does_not_replace_its_refresh_token() async throws {
        let device = Device(refreshToken: "refresh-0")
        let gate = Gate()
        let asked = Locked(false)
        device.transport.on("POST", "/auth/refresh") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(sessionAnswer(access: "access-old", refresh: "refresh-old"))
        }
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
        let session = device.newSession()
        let refreshing = Task { try await session.refresh() }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the refresh was never sent")

        try await session.logIn(login)
        await gate.open()
        _ = try? await refreshing.value

        XCTAssertEqual(session.accessToken, "access-new")
        XCTAssertEqual(device.tokens.stored, "refresh-new")
    }

    func test_NFR_06_no_token_and_no_password_shows_in_the_description_of_a_request_or_a_session_answer() {
        let request = HTTPRequest(
            method: "POST",
            url: URL(string: "\(baseURLString)/auth/refresh")!,
            headers: ["Authorization": "Bearer access-secret", "Content-Type": "application/json"],
            body: Data(#"{"refreshToken":"refresh-secret","password":"password-secret"}"#.utf8)
        )
        let answer = SessionBody(accessToken: "access-secret", expiresIn: 900, refreshToken: "refresh-secret")

        for text in [request.description, request.debugDescription, String(describing: request), String(reflecting: request)] {
            XCTAssertTrue(text.contains("POST"), text)
            XCTAssertTrue(text.contains("/api/v1/auth/refresh"), text)
            for secret in ["access-secret", "refresh-secret", "password-secret"] {
                XCTAssertFalse(text.contains(secret), "\(secret) in: \(text)")
            }
        }
        for text in [answer.description, answer.debugDescription, String(describing: answer), String(reflecting: answer)] {
            XCTAssertTrue(text.contains("<redacted>"), text)
            XCTAssertTrue(text.contains("900"), text)
            XCTAssertFalse(text.contains("access-secret"), text)
            XCTAssertFalse(text.contains("refresh-secret"), text)
        }
    }

    func test_NFR_06_what_a_failed_refresh_throws_shows_no_token() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }

        let error = await failure { try await session.refresh() }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        for text in [String(describing: error), String(reflecting: error)] {
            XCTAssertFalse(text.contains("refresh-1"), text)
            XCTAssertFalse(text.contains("access-1"), text)
        }
    }
}
