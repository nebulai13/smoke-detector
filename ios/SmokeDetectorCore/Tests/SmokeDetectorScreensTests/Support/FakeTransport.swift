// Copied from SmokeDetectorCoreTests/Support/FakeTransport.swift (the core's tests are not changed; a test target cannot share
// another's support code). Keep the two copies alike.

import Foundation
import SmokeDetectorCore
import XCTest

// The fake server of the tests (the web tests use MSW). Answers only what a test told it to answer, in the shapes of
// `api/openapi.yaml`. A request that no test expects fails the test.

let baseURLString = "https://api.test/api/v1"
let baseURL = URL(string: baseURLString)!

/// What a transport throws when there is no answer at all (the web tests: `HttpResponse.error()`).
struct ConnectionLost: Error {}

/// What a hanging request throws when it gives up by itself after a few seconds (a test fails before that).
struct HangEnded: Error {}

final class FakeTransport: HTTPTransport, @unchecked Sendable {
    typealias Handler = @Sendable (HTTPRequest) async throws -> HTTPResponse

    private let lock = NSLock()
    private var routes: [(method: String, pattern: String, handler: Handler)] = []
    private var recorded: [HTTPRequest] = []

    /// Answers `method` on `pattern` (below the API root, `:name` for a path parameter) with `handler`, in place of
    /// an earlier handler for the same route (like MSW's `server.use`).
    func on(_ method: String, _ pattern: String, _ handler: @escaping Handler) {
        lock.withLock {
            routes.removeAll { $0.method == method && $0.pattern == pattern }
            routes.append((method, pattern, handler))
        }
    }

    /// Every request that reached the transport, in order.
    var sent: [HTTPRequest] {
        lock.withLock { recorded }
    }

    /// `"POST /auth/login"` for every request, in order; the path below the API root, with its query.
    var calls: [String] {
        sent.map { "\($0.method) \(Self.path(of: $0.url))\($0.url.query.map { "?\($0)" } ?? "")" }
    }

    func send(_ request: HTTPRequest) async throws -> HTTPResponse {
        let path = Self.path(of: request.url)
        let handler: Handler? = lock.withLock {
            recorded.append(request)
            return routes.last { $0.method == request.method && Self.matches($0.pattern, path) }?.handler
        }
        guard let handler else {
            XCTFail("A request no test expects: \(request.method) \(request.url.absoluteString)")
            throw ConnectionLost()
        }
        return try await handler(request)
    }

    /// The path below `/api/v1`.
    static func path(of url: URL) -> String {
        let path = url.path
        let root = baseURL.path
        return path.hasPrefix(root) ? String(path.dropFirst(root.count)) : path
    }

    private static func matches(_ pattern: String, _ path: String) -> Bool {
        let wanted = pattern.split(separator: "/", omittingEmptySubsequences: false)
        let got = path.split(separator: "/", omittingEmptySubsequences: false)
        guard wanted.count == got.count else {
            return false
        }
        return zip(wanted, got).allSatisfy { $0.hasPrefix(":") ? !$1.isEmpty : $0 == $1 }
    }
}

/// Answers of the fake server.
enum Reply {
    static func json(_ value: JSONValue, status: Int = 200, headers: [String: String] = [:]) -> HTTPResponse {
        HTTPResponse(status: status, headers: ["Content-Type": "application/json"].merging(headers) { $1 }, body: value.data)
    }

    /// A problem document (RFC 9457) as the server sends it.
    static func problem(_ status: Int, _ type: String, _ extra: [String: JSONValue] = [:], headers: [String: String] = [:]) -> HTTPResponse {
        let body = JSONValue.object(["type": .string(type), "title": .string(type), "status": .number(Double(status))]).merging(extra)
        return HTTPResponse(
            status: status,
            headers: ["Content-Type": "application/problem+json"].merging(headers) { $1 },
            body: body.data
        )
    }

    static func noContent() -> HTTPResponse {
        HTTPResponse(status: 204)
    }

    static func text(_ text: String, status: Int, contentType: String = "text/html") -> HTTPResponse {
        HTTPResponse(status: status, headers: ["Content-Type": contentType], body: Data(text.utf8))
    }

    /// A request that never gets an answer: it ignores cancellation (like a fetch that does not honour its abort
    /// signal) and gives up by itself only after 3 seconds, so a core that waits for it makes the test fail, not hang.
    static func hang() async throws -> HTTPResponse {
        await Task.detached {
            try? await Task.sleep(for: .seconds(3))
        }.value
        throw HangEnded()
    }
}

/// The JSON body of a request, `nil` without one.
func body(of request: HTTPRequest?) -> JSONValue? {
    JSONValue(data: request?.body)
}

/// A header of a request, looked up without regard to case.
func header(_ name: String, of request: HTTPRequest?) -> String? {
    request?.headers.first { $0.key.lowercased() == name.lowercased() }?.value
}
