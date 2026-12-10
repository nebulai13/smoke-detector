import Foundation
import SmokeDetectorCore
import XCTest

// Audit finding 12: where requests may go (NFR-05 "HTTPS only", NFR-06).
//
// - `URLSessionTransport` does not follow redirects: a 3xx is returned as the answer, and nothing is sent to where it
//   points. (Followed, a `POST /auth/refresh` is sent again with its body, the refresh token, to the other host:
//   checked in the container, where `URLSession` follows by default.) Tested against a loopback server, so it runs
//   on Linux and on Apple platforms alike. Hint for the change: on Linux only a delegate of the SESSION is asked
//   (`urlSession(_:task:willPerformHTTPRedirection:newRequest:completionHandler:)` answering `nil`); a delegate
//   passed to `data(for:delegate:)` is ignored there (checked in `swift:6.1-noble`).
// - A base URL that is not https is refused when the session and the API are made: neither sends anything, every
//   call that would send throws `InsecureBaseURL`. Allowed besides https: http to `localhost` and `127.0.0.1` (a
//   server on the developer's machine). Decided: the initialisers stay non-throwing (a throwing one would break the
//   screens' slice, which constructs them without `try`); "refused" means "made unusable", checked at every call.

final class TransportSafetyTests: XCTestCase {
    func test_NFR_05_the_transport_does_not_follow_a_redirect_to_another_host_and_returns_it_as_the_answer() async throws {
        let elsewhere = LoopbackServer { _ in "HTTP/1.1 200 OK\r\nContent-Length: 6\r\nConnection: close\r\n\r\nstolen" }
        // Another host: `localhost` is not `127.0.0.1` (by name), and the port is another one.
        let target = "http://localhost:\(elsewhere.port)/collect"
        let api = LoopbackServer { _ in
            "HTTP/1.1 307 Temporary Redirect\r\nLocation: \(target)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        }
        defer {
            api.stop()
            elsewhere.stop()
        }
        let request = HTTPRequest(
            method: "POST",
            url: URL(string: "http://127.0.0.1:\(api.port)/api/v1/auth/refresh")!,
            headers: ["Content-Type": "application/json", "Accept": "application/json"],
            body: Data(#"{"refreshToken":"refresh-secret"}"#.utf8)
        )

        let response = try await URLSessionTransport().send(request)

        XCTAssertEqual(api.requests, ["POST /api/v1/auth/refresh HTTP/1.1"])
        XCTAssertEqual(elsewhere.requests, [], "the redirect was followed: the request went to the other host")
        XCTAssertEqual(response.status, 307)
    }

    private let refused = [
        "http://api.test/api/v1",
        "http://smoke-detector.witch13.org/api/v1",
        "http://localhost.evil.example/api/v1",
        "http://127.0.0.1.evil.example/api/v1",
        "ftp://smoke-detector.witch13.org/api/v1",
    ]

    func test_NFR_05_a_session_made_with_a_base_url_that_is_not_https_sends_nothing() async throws {
        for text in refused {
            let device = Device(refreshToken: "refresh-0")
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("POST", "/auth/verify-email") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
            let url = URL(string: text)!
            let session = Session(baseURL: url, transport: device.transport, tokenStore: device.tokens, flags: device.flags)

            let restoring = await failure { try await session.restore() }
            let loggingIn = await failure { try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw")) }
            let verifying = await failure { try await session.verifyEmail(VerifyEmailRequest(token: "link-token", password: "pw")) }
            await session.logOut()

            XCTAssertEqual(restoring as? InsecureBaseURL, InsecureBaseURL(url: url), "\(text): \(String(describing: restoring))")
            XCTAssertEqual(loggingIn as? InsecureBaseURL, InsecureBaseURL(url: url), "\(text): \(String(describing: loggingIn))")
            XCTAssertEqual(verifying as? InsecureBaseURL, InsecureBaseURL(url: url), "\(text): \(String(describing: verifying))")
            XCTAssertEqual(device.transport.calls, [], "\(text): something was sent")
            XCTAssertNotEqual(session.status, .signedIn, text)
        }
    }

    func test_NFR_05_an_api_made_with_a_base_url_that_is_not_https_sends_nothing() async throws {
        for text in refused {
            let device = Device()
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("GET", "/me") { _ in Reply.json([:]) }
            let session = device.newSession()
            try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
            let url = URL(string: text)!
            let api = API(baseURL: url, session: session, transport: device.transport)

            let error = await failure { try await api.send(Endpoint(.get, "/me", as: NoContent.self)) }

            XCTAssertEqual(error as? InsecureBaseURL, InsecureBaseURL(url: url), "\(text): \(String(describing: error))")
            XCTAssertEqual(device.transport.calls, ["POST /auth/login"], "\(text): the request was sent (with the access token)")
        }
    }

    func test_NFR_05_https_and_plain_http_to_the_developers_own_machine_are_allowed() async throws {
        for text in ["https://smoke-detector.witch13.org/api/v1", "http://localhost/api/v1", "http://localhost:8080/api/v1", "http://127.0.0.1:8080/api/v1"] {
            let device = Device()
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("GET", "/me") { _ in Reply.noContent() }
            let url = URL(string: text)!
            let session = Session(baseURL: url, transport: device.transport, tokenStore: device.tokens, flags: device.flags)
            let api = API(baseURL: url, session: session, transport: device.transport)

            try await session.logIn(LogInRequest(email: "anna@example.org", password: "pw"))
            _ = try await api.send(Endpoint(.get, "/me", as: NoContent.self))

            XCTAssertEqual(device.transport.calls, ["POST /auth/login", "GET /me"], text)
        }
    }
}
