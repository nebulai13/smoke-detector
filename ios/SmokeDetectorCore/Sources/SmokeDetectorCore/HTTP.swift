import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

// The network behind a small protocol (HLD §6.5): the session and the API send `HTTPRequest`s through an
// `HTTPTransport`. The app uses `URLSessionTransport`; the tests use a fake transport and open no socket.
//
// Different from the web core: there is no cookie anywhere. The web app lets the browser keep the refresh token
// in an `HttpOnly` cookie (`credentials: 'same-origin'`); a native app asks for `refreshIn: body` and sends the
// token in the JSON body of `/auth/refresh` and `/auth/logout` (`api/openapi.yaml`, `LoginRequest.refreshIn`,
// `RefreshTokenRequest`). A transport must therefore neither store nor send cookies.

/// What the core sends. Header names as the core writes them (`Authorization`, `Content-Type`, `Accept`).
public struct HTTPRequest: Sendable, Equatable {
    public var method: String
    public var url: URL
    public var headers: [String: String]
    public var body: Data?

    public init(method: String, url: URL, headers: [String: String] = [:], body: Data? = nil) {
        self.method = method
        self.url = url
        self.headers = headers
        self.body = body
    }
}

extension HTTPRequest: CustomStringConvertible, CustomDebugStringConvertible {
    /// Method and URL, and the names of the headers. Never the value of `Authorization` and never the body: a
    /// request printed to a log must not carry a token or a password (NFR-06).
    public var description: String { "not built yet" } // NOT BUILT YET

    /// The same as `description`.
    public var debugDescription: String { "not built yet" } // NOT BUILT YET
}

/// An answer of the server, whatever its status.
public struct HTTPResponse: Sendable, Equatable {
    public var status: Int
    /// Header names as the server sent them: look them up without regard to case (`Retry-After`, `retry-after`).
    public var headers: [String: String]
    public var body: Data

    public init(status: Int, headers: [String: String] = [:], body: Data = Data()) {
        self.status = status
        self.headers = headers
        self.body = body
    }
}

/// Sends one request and returns the answer, whatever its status. Throws (any error) when there is no answer at
/// all: no connection, DNS failure, connection reset. The core turns such a throw into `NetworkError`.
///
/// A transport need not honour a time limit or cancellation: the core gives a request up after its time limit
/// itself (`NetworkError`), whether or not the transport stops.
public protocol HTTPTransport: Sendable {
    func send(_ request: HTTPRequest) async throws -> HTTPResponse
}

/// The transport of the app: `URLSession`, without cookies (`httpShouldSetCookies = false`, no cookie storage) and
/// without a cache (`urlCache = nil`; the server answers `Cache-Control: no-store` anyway).
public struct URLSessionTransport: HTTPTransport {
    public init() {}

    public func send(_ request: HTTPRequest) async throws -> HTTPResponse {
        throw NotBuiltYet()
    }
}
