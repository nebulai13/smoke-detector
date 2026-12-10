import Foundation
import SmokeDetectorCore
import XCTest

// The session of the native app (HLD §6 "Token storage", §6.5; NFR-05, NFR-06), ported from
// `web/src/core/session/session.test.ts`, one test per web test, in the same order. The access token lives in
// memory only; the refresh token is not a cookie but a value in the `TokenStore` (the Keychain), sent in the JSON
// body of `/auth/refresh` and `/auth/logout` (`api/openapi.yaml`: `LoginRequest.refreshIn: body`,
// `RefreshTokenRequest`).
//
// Dropped: "a logout in one tab that is still owed signs the other tabs out too" (there are no tabs).

final class SessionTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    /// A device where Anna has logged in: the server answered with `access-1` and `refresh-1`.
    private func signedIn(_ device: Device = Device()) async throws -> Session {
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(login)
        return session
    }

    func test_NFR_05_is_unknown_until_it_was_restored_and_nobody_is_signed_in() {
        let session = Device().newSession()

        XCTAssertEqual(session.status, .unknown)
        XCTAssertNil(session.accessToken)
    }

    func test_NFR_05_restores_the_session_from_the_stored_refresh_token_when_the_app_starts() async throws {
        let device = Device(refreshToken: "refresh-0")
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()

        let restored = try await session.restore()

        XCTAssertEqual(restored, .signedIn)
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        // The stored refresh token is the whole request, in the body (web: the cookie, and no body). No cookie and no
        // access token go with it.
        let request = device.transport.sent.first
        XCTAssertEqual(device.transport.calls, ["POST /auth/refresh"])
        XCTAssertEqual(body(of: request), ["refreshToken": "refresh-0"])
        XCTAssertEqual(header("Content-Type", of: request), "application/json")
        XCTAssertNil(header("Cookie", of: request))
        XCTAssertNil(header("Authorization", of: request))
    }

    func test_NFR_05_without_a_valid_refresh_token_the_user_is_signed_out() async throws {
        let device = Device(refreshToken: "refresh-0")
        device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }
        let session = device.newSession()

        let restored = try await session.restore()

        XCTAssertEqual(restored, .signedOut)
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
    }

    func test_NFR_03_without_a_connection_the_session_stays_unknown_so_the_app_can_work_offline_and_try_again() async throws {
        let device = Device(refreshToken: "refresh-0")
        device.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }
        let session = device.newSession()

        let error = await failure { try await session.restore() }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertEqual(session.status, .unknown)
    }

    func test_FR_ACC_04_logs_in_with_the_refresh_token_in_the_body_and_keeps_the_access_token_in_memory_only() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()

        try await session.logIn(LogInRequest(email: "anna@example.org", password: "correct horse battery staple", deviceLabel: "Annas iPhone"))

        XCTAssertEqual(
            body(of: device.transport.sent.first),
            ["email": "anna@example.org", "password": "correct horse battery staple", "deviceLabel": "Annas iPhone", "refreshIn": "body"]
        )
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        // Adapted (web: nothing in localStorage, sessionStorage or document.cookie): what the device keeps is the
        // refresh token in the Keychain and nothing else; the access token is never stored.
        XCTAssertEqual(device.tokens.writes, ["refresh-1"])
        XCTAssertFalse(device.flags.isLogoutOwed())
    }

    func test_FR_ACC_04_a_device_label_that_was_not_given_is_not_sent() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()

        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))

        XCTAssertEqual(body(of: device.transport.sent.first), ["email": "anna@example.org", "password": "pw", "refreshIn": "body"])
    }

    func test_FR_ACC_04_a_login_that_fails_is_passed_on_as_the_problem_the_server_sent_and_nobody_is_signed_in() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in
            Reply.problem(401, "invalid_credentials", ["detail": "The email address or the password is wrong."])
        }
        let session = device.newSession()

        let error = await failure { try await session.logIn(LogInRequest(email: "anna@example.org", password: "wrong")) }

        XCTAssertEqual(
            error as? APIProblem,
            APIProblem(status: 401, type: "invalid_credentials", title: "invalid_credentials", detail: "The email address or the password is wrong.")
        )
        XCTAssertNotEqual(session.status, .signedIn)
        XCTAssertNil(session.accessToken)
        XCTAssertNil(device.tokens.stored)
    }

    func test_FR_ACC_03_confirming_the_email_address_signs_the_user_in_with_the_session_of_the_answer() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/verify-email") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        let statuses = Locked<[SessionStatus]>([])
        session.onChange { status in statuses.withLock { $0.append(status) } }

        try await session.verifyEmail(VerifyEmailRequest(token: "the-token-of-the-link", password: " correct horse "))

        // The password as it was typed, no device label that was not given, the refresh token in the body.
        XCTAssertEqual(body(of: device.transport.sent.first), ["token": "the-token-of-the-link", "password": " correct horse ", "refreshIn": "body"])
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        XCTAssertEqual(statuses.value, [.signedIn])
        // Adapted (web: localStorage stays empty): the refresh token of the answer is kept, nothing else.
        XCTAssertEqual(device.tokens.writes, ["refresh-1"])
    }

    func test_FR_ACC_03_a_confirmation_the_server_refuses_is_passed_on_as_its_problem_and_nobody_is_signed_in() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/verify-email") { _ in Reply.problem(401, "invalid_credentials") }
        let session = device.newSession()

        let error = await failure { try await session.verifyEmail(VerifyEmailRequest(token: "the-token-of-the-link", password: "a wrong one")) }

        XCTAssertEqual((error as? APIProblem)?.status, 401)
        XCTAssertEqual((error as? APIProblem)?.type, "invalid_credentials")
        XCTAssertNotEqual(session.status, .signedIn)
        XCTAssertNil(session.accessToken)
    }

    func test_FR_ACC_03_a_confirmation_takes_the_place_of_a_logout_that_was_still_to_be_delivered_like_a_login() async throws {
        let device = Device(refreshToken: "refresh-old", logoutOwed: true)
        device.transport.on("POST", "/auth/verify-email") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()

        try await session.verifyEmail(VerifyEmailRequest(token: "the-token-of-the-link", password: "correct horse battery"))

        // The answer's refresh token replaced the one the logout was owed for.
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertFalse(device.flags.isLogoutOwed())
        XCTAssertEqual(device.tokens.stored, "refresh-1")
    }

    func test_NFR_05_a_refresh_replaces_the_access_token() async throws {
        let device = Device(refreshToken: "refresh-0")
        let answers = Locked([sessionAnswer(access: "access-1", refresh: "refresh-1"), sessionAnswer(access: "access-2", refresh: "refresh-2")])
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(answers.withLock { $0.removeFirst() }) }
        let session = device.newSession()
        _ = try await session.restore()

        let renewed = try await session.refresh()

        XCTAssertTrue(renewed)
        XCTAssertEqual(session.accessToken, "access-2")
    }

    func test_NFR_05_refreshes_that_are_asked_for_at_the_same_moment_are_one_request() async throws {
        let device = Device(refreshToken: "refresh-0")
        let calls = Locked(0)
        device.transport.on("POST", "/auth/refresh") { _ in
            let call = calls.withLock { count -> Int in
                count += 1
                return count
            }
            try await Task.sleep(for: .milliseconds(20))
            return Reply.json(sessionAnswer(access: "access-\(call)", refresh: "refresh-\(call)"))
        }
        let session = device.newSession()

        async let first = session.refresh()
        async let second = session.refresh()
        async let third = session.refresh()
        let results = try await [first, second, third]

        XCTAssertEqual(results, [true, true, true])
        XCTAssertEqual(calls.value, 1)
        XCTAssertEqual(session.accessToken, "access-1")
    }

    func test_NFR_05_a_refresh_the_server_refuses_signs_the_user_out() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }

        let renewed = try await session.refresh()

        XCTAssertFalse(renewed)
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
    }

    func test_NFR_03_a_refresh_that_fails_for_lack_of_a_connection_keeps_the_user_signed_in() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }

        let error = await failure { try await session.refresh() }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
    }

    func test_FR_ACC_05_logging_out_tells_the_server_and_forgets_the_access_token() async throws {
        let device = Device()
        let loggedOut = Locked(false)
        device.transport.on("POST", "/auth/logout") { _ in
            loggedOut.value = true
            return Reply.noContent()
        }
        let session = try await signedIn(device)

        await session.logOut()

        XCTAssertTrue(loggedOut.value)
        // Adapted (web: login and logout are sent with `credentials: 'same-origin'` so the browser handles the
        // cookie): the logout carries the stored refresh token in its body, and no cookie.
        XCTAssertEqual(device.transport.calls, ["POST /auth/login", "POST /auth/logout"])
        XCTAssertEqual(body(of: device.transport.sent.last), ["refreshToken": "refresh-1"])
        XCTAssertNil(header("Cookie", of: device.transport.sent.last))
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
    }

    func test_FR_ACC_05_logging_out_works_without_a_connection_this_device_forgets_the_token_all_the_same() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/logout") { _ in throw ConnectionLost() }
        let session = try await signedIn(device)

        await session.logOut()

        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
    }

    func test_tells_its_listeners_when_the_status_changes_and_only_then() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2")) }
        device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let session = device.newSession()
        let seen = Locked<[SessionStatus]>([])
        let unsubscribe = session.onChange { status in seen.withLock { $0.append(status) } }

        try await session.logIn(login)
        // A new token is no new status.
        _ = try await session.refresh()
        await session.logOut()
        unsubscribe()
        try await session.logIn(login)

        XCTAssertEqual(seen.value, [.signedIn, .signedOut])
    }

    func test_FR_ACC_05_a_logout_that_could_not_reach_the_server_is_delivered_at_the_next_start_and_the_user_stays_signed_out() async throws {
        let device = Device()
        let online = Locked(false)
        let calls = Locked<[String]>([])
        device.transport.on("POST", "/auth/logout") { _ in
            calls.withLock { $0.append("logout") }
            if online.value {
                return Reply.noContent()
            }
            throw ConnectionLost()
        }
        // The refresh token is still good on the server: a refresh would sign the user in again.
        device.transport.on("POST", "/auth/refresh") { _ in
            calls.withLock { $0.append("refresh") }
            return Reply.json(sessionAnswer())
        }
        let session = try await signedIn(device)
        await session.logOut()

        // The next start of the app, still without a connection: signed out, and no refresh is tried.
        let stillOffline = try await device.newSession().restore()
        XCTAssertEqual(stillOffline, .signedOut)
        XCTAssertEqual(calls.value, ["logout", "logout"])

        // The start after that, online: the logout is delivered first, and that is all.
        online.value = true
        let backOnline = device.newSession()
        let restored = try await backOnline.restore()
        XCTAssertEqual(restored, .signedOut)
        XCTAssertEqual(calls.value, ["logout", "logout", "logout"])
        XCTAssertNil(backOnline.accessToken)
        // Every delivery carried the refresh token it was owed for.
        let logouts = device.transport.sent.filter { $0.url.path.hasSuffix("/auth/logout") }
        XCTAssertEqual(logouts.map { body(of: $0) }, Array(repeating: ["refreshToken": "refresh-1"], count: 3))

        // Nothing is owed any more, and the token is gone: a later start has nothing to ask with.
        // (Changed: on the web a later start asks the server, because the browser may still hold a cookie.)
        let later = try await device.newSession().restore()
        XCTAssertEqual(later, .signedOut)
        XCTAssertEqual(calls.value, ["logout", "logout", "logout"])
        // What was remembered in between was never the access token.
        XCTAssertFalse(device.tokens.writes.contains("access-1"))
    }

    func test_FR_ACC_05_a_logout_that_reached_the_server_leaves_nothing_to_deliver() async throws {
        let device = Device()
        let calls = Locked<[String]>([])
        device.transport.on("POST", "/auth/logout") { _ in
            calls.withLock { $0.append("logout") }
            return Reply.noContent()
        }
        device.transport.on("POST", "/auth/refresh") { _ in
            calls.withLock { $0.append("refresh") }
            return Reply.problem(401, "invalid_refresh_token")
        }
        let session = try await signedIn(device)
        await session.logOut()

        let restored = try await device.newSession().restore()

        // Changed: on the web the next start still asks for a token (the cookie may be there). Here the token was
        // removed with the delivered logout, so the next start is signed out without a request.
        XCTAssertEqual(restored, .signedOut)
        XCTAssertEqual(calls.value, ["logout"])
        XCTAssertNil(device.tokens.stored)
        XCTAssertFalse(device.flags.isLogoutOwed())
    }

    func test_FR_ACC_04_a_new_login_takes_the_place_of_a_logout_that_was_still_to_be_delivered() async throws {
        let device = Device()
        let calls = Locked<[String]>([])
        let logins = Locked(0)
        device.transport.on("POST", "/auth/login") { _ in
            let number = logins.withLock { count -> Int in
                count += 1
                return count
            }
            return Reply.json(sessionAnswer(access: "access-\(number)", refresh: "refresh-\(number)"))
        }
        device.transport.on("POST", "/auth/logout") { _ in
            calls.withLock { $0.append("logout") }
            throw ConnectionLost()
        }
        device.transport.on("POST", "/auth/refresh") { _ in
            calls.withLock { $0.append("refresh") }
            return Reply.json(sessionAnswer(access: "access-3", refresh: "refresh-3"))
        }
        let session = device.newSession()
        try await session.logIn(login)
        await session.logOut()
        // The refresh token of the new login replaces the old one in the Keychain.
        try await session.logIn(login)

        let restored = try await device.newSession().restore()

        // The next start must not log the new session out.
        XCTAssertEqual(restored, .signedIn)
        XCTAssertEqual(calls.value, ["logout", "refresh"])
        XCTAssertEqual(body(of: device.transport.sent.last), ["refreshToken": "refresh-2"])
    }

    func test_FR_ACC_05_a_logout_the_server_answered_with_a_failure_is_still_owed() async throws {
        let device = Device()
        let calls = Locked<[String]>([])
        let status = Locked(503)
        device.transport.on("POST", "/auth/logout") { _ in
            calls.withLock { $0.append("logout") }
            let answer = status.value
            return answer == 204 ? Reply.noContent() : Reply.problem(answer, "service_unavailable")
        }
        device.transport.on("POST", "/auth/refresh") { _ in
            calls.withLock { $0.append("refresh") }
            return Reply.json(sessionAnswer())
        }
        let session = try await signedIn(device)
        // The server is down: it did not end the session.
        await session.logOut()

        let first = try await device.newSession().restore()
        status.value = 429
        let second = try await device.newSession().restore()
        status.value = 204
        let third = try await device.newSession().restore()

        XCTAssertEqual([first, second, third], [.signedOut, .signedOut, .signedOut])
        // Tried at every start until the server took it, and never a refresh in between.
        XCTAssertEqual(calls.value, ["logout", "logout", "logout", "logout"])
        // Adapted (web: localStorage is empty): nothing is owed and no token is left.
        XCTAssertFalse(device.flags.isLogoutOwed())
        XCTAssertNil(device.tokens.stored)
    }

    func test_FR_ACC_05_while_a_logout_is_owed_nothing_renews_the_session() async throws {
        let device = Device()
        let refreshes = Locked(0)
        device.transport.on("POST", "/auth/logout") { _ in throw ConnectionLost() }
        device.transport.on("POST", "/auth/refresh") { _ in
            refreshes.withLock { $0 += 1 }
            return Reply.json(sessionAnswer())
        }
        let session = try await signedIn(device)
        await session.logOut()

        let here = try await session.refresh()
        let atTheNextStart = try await device.newSession().refresh()

        XCTAssertFalse(here)
        XCTAssertFalse(atTheNextStart)
        XCTAssertEqual(refreshes.value, 0)
        XCTAssertEqual(session.status, .signedOut)
    }

    // Dropped: "FR-ACC-05: a logout in one tab that is still owed signs the other tabs out too" (no tabs on iOS).

    func test_NFR_03_a_request_that_gets_no_answer_in_time_is_given_up_as_a_network_error() async throws {
        let device = Device(refreshToken: "refresh-0")
        device.transport.on("POST", "/auth/refresh") { _ in try await Reply.hang() }
        let session = device.newSession(timeout: .milliseconds(40))
        let clock = ContinuousClock()
        let started = clock.now

        let error = await failure { try await session.restore() }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertLessThan(clock.now - started, .seconds(1), "given up after the time limit, not when the transport stopped")
        XCTAssertEqual(session.status, .unknown)
    }

    // A session that is over on the server (the account was deleted, FR-ACC-08).

    func test_FR_ACC_08_end_forgets_the_token_at_once_tells_the_listeners_and_sends_nothing() async throws {
        let device = Device()
        let session = try await signedIn(device)
        let seen = Locked<[SessionStatus]>([])
        session.onChange { status in seen.withLock { $0.append(status) } }
        let before = session.generation

        session.end()

        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
        XCTAssertNil(session.userId)
        XCTAssertEqual(seen.value, [.signedOut])
        // No logout: the server has no session left to end. And none is owed, or the next start would send one for
        // ever and never ask for a token again.
        XCTAssertEqual(device.transport.calls, ["POST /auth/login"])
        XCTAssertFalse(device.flags.isLogoutOwed())
        // Native: the refresh token of the session that is over leaves the Keychain.
        XCTAssertNil(device.tokens.stored)
        // What was sent before belongs to the session that is over.
        XCTAssertNotEqual(session.generation, before)
    }

    func test_FR_ACC_08_a_new_token_that_arrives_after_end_does_not_sign_anybody_in_again() async throws {
        let device = Device()
        let gate = Gate()
        let asked = Locked(false)
        device.transport.on("POST", "/auth/refresh") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2"))
        }
        let session = try await signedIn(device)
        let refreshing = Task { try await session.refresh() }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the refresh was never sent")

        session.end()
        await gate.open()
        _ = try? await refreshing.value

        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
        // Native: nor is its refresh token kept.
        XCTAssertNil(device.tokens.stored)
    }

    func test_FR_ACC_08_after_end_the_next_start_sends_no_logout_and_is_signed_out() async throws {
        let device = Device()
        let calls = Locked<[String]>([])
        device.transport.on("POST", "/auth/refresh") { _ in
            calls.withLock { $0.append("refresh") }
            return Reply.problem(401, "unauthorized")
        }
        device.transport.on("POST", "/auth/logout") { _ in
            calls.withLock { $0.append("logout") }
            return Reply.noContent()
        }
        let session = try await signedIn(device)
        session.end()

        let restored = try await device.newSession().restore()

        // Changed: the web test expects the next start to ask for a token as usual (one refresh); here end() removed
        // the refresh token, so the usual start has nothing to ask with. What it checks is the same: no logout owed.
        XCTAssertEqual(restored, .signedOut)
        XCTAssertEqual(calls.value, [])
    }
}
