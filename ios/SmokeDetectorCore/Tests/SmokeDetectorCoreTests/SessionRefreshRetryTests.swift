import Foundation
import SmokeDetectorCore
import XCTest

// Audit finding 1: a refresh whose connection failed must not cost the login (NFR-06, `api/openapi.yaml`
// `/auth/refresh`: "For 10 seconds after a refresh, the token that was just replaced is still answered … a client
// that repeats a refresh whose answer was lost therefore ends up with the identical current token").
//
// The rule (as corrected by the coordinator after the web audit):
// - A try keeps the normal time limit of requests; there is no shorter one for refresh tries.
// - A try is asked again at once, with the same stored token, only when the CONNECTION FAILED (the transport threw:
//   `NetworkError.Kind.connectionFailed`), never when it ran into the time limit (`timedOut`): a try that ran out of
//   time may have rotated the token on the server, and abandoning a slow answer is how a login gets lost.
// - Only while less than 8 seconds have passed since the first try was sent (the injected clock), at most three
//   tries in all, all inside the one single-flight refresh.
// - An answer of any kind (200, 401, 5xx) is not asked again. The answer of a later try is adopted and its token
//   stored. A logout, `end()` or login in between ends the tries and adopts nothing.

final class SessionRefreshRetryTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    /// Answers `/auth/refresh` with `answers` in turn (`nil`: the connection fails), and counts the tries.
    private func refreshAnswers(_ device: Device, _ answers: [HTTPResponse?], beforeEach: (@Sendable (Int) -> Void)? = nil) -> Locked<Int> {
        let tries = Locked(0)
        let queue = Locked(answers)
        device.transport.on("POST", "/auth/refresh") { _ in
            let number = tries.withLock { count -> Int in
                count += 1
                return count
            }
            beforeEach?(number)
            let next = queue.withLock { list -> HTTPResponse? in list.isEmpty ? nil : list.removeFirst() }
            guard let answer = next else {
                throw ConnectionLost()
            }
            return answer
        }
        return tries
    }

    private func refreshBodies(_ device: Device) -> [JSONValue?] {
        device.transport.sent.filter { $0.url.path.hasSuffix("/auth/refresh") }.map { body(of: $0) }
    }

    func test_NFR_06_a_refresh_whose_connection_failed_is_asked_again_at_once_and_the_answer_of_the_second_try_is_kept() async throws {
        let device = Device(refreshToken: "refresh-0")
        let tries = refreshAnswers(device, [nil, Reply.json(sessionAnswer(access: "access-1", refresh: "refresh-1"))])
        let session = device.newSession()

        let result = await failure { try await session.refresh() }

        XCTAssertNil(result, "a refresh whose connection failed once was not asked again: \(String(describing: result))")
        XCTAssertEqual(tries.value, 2, "expected the failed try and one more")
        // The same stored token both times: the first never reached the server, or its answer was lost.
        XCTAssertEqual(refreshBodies(device), [["refreshToken": "refresh-0"], ["refreshToken": "refresh-0"]])
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        XCTAssertEqual(device.tokens.stored, "refresh-1")
    }

    func test_NFR_06_a_refresh_is_tried_at_most_three_times_then_the_network_error_is_passed_on_and_nothing_changes() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(login)
        let tries = refreshAnswers(device, [nil, nil, nil, nil, nil])

        let error = await failure { try await session.refresh() }

        XCTAssertEqual(tries.value, 3, "a refresh whose connection fails is tried three times in all, no more, no less")
        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertEqual((error as? NetworkError)?.kind, .connectionFailed)
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        XCTAssertEqual(device.tokens.stored, "refresh-1")
        XCTAssertEqual(device.tokens.writes, ["refresh-1"])
    }

    func test_NFR_06_no_further_try_once_8_seconds_have_passed_since_the_first_try() async throws {
        let device = Device(refreshToken: "refresh-0")
        let clock = FakeClock()
        // The first try takes 8 seconds (on the fake clock) before its connection fails.
        let tries = refreshAnswers(device, [nil, Reply.json(sessionAnswer())]) { number in
            if number == 1 {
                clock.advance(by: .seconds(8))
            }
        }
        let session = device.newSession(now: clock.reading)

        let error = await failure { try await session.refresh() }

        XCTAssertEqual(tries.value, 1, "a try was made although 8 seconds had passed since the first")
        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertEqual(device.tokens.stored, "refresh-0")
    }

    func test_NFR_06_a_second_try_within_the_8_seconds_is_made_and_a_third_after_them_is_not() async throws {
        let device = Device(refreshToken: "refresh-0")
        let clock = FakeClock()
        let tries = refreshAnswers(device, [nil, nil, Reply.json(sessionAnswer())]) { number in
            // The first try fails after 7.9 seconds: still time for a second one, which fails after 0.2 more.
            clock.advance(by: number == 1 ? .milliseconds(7900) : .milliseconds(200))
        }
        let session = device.newSession(now: clock.reading)

        let error = await failure { try await session.refresh() }

        XCTAssertEqual(tries.value, 2, "expected one more try within the 8 seconds and none after them")
        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
    }

    func test_NFR_06_a_refresh_that_ran_into_the_time_limit_is_not_asked_again() async throws {
        let device = Device(refreshToken: "refresh-0")
        let tries = Locked(0)
        device.transport.on("POST", "/auth/refresh") { _ in
            tries.withLock { $0 += 1 }
            return try await Reply.hang()
        }
        let session = device.newSession(timeout: .milliseconds(40))

        let error = await failure { try await session.refresh() }

        // It may have reached the server and rotated the token: asking again and giving up on slow answers is how a
        // login gets lost on a slow network.
        XCTAssertEqual(tries.value, 1)
        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertEqual((error as? NetworkError)?.kind, .timedOut, "a time limit must be told apart from a failed connection")
        XCTAssertEqual(session.status, .unknown)
        XCTAssertEqual(device.tokens.stored, "refresh-0")
    }

    func test_NFR_06_an_answer_of_any_kind_is_not_asked_again() async throws {
        let answers: [(String, HTTPResponse)] = [
            ("200", Reply.json(sessionAnswer())),
            ("401", Reply.problem(401, "invalid_refresh_token")),
            ("500", Reply.problem(500, "internal_error")),
            ("503", Reply.problem(503, "service_unavailable")),
            ("502 of a proxy", Reply.text("<html>Bad Gateway</html>", status: 502)),
        ]
        for (name, answer) in answers {
            let device = Device(refreshToken: "refresh-0")
            let tries = refreshAnswers(device, [answer, Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2"))])
            let session = device.newSession()

            _ = await failure { try await session.refresh() }

            XCTAssertEqual(tries.value, 1, name)
        }
    }

    func test_NFR_05_callers_at_the_same_moment_share_the_tries() async throws {
        let device = Device(refreshToken: "refresh-0")
        let tries = refreshAnswers(device, [nil, nil, Reply.json(sessionAnswer())]) { _ in
            Thread.sleep(forTimeInterval: 0.01)
        }
        let session = device.newSession()

        async let first = failure { try await session.refresh() }
        async let second = failure { try await session.refresh() }
        async let third = failure { try await session.refresh() }
        let errors = await [first, second, third]

        XCTAssertTrue(errors.allSatisfy { $0 == nil }, "\(errors)")
        XCTAssertEqual(tries.value, 3, "one series of tries for all three callers")
        XCTAssertEqual(device.tokens.stored, "refresh-1")
    }

    func test_NFR_06_a_logout_an_end_or_a_login_between_the_tries_ends_them_and_adopts_nothing() async throws {
        for between in ["logOut", "end", "logIn"] {
            let device = Device()
            let gate = Gate()
            let asked = Locked(false)
            let tries = Locked(0)
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
            let session = device.newSession()
            try await session.logIn(login)
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
            device.transport.on("POST", "/auth/refresh") { _ in
                let number = tries.withLock { count -> Int in
                    count += 1
                    return count
                }
                if number == 1 {
                    asked.value = true
                    await gate.wait()
                    throw ConnectionLost()
                }
                return Reply.json(sessionAnswer(access: "access-late", refresh: "refresh-late"))
            }
            let refreshing = Task { try await session.refresh() }
            let arrived = await eventually { asked.value }
            XCTAssertTrue(arrived, "\(between): the refresh was never sent")

            switch between {
            case "logOut": await session.logOut()
            case "end": session.end()
            default: try await session.logIn(login)
            }
            await gate.open()
            _ = try? await refreshing.value

            XCTAssertEqual(tries.value, 1, "\(between): the refresh was tried again after the session it was for was over")
            XCTAssertNotEqual(session.accessToken, "access-late", between)
            XCTAssertFalse(device.tokens.writes.contains("refresh-late"), between)
            if between == "logIn" {
                XCTAssertEqual(session.accessToken, "access-new")
                XCTAssertEqual(device.tokens.stored, "refresh-new")
            } else {
                XCTAssertEqual(session.status, .signedOut, between)
                XCTAssertNil(session.accessToken, between)
            }
        }
    }

    // What the network error says, everywhere it is made (needed for the rule above).

    func test_NFR_03_a_network_error_tells_a_failed_connection_from_a_time_limit() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(login)
        let api = device.newAPI(session, timeout: .milliseconds(40))

        device.transport.on("GET", "/me") { _ in throw ConnectionLost() }
        let failed = await failure { try await api.send(Endpoint(.get, "/me", as: NoContent.self)) }
        device.transport.on("GET", "/me") { _ in try await Reply.hang() }
        let timedOut = await failure { try await api.send(Endpoint(.get, "/me", as: NoContent.self)) }

        XCTAssertEqual((failed as? NetworkError)?.kind, .connectionFailed, "\(String(describing: failed))")
        XCTAssertEqual((timedOut as? NetworkError)?.kind, .timedOut, "\(String(describing: timedOut))")
    }
}
