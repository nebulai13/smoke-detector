import Foundation
import SmokeDetectorCore
import XCTest

// The access to the API (HLD §6), ported from `web/src/core/api/api.test.ts`, one test per web test, in the same
// order: every call answers with the data of a success and throws for everything else.

/// The part of `Me` these tests read.
private struct Me: Decodable, Sendable, Equatable {
    var id: String
    var email: String
    var displayName: String
}

private struct DaysAnswer: Decodable, Sendable, Equatable {
    var days: [Day]
}

private let me: JSONValue = [
    "id": "00000000-0000-7000-8000-000000000001",
    "email": "anna@example.org",
    "displayName": "Anna",
    "avatar": "avatar-03",
    "locale": "de",
    "timeZone": "Europe/Berlin",
    "onboardingComplete": false,
]

private func authorization(_ request: HTTPRequest) -> String? {
    header("Authorization", of: request)
}

final class APITests: XCTestCase {
    /// Anna is logged in (`access-1`, `refresh-1`), with an API on the same device.
    private func signedIn(timeout: Duration = .seconds(30)) async throws -> (device: Device, session: Session, api: API) {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
        return (device, session, device.newAPI(session, timeout: timeout))
    }

    func test_sends_the_access_token_and_answers_with_the_data() async throws {
        let (device, _, api) = try await signedIn()
        let seen = Locked<String?>(nil)
        device.transport.on("GET", "/me") { request in
            seen.value = authorization(request)
            return Reply.json(me)
        }

        let answer = try await api.send(Endpoint(.get, "/me", as: Me.self))

        XCTAssertEqual(answer.displayName, "Anna")
        XCTAssertEqual(seen.value, "Bearer access-1")
    }

    func test_sends_a_body_as_JSON_and_fills_path_and_query_parameters() async throws {
        let (device, _, api) = try await signedIn()
        let seen = Locked<[String]>([])
        device.transport.on("POST", "/logs/sync") { request in
            seen.withLock { $0.append("POST \(FakeTransport.path(of: request.url)) \(header("Content-Type", of: request) ?? "-")") }
            return Reply.json(["results": [], "days": []])
        }
        device.transport.on("POST", "/days/:date/check-in") { request in
            seen.withLock { $0.append("POST \(FakeTransport.path(of: request.url))") }
            return Reply.problem(409, "day_in_future")
        }
        device.transport.on("GET", "/days") { request in
            seen.withLock { $0.append("GET \(FakeTransport.path(of: request.url))?\(request.url.query ?? "")") }
            return Reply.json(["days": []])
        }
        let items = [LogItem(id: "00000000-0000-4000-8000-000000000001", smokedAt: "2026-11-17T08:15:00Z", productType: .cigarette, count: 1)]

        let synced = try await api.send(Endpoint(.post, "/logs/sync", body: LogSyncRequest(items: items), as: LogSyncResult.self))
        let days = try await api.send(Endpoint(.get, "/days", query: [QueryItem("from", "2026-11-10"), QueryItem("to", "2026-11-17")], as: DaysAnswer.self))
        let refused = await failure {
            try await api.send(Endpoint(.post, "/days/{date}/check-in", pathParameters: ["date": "2026-11-18"], as: NoContent.self))
        }

        XCTAssertEqual(synced, LogSyncResult(results: [], days: []))
        XCTAssertEqual(days, DaysAnswer(days: []))
        let syncRequest = device.transport.sent.first { $0.url.path.hasSuffix("/logs/sync") }
        XCTAssertEqual(body(of: syncRequest), ["items": [["id": "00000000-0000-4000-8000-000000000001", "smokedAt": "2026-11-17T08:15:00Z", "productType": "cigarette", "count": 1]]])
        XCTAssertEqual((refused as? APIProblem)?.status, 409)
        XCTAssertEqual((refused as? APIProblem)?.type, "day_in_future")
        XCTAssertEqual(seen.value, [
            "POST /logs/sync application/json",
            "GET /days?from=2026-11-10&to=2026-11-17",
            "POST /days/2026-11-18/check-in",
        ])
    }

