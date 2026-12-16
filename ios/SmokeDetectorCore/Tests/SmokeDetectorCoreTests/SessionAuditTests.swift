import Foundation
import SmokeDetectorCore
import XCTest

// Audit findings 3 to 7 and 10 on the session: late answers, owed logouts, refusals as the contract defines them,
// the session answer checked against the contract, and the order of notifications.

final class SessionAuditTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    private func signedIn(_ device: Device) async throws -> Session {
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(login)
        return session
    }

    private func logoutBodies(_ device: Device) -> [JSONValue?] {
        device.transport.sent.filter { $0.url.path.hasSuffix("/auth/logout") }.map { body(of: $0) }
    }

    // MARK: Finding 3: a login or verify-email answer that arrives too late is dropped

    // Decided: the dropped call throws `CancellationError`. The screen that started it must not go on as if the
    // user were signed in; "called off" is what happened (the user logged out, or logged in again, meanwhile).

    func test_FR_ACC_04_a_login_answer_that_arrives_after_log_out_or_end_signs_nobody_in() async throws {
        for between in ["logOut", "end"] {
            let device = Device()
            let gate = Gate()
            let asked = Locked(false)
            device.transport.on("POST", "/auth/login") { _ in
                asked.value = true
                await gate.wait()
                return Reply.json(sessionAnswer(access: "access-late", refresh: "refresh-late"))
            }
            let session = device.newSession()
            let login = self.login
            let loggingIn = Task { try await session.logIn(login) }
            let arrived = await eventually { asked.value }
            XCTAssertTrue(arrived, "\(between): the login was never sent")

            if between == "logOut" {
                await session.logOut()
            } else {
                session.end()
            }
            await gate.open()
            let error = await failure { try await loggingIn.value }

            XCTAssertEqual(session.status, .signedOut, "\(between): the late answer signed somebody in")
            XCTAssertNil(session.accessToken, between)
            XCTAssertFalse(device.tokens.writes.contains("refresh-late"), "\(between): the late answer's token was written")
            XCTAssertNil(device.tokens.stored, between)
            XCTAssertTrue(error is CancellationError, "\(between): the dropped login must throw CancellationError, got \(String(describing: error))")
        }
    }

    func test_FR_ACC_03_a_confirmation_answer_that_arrives_after_end_signs_nobody_in() async throws {
        let device = Device()
        let gate = Gate()
        let asked = Locked(false)
        device.transport.on("POST", "/auth/verify-email") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(sessionAnswer(access: "access-late", refresh: "refresh-late"))
        }
        let session = device.newSession()
        let verifying = Task { try await session.verifyEmail(VerifyEmailRequest(token: "link-token", password: "pw")) }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the confirmation was never sent")

        session.end()
        await gate.open()
        let error = await failure { try await verifying.value }

        XCTAssertEqual(session.status, .signedOut, "the late answer signed somebody in")
        XCTAssertNil(device.tokens.stored)
        XCTAssertTrue(error is CancellationError, "\(String(describing: error))")
    }

    func test_FR_ACC_05_a_login_answer_that_arrives_after_a_logout_does_not_clear_the_logout_owed() async throws {
        let device = Device(refreshToken: "refresh-0")
        let gate = Gate()
        let asked = Locked(false)
        device.transport.on("POST", "/auth/login") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(sessionAnswer(access: "access-late", refresh: "refresh-late"))
        }
        device.transport.on("POST", "/auth/logout") { _ in throw ConnectionLost() }
        let session = device.newSession()
        let login = self.login
        let loggingIn = Task { try await session.logIn(login) }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the login was never sent")

        await session.logOut()
        await gate.open()
        _ = try? await loggingIn.value

        // The logout is owed for `refresh-0`, and the token must stay for its delivery.
        XCTAssertTrue(device.flags.isLogoutOwed(), "the late login cleared the owed logout")
        XCTAssertEqual(device.tokens.stored, "refresh-0")
        XCTAssertEqual(session.status, .signedOut)
    }

    func test_FR_ACC_04_of_two_logins_at_once_the_one_started_last_wins_whatever_order_the_answers_come_in() async throws {
        let anna = "0193a000-0000-7000-8000-00000000000a"
        let bob = "0193a000-0000-7000-8000-00000000000b"
        for annasAnswerFirst in [false, true] {
            let device = Device()
            let annasGate = Gate()
            let bobsGate = Gate()
            let annaAsked = Locked(false)
            device.transport.on("POST", "/auth/login") { request in
                if body(of: request)?["email"] == "anna@example.org" {
                    annaAsked.value = true
                    await annasGate.wait()
                    return Reply.json(sessionAnswer(access: tokenFor(anna), refresh: "refresh-anna"))
                }
                await bobsGate.wait()
                return Reply.json(sessionAnswer(access: tokenFor(bob), refresh: "refresh-bob"))
            }
            let session = device.newSession()
            let annas = Task { try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw")) }
            let arrived = await eventually { annaAsked.value }
            XCTAssertTrue(arrived)
            let bobs = Task { try await session.logIn(LogInRequest(email: "bob@example.org", password: "pw")) }
            _ = await eventually { device.transport.calls.count == 2 }

            if annasAnswerFirst {
                await annasGate.open()
                _ = try? await annas.value
                await bobsGate.open()
                _ = try? await bobs.value
            } else {
                await bobsGate.open()
                _ = try? await bobs.value
                await annasGate.open()
                _ = try? await annas.value
            }

            let order = annasAnswerFirst ? "Anna's answer first" : "Bob's answer first"
            XCTAssertEqual(session.userId, bob, order)
            XCTAssertEqual(session.accessToken, tokenFor(bob), order)
            XCTAssertEqual(device.tokens.stored, "refresh-bob", order)
            XCTAssertEqual(session.status, .signedIn, order)
        }
    }

    // MARK: Finding 4: an owed logout is delivered with the token it was owed for

    func test_FR_ACC_05_an_owed_logout_never_carries_the_token_of_a_login_that_came_in_between() async throws {
        let device = Device(refreshToken: "refresh-old", logoutOwed: true)
        device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
        // Should the start renew the new login instead, the server answers with the same token (10-second grace).
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
        let session = device.newSession()
        // The start has seen "a logout is owed" and is held there, while the user logs in.
        let held = device.flags.holdNextOwedCheck(limit: 1)
        let restoring = Task { try await session.restore() }
        let checking = await eventually { held.hasEntered }
        XCTAssertTrue(checking, "the start never asked whether a logout is owed")

        let login = self.login
        let loggingIn = Task { try await session.logIn(login) }
        // A session that checks and reads in one locked step makes the login wait for the held check: let it go.
        _ = await eventually(timeout: .milliseconds(300)) { session.status == .signedIn }
        held.release()
        try await loggingIn.value
        _ = try? await restoring.value

        XCTAssertFalse(logoutBodies(device).contains(["refreshToken": "refresh-new"]), "the owed logout carried the new login's token: \(logoutBodies(device))")
        XCTAssertTrue(logoutBodies(device).allSatisfy { $0 == ["refreshToken": "refresh-old"] }, "\(logoutBodies(device))")
        // And the login in between is not logged out by it.
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-new")
        XCTAssertEqual(device.tokens.stored, "refresh-new")
    }

    func test_FR_ACC_05_an_owed_logout_delivered_while_a_login_comes_in_leaves_the_login_alone() async throws {
        let device = Device(refreshToken: "refresh-old", logoutOwed: true)
        let gate = Gate()
        let asked = Locked(false)
        device.transport.on("POST", "/auth/logout") { _ in
            asked.value = true
            await gate.wait()
            return Reply.noContent()
        }
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
        let session = device.newSession()
        let restoring = Task { try await session.restore() }
        let arrived = await eventually { asked.value }
        XCTAssertTrue(arrived, "the owed logout was never sent")

        try await session.logIn(login)
        await gate.open()
        let restored = try await restoring.value

        XCTAssertEqual(restored, .signedIn)
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(device.tokens.stored, "refresh-new")
        XCTAssertFalse(device.flags.isLogoutOwed())
        XCTAssertEqual(logoutBodies(device), [["refreshToken": "refresh-old"]])
    }

    // MARK: Finding 5: when an owed logout counts as delivered, given up or still owed

    // Decided: a 400 or 422 gives the logout up only when it is the server's own problem document (it read the
    // request and will never take it: asking again at every start would be pointless). A 400 or 422 that is no
    // problem document (the page of a proxy) did not come from the API and keeps the logout owed.

    func test_FR_ACC_05_an_owed_logout_the_server_cannot_take_400_or_422_is_given_up() async throws {
        let refusals: [(String, HTTPResponse)] = [
            ("400 malformed_json", Reply.problem(400, "malformed_json")),
            ("400 bad_request", Reply.problem(400, "bad_request")),
            ("422 validation_failed", Reply.problem(422, "validation_failed")),
        ]
        for (name, refusal) in refusals {
            // At a start.
            let device = Device(refreshToken: "refresh-old", logoutOwed: true)
            device.transport.on("POST", "/auth/logout") { _ in refusal }
            let restored = try await device.newSession().restore()
            XCTAssertEqual(restored, .signedOut, name)
            XCTAssertFalse(device.flags.isLogoutOwed(), "\(name) at a start: still owed")
            XCTAssertNil(device.tokens.stored, "\(name) at a start: token kept")

            // At the logout itself.
            let here = Device()
            here.transport.on("POST", "/auth/logout") { _ in refusal }
            let session = try await signedIn(here)
            await session.logOut()
            XCTAssertFalse(here.flags.isLogoutOwed(), "\(name) at the logout: still owed")
            XCTAssertNil(here.tokens.stored, "\(name) at the logout: token kept")
        }
    }

    func test_FR_ACC_05_only_a_204_delivers_a_logout_a_200_does_not() async throws {
        // What a captive portal answers: 200 and a page.
        let answers: [(String, HTTPResponse)] = [
            ("200 with JSON", Reply.json([:])),
            ("200 with a page", Reply.text("<html>Log in to the Wi-Fi</html>", status: 200)),
        ]
        for (name, answer) in answers {
            let device = Device(refreshToken: "refresh-old", logoutOwed: true)
            device.transport.on("POST", "/auth/logout") { _ in answer }
            _ = try await device.newSession().restore()
            XCTAssertTrue(device.flags.isLogoutOwed(), "\(name) at a start counted as delivered")
            XCTAssertEqual(device.tokens.stored, "refresh-old", name)

            let here = Device()
            here.transport.on("POST", "/auth/logout") { _ in answer }
            let session = try await signedIn(here)
            await session.logOut()
            XCTAssertTrue(here.flags.isLogoutOwed(), "\(name) at the logout counted as delivered")
            XCTAssertEqual(here.tokens.stored, "refresh-1", name)
        }
    }

    func test_FR_ACC_05_a_logout_that_got_5xx_429_no_answer_or_a_proxy_page_stays_owed() async throws {
        let answers: [(String, @Sendable () async throws -> HTTPResponse)] = [
            ("500", { Reply.problem(500, "internal_error") }),
            ("503", { Reply.problem(503, "service_unavailable") }),
            ("429", { Reply.problem(429, "rate_limited", headers: ["Retry-After": "60"]) }),
            ("no connection", { throw ConnectionLost() }),
            ("no answer in time", { try await Reply.hang() }),
            ("400 of a proxy", { Reply.text("<html>Bad Request</html>", status: 400) }),
            ("422 of a proxy", { Reply.text("<html>Unprocessable</html>", status: 422) }),
        ]
        for (name, answer) in answers {
            let device = Device(refreshToken: "refresh-old", logoutOwed: true)
            device.transport.on("POST", "/auth/logout") { _ in try await answer() }
            _ = try await device.newSession(timeout: .milliseconds(40)).restore()
            XCTAssertTrue(device.flags.isLogoutOwed(), "\(name) at a start: no longer owed")
            XCTAssertEqual(device.tokens.stored, "refresh-old", name)

            let here = Device()
            here.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            here.transport.on("POST", "/auth/logout") { _ in try await answer() }
            let session = here.newSession(timeout: .milliseconds(40))
            try await session.logIn(login)
            await session.logOut()
            XCTAssertTrue(here.flags.isLogoutOwed(), "\(name) at the logout: no longer owed")
            XCTAssertEqual(here.tokens.stored, "refresh-1", name)
        }
    }

    // MARK: Finding 6: a refresh removes the token only on the server's own refusal

    // The contract: `/auth/refresh` refuses a token with 401 `invalid_refresh_token` ("the user has to log in
    // again"). Decided besides: 422 `validation_failed` with the server's problem document also removes it (the
    // server read the stored token and it can never be valid: too long, empty). Everything else keeps the token and
    // the status, and is thrown as `APIProblem`: a 400 (`malformed_json`, `bad_request`: the request could not be
    // read, which says nothing about the token), and any 400, 401 or 422 that is not the server's problem document
    // of that refusal.

    func test_NFR_06_a_refresh_answered_with_a_400_or_without_the_servers_refusal_keeps_the_token_and_the_user() async throws {
        let answers: [(String, HTTPResponse)] = [
            ("400 bad_request", Reply.problem(400, "bad_request")),
            ("400 malformed_json", Reply.problem(400, "malformed_json")),
            ("400 of a proxy", Reply.text("<html>Bad Request</html>", status: 400)),
            ("401 of a proxy", Reply.text("<html>Unauthorized</html>", status: 401)),
            ("401 of another type", Reply.problem(401, "unauthorized")),
            ("422 of a proxy", Reply.text("<html>Unprocessable</html>", status: 422)),
        ]
        for (name, answer) in answers {
            let device = Device()
            let session = try await signedIn(device)
            device.transport.on("POST", "/auth/refresh") { _ in answer }

            let error = await failure { try await session.refresh() }

            XCTAssertEqual(device.tokens.stored, "refresh-1", "\(name): the token was removed")
            XCTAssertEqual(session.status, .signedIn, "\(name): signed out")
            XCTAssertEqual(session.accessToken, "access-1", name)
            XCTAssertTrue(error is APIProblem, "\(name): \(String(describing: error))")
        }
    }

    func test_NFR_06_a_refresh_the_server_refuses_as_the_contract_says_removes_the_token() async throws {
        for (status, type) in [(401, "invalid_refresh_token"), (422, "validation_failed")] {
            let device = Device()
            let session = try await signedIn(device)
            device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(status, type) }

            let renewed = try await session.refresh()

            XCTAssertFalse(renewed, "\(status) \(type)")
            XCTAssertNil(device.tokens.stored, "\(status) \(type)")
            XCTAssertEqual(session.status, .signedOut, "\(status) \(type)")
        }
    }

    // MARK: Finding 7: the session answer is checked against the contract

    private let brokenAnswers: [(String, JSONValue)] = [
        ("tokenType bearer", ["accessToken": "access-1", "tokenType": "bearer", "expiresIn": 900, "refreshToken": "refresh-1"]),
        ("tokenType MAC", ["accessToken": "access-1", "tokenType": "MAC", "expiresIn": 900, "refreshToken": "refresh-1"]),
        ("no tokenType", ["accessToken": "access-1", "expiresIn": 900, "refreshToken": "refresh-1"]),
        ("expiresIn 0", ["accessToken": "access-1", "tokenType": "Bearer", "expiresIn": 0, "refreshToken": "refresh-1"]),
        ("expiresIn -900", ["accessToken": "access-1", "tokenType": "Bearer", "expiresIn": -900, "refreshToken": "refresh-1"]),
        ("no expiresIn", ["accessToken": "access-1", "tokenType": "Bearer", "refreshToken": "refresh-1"]),
        ("empty accessToken", ["accessToken": "", "tokenType": "Bearer", "expiresIn": 900, "refreshToken": "refresh-1"]),
        ("empty refreshToken", ["accessToken": "access-1", "tokenType": "Bearer", "expiresIn": 900, "refreshToken": ""]),
    ]

    func test_FR_ACC_04_a_login_answer_that_breaks_the_contract_is_unexpected_and_signs_nobody_in() async throws {
        for (name, answer) in brokenAnswers {
            for path in ["/auth/login", "/auth/verify-email"] {
                let device = Device()
                device.transport.on("POST", path) { _ in Reply.json(answer) }
                let session = device.newSession()

                let error = await failure {
                    if path == "/auth/login" {
                        try await session.logIn(self.login)
                    } else {
                        try await session.verifyEmail(VerifyEmailRequest(token: "link-token", password: "pw"))
                    }
                }

                XCTAssertEqual((error as? APIProblem)?.type, APIProblem.unexpectedResponse, "\(path), \(name): \(String(describing: error))")
                XCTAssertNotEqual(session.status, .signedIn, "\(path), \(name)")
                XCTAssertNil(session.accessToken, "\(path), \(name)")
                XCTAssertEqual(device.tokens.attempts, [], "\(path), \(name): something was stored")
            }
        }
    }

    // For a refresh, "nobody is signed in by it": the answer says nothing about the stored token, which stays, and
    // the status stays as it was (as for a 5xx).
    func test_NFR_06_a_refresh_answer_that_breaks_the_contract_is_unexpected_and_changes_nothing() async throws {
        for (name, answer) in brokenAnswers {
            let device = Device(refreshToken: "refresh-0")
            device.transport.on("POST", "/auth/refresh") { _ in Reply.json(answer) }
            let session = device.newSession()

            let error = await failure { try await session.restore() }

            XCTAssertEqual((error as? APIProblem)?.type, APIProblem.unexpectedResponse, "\(name): \(String(describing: error))")
            XCTAssertNotEqual(session.status, .signedIn, name)
            XCTAssertNil(session.accessToken, name)
            XCTAssertEqual(device.tokens.attempts, [], "\(name): something was stored or removed")
            XCTAssertEqual(device.tokens.stored, "refresh-0", name)
        }
    }

    // MARK: Finding 10: listeners hear the changes in the order they happened

    func test_listeners_hear_status_changes_in_the_order_they_happened_also_when_two_happen_at_once() async throws {
        let device = Device()
        let session = try await signedIn(device)
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2")) }
        // The first listener is slow with the first change (it holds its thread); the second one notes what it hears.
        let slow = Blocker(limit: 1)
        let first = Locked(true)
        session.onChange { status in
            if status == .signedOut, first.withLock({ value -> Bool in
                defer { value = false }
                return value
            }) {
                slow.hold()
            }
        }
        let heard = Locked<[SessionStatus]>([])
        session.onChange { status in heard.withLock { $0.append(status) } }

        // The first change: `end()`, on a thread of its own, whose listeners are called there.
        Thread.detachNewThread { session.end() }
        let held = await eventually { slow.hasEntered }
        XCTAssertTrue(held, "end() called no listener")
        // The second change, while the listeners of the first are still being called.
        let login = self.login
        let loggingIn = Task { try await session.logIn(login) }
        _ = await eventually(timeout: .milliseconds(300)) { heard.value.contains(.signedIn) }
        slow.release()
        try await loggingIn.value
        _ = await eventually { heard.value.count >= 2 }

        XCTAssertEqual(heard.value, [.signedOut, .signedIn], "the listener heard the changes out of order")
        XCTAssertEqual(heard.value.last, session.status, "what the listener heard last is not the status")
    }

    func test_listeners_hear_user_changes_in_the_order_they_happened_also_when_two_happen_at_once() async throws {
        let anna = "0193a000-0000-7000-8000-00000000000a"
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(anna))) }
        let session = device.newSession()
        try await session.logIn(login)
        let slow = Blocker(limit: 1)
        let first = Locked(true)
        session.onUserChange { userId in
            if userId == nil, first.withLock({ value -> Bool in
                defer { value = false }
                return value
            }) {
                slow.hold()
            }
        }
        let heard = Locked<[String?]>([])
        session.onUserChange { userId in heard.withLock { $0.append(userId) } }

        Thread.detachNewThread { session.end() }
        let held = await eventually { slow.hasEntered }
        XCTAssertTrue(held, "end() called no listener")
        let login = self.login
        let loggingIn = Task { try await session.logIn(login) }
        _ = await eventually(timeout: .milliseconds(300)) { heard.value.contains(anna) }
        slow.release()
        try await loggingIn.value
        _ = await eventually { heard.value.count >= 2 }

        XCTAssertEqual(heard.value, [nil, anna], "the listener heard the changes out of order")
        XCTAssertEqual(heard.value.last ?? nil, session.userId)
    }
}