    func test_answers_with_nothing_for_a_success_without_a_body() async throws {
        let (device, _, api) = try await signedIn()
        device.transport.on("DELETE", "/me") { _ in Reply.noContent() }

        let answer = try await api.send(Endpoint(.delete, "/me", body: ["password": "pw"] as JSONValue, as: NoContent.self))

        XCTAssertEqual(answer, NoContent())
    }

    func test_throws_the_problem_of_the_server_with_its_field_errors() async throws {
        let (device, _, api) = try await signedIn()
        device.transport.on("PUT", "/me/plan") { _ in
            Reply.problem(422, "validation_failed", ["errors": [["field": "target", "code": "must_be_below_baseline", "message": "Must be below the current baseline."]]])
        }
        let plan: JSONValue = ["startingBaseline": 12, "goalMode": "reduce", "target": 12, "taperSpeed": "normal", "defaultProduct": "rolled"]

        let error = await failure { try await api.send(Endpoint(.put, "/me/plan", body: plan, as: NoContent.self)) }

        let problem = try XCTUnwrap(error as? APIProblem, "\(String(describing: error))")
        XCTAssertEqual(problem.status, 422)
        XCTAssertEqual(problem.type, "validation_failed")
        XCTAssertEqual(problem.errors, [FieldError(field: "target", code: "must_be_below_baseline", message: "Must be below the current baseline.")])
    }

    func test_tells_how_long_to_wait_when_the_server_says_so() async throws {
        let (device, _, api) = try await signedIn()
        device.transport.on("GET", "/me/export") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "120"]) }

        let error = await failure { try await api.send(Endpoint(.get, "/me/export", as: JSONValue.self)) }

        let problem = try XCTUnwrap(error as? APIProblem, "\(String(describing: error))")
        XCTAssertEqual(problem.status, 429)
        XCTAssertEqual(problem.type, "rate_limited")
        XCTAssertEqual(problem.retryAfterSeconds, 120)
    }

    func test_turns_an_answer_that_is_no_problem_document_into_a_problem_with_the_status() async throws {
        let (device, _, api) = try await signedIn()
        // What a proxy or the hosting sends when the application is down.
        device.transport.on("GET", "/me") { _ in Reply.text("<html>Bad Gateway</html>", status: 502) }

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        let problem = try XCTUnwrap(error as? APIProblem, "\(String(describing: error))")
        XCTAssertEqual(problem.status, 502)
        XCTAssertEqual(problem.type, APIProblem.unexpectedResponse)
    }

    func test_NFR_03_a_request_that_does_not_reach_the_server_is_a_network_error_not_a_problem() async throws {
        let (device, _, api) = try await signedIn()
        device.transport.on("GET", "/me") { _ in throw ConnectionLost() }

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
    }

    func test_NFR_05_an_expired_access_token_is_renewed_once_and_the_request_is_sent_again() async throws {
        let (device, session, api) = try await signedIn()
        let tokensSeen = Locked<[String?]>([])
        device.transport.on("GET", "/me") { request in
            let token = authorization(request)
            tokensSeen.withLock { $0.append(token) }
            return token == "Bearer access-2" ? Reply.json(me) : Reply.problem(401, "unauthorized", headers: ["WWW-Authenticate": "Bearer"])
        }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2")) }

        let answer = try await api.send(Endpoint(.get, "/me", as: Me.self))

        XCTAssertEqual(answer.email, "anna@example.org")
        XCTAssertEqual(tokensSeen.value, ["Bearer access-1", "Bearer access-2"])
        XCTAssertEqual(session.accessToken, "access-2")
    }

    func test_NFR_05_requests_that_find_the_token_expired_at_the_same_moment_renew_it_once() async throws {
        let (device, _, api) = try await signedIn()
        let refreshes = Locked(0)
        device.transport.on("GET", "/me") { request in
            authorization(request) == "Bearer access-2" ? Reply.json(me) : Reply.problem(401, "unauthorized")
        }
        device.transport.on("GET", "/me/dashboard") { request in
            authorization(request) == "Bearer access-2" ? Reply.problem(409, "plan_required") : Reply.problem(401, "unauthorized")
        }
        device.transport.on("POST", "/auth/refresh") { _ in
            refreshes.withLock { $0 += 1 }
            try await Task.sleep(for: .milliseconds(20))
            return Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2"))
        }

        async let profile = api.send(Endpoint(.get, "/me", as: Me.self))
        async let dashboard = failure { try await api.send(Endpoint(.get, "/me/dashboard", as: JSONValue.self)) }
        let (answer, refused) = try await (profile, dashboard)

        XCTAssertEqual(answer.id, "00000000-0000-7000-8000-000000000001")
        XCTAssertEqual((refused as? APIProblem)?.status, 409)
        XCTAssertEqual((refused as? APIProblem)?.type, "plan_required")
        XCTAssertEqual(refreshes.value, 1)
    }

    func test_NFR_05_when_the_token_cannot_be_renewed_the_user_is_signed_out_and_the_request_fails_as_unauthorized() async throws {
        let (device, session, api) = try await signedIn()
        let calls = Locked(0)
        device.transport.on("GET", "/me") { _ in
            calls.withLock { $0 += 1 }
            return Reply.problem(401, "unauthorized")
        }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        XCTAssertEqual((error as? APIProblem)?.status, 401)
        XCTAssertEqual((error as? APIProblem)?.type, "unauthorized")
        XCTAssertEqual(session.status, .signedOut)
        // Not sent a second time: there is no new token to send it with.
        XCTAssertEqual(calls.value, 1)
    }

    func test_NFR_05_a_request_that_is_refused_again_with_the_new_token_is_not_renewed_a_second_time() async throws {
        let (device, _, api) = try await signedIn()
        let refreshes = Locked(0)
        device.transport.on("GET", "/me") { _ in Reply.problem(401, "unauthorized") }
        device.transport.on("POST", "/auth/refresh") { _ in
            refreshes.withLock { $0 += 1 }
            return Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2"))
        }

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        XCTAssertEqual((error as? APIProblem)?.status, 401)
        XCTAssertEqual((error as? APIProblem)?.type, "unauthorized")
        XCTAssertEqual(refreshes.value, 1)
    }

    func test_FR_ACC_08_a_wrong_password_is_no_reason_to_renew_the_token() async throws {
        let (device, session, api) = try await signedIn()
        let refreshes = Locked(0)
        device.transport.on("DELETE", "/me") { _ in Reply.problem(401, "invalid_credentials", ["detail": "The password is wrong."]) }
        device.transport.on("POST", "/auth/refresh") { _ in
            refreshes.withLock { $0 += 1 }
            return Reply.json(sessionAnswer())
        }

        let error = await failure { try await api.send(Endpoint(.delete, "/me", body: ["password": "wrong"] as JSONValue, as: NoContent.self)) }

        XCTAssertEqual((error as? APIProblem)?.status, 401)
        XCTAssertEqual((error as? APIProblem)?.type, "invalid_credentials")
        XCTAssertEqual(refreshes.value, 0)
        XCTAssertEqual(session.status, .signedIn)
    }

    func test_sends_no_token_when_nobody_is_signed_in() async throws {
        let device = Device()
        let seen = Locked<[String?]>([])
        device.transport.on("GET", "/legal/consents") { request in
            seen.withLock { $0.append(authorization(request)) }
            return Reply.json(["age18": "v1", "art9": "v1", "privacy": "v1"])
        }
        let api = device.newAPI(device.newSession())

        _ = try await api.send(Endpoint(.get, "/legal/consents", as: JSONValue.self))

        XCTAssertEqual(seen.value, [nil])
    }

    func test_NFR_05_sends_the_token_to_the_API_root_only_and_never_a_cookie() async throws {
        // Adapted (web: "sends cookies and the token to the app's own origin only", `credentials: 'same-origin'`).
        // A native app has no origin and no cookies: every request goes below the configured API root, and none
        // carries a cookie.
        let (device, _, api) = try await signedIn()
        device.transport.on("GET", "/me") { _ in Reply.json(me) }

        _ = try await api.send(Endpoint(.get, "/me", as: Me.self))

        XCTAssertEqual(device.transport.calls, ["POST /auth/login", "GET /me"])
        for request in device.transport.sent {
            XCTAssertTrue(request.url.absoluteString.hasPrefix("\(baseURLString)/"), request.url.absoluteString)
            XCTAssertNil(header("Cookie", of: request))
        }
        XCTAssertEqual(authorization(try XCTUnwrap(device.transport.sent.last)), "Bearer access-1")
    }

    func test_NFR_05_a_request_that_comes_back_unauthorized_after_the_user_logged_out_does_not_sign_the_user_in_again() async throws {
        let (device, session, api) = try await signedIn()
        let refreshes = Locked(0)
        let gate = Gate()
        let arrived = Locked(false)
        device.transport.on("GET", "/me") { _ in
            arrived.value = true
            await gate.wait()
            return Reply.problem(401, "unauthorized")
        }
        device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        device.transport.on("POST", "/auth/refresh") { _ in
            refreshes.withLock { $0 += 1 }
            return Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2"))
        }

        let request = Task { await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) } }
        let received = await eventually { arrived.value }
        XCTAssertTrue(received, "the request was never sent")
        await session.logOut()
        await gate.open()
        let error = await request.value

        XCTAssertEqual((error as? APIProblem)?.status, 401)
        XCTAssertEqual((error as? APIProblem)?.type, "unauthorized")
        XCTAssertEqual(refreshes.value, 0)
        XCTAssertEqual(session.status, .signedOut)
        XCTAssertNil(session.accessToken)
    }

    func test_NFR_05_a_path_parameter_cannot_lead_the_request_to_another_path() async throws {
        let (device, _, api) = try await signedIn()

        for date in ["..", ".", ""] {
            let error = await failure {
                try await api.send(Endpoint(.post, "/days/{date}/check-in", pathParameters: ["date": date], as: NoContent.self))
            }

            // Refused before anything is sent (a request no test expects would fail the test).
            XCTAssertEqual(error as? InvalidPathParameter, InvalidPathParameter(name: "date", value: date), "\"\(date)\"")
        }
        XCTAssertEqual(device.transport.calls, ["POST /auth/login"])
    }

    func test_turns_a_success_that_is_not_what_the_contract_says_into_a_problem_not_into_wrong_data() async throws {
        let (device, _, api) = try await signedIn()
        // What a captive portal answers: 200 and a login page.
        device.transport.on("GET", "/me") { _ in Reply.text("<html>Please log in to the Wi-Fi</html>", status: 200) }

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        let problem = try XCTUnwrap(error as? APIProblem, "\(String(describing: error))")
        XCTAssertEqual(problem.status, 200)
        XCTAssertEqual(problem.type, APIProblem.unexpectedResponse)
    }

    func test_NFR_03_a_request_that_gets_no_answer_in_time_is_given_up_as_a_network_error() async throws {
        let (device, _, api) = try await signedIn(timeout: .milliseconds(40))
        device.transport.on("GET", "/me") { _ in try await Reply.hang() }
        let clock = ContinuousClock()
        let started = clock.now

        let error = await failure { try await api.send(Endpoint(.get, "/me", as: Me.self)) }

        XCTAssertTrue(error is NetworkError, "\(String(describing: error))")
        XCTAssertLessThan(clock.now - started, .seconds(1), "given up after the time limit, not when the transport stopped")
    }
}
