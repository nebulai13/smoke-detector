import Foundation

// Calls of the API (web: `web/src/core/api/api.ts`). A call answers with the decoded body of a success and throws
// for everything else: `APIProblem` (the problem document of the server), `NetworkError` (no answer),
// `WrongAccountError` (the token is another user's), `InvalidPathParameter`.
//
// Different from the web core: no cookies (see `HTTP.swift`), and the calls are typed by hand with `Endpoint`
// instead of a generated client (see `Contract.swift`).

public enum HTTPMethod: String, Sendable {
    case get = "GET"
    case post = "POST"
    case put = "PUT"
    case patch = "PATCH"
    case delete = "DELETE"
}

/// A query parameter, in the order given.
public struct QueryItem: Sendable, Equatable {
    public var name: String
    public var value: String

    public init(_ name: String, _ value: String) {
        self.name = name
        self.value = value
    }
}

/// The answer of a success without a body (204, or an empty body).
public struct NoContent: Codable, Sendable, Equatable {
    public init() {}
}

/// One operation of the contract and what its success decodes to.
public struct Endpoint<Response: Decodable & Sendable>: Sendable {
    public var method: HTTPMethod
    /// The path below the API root as the contract writes it, with `{name}` for path parameters:
    /// `/days/{date}/check-in`.
    public var path: String
    /// The values of the path parameters, percent-encoded when the URL is made. Empty, `.` and `..` are refused
    /// (`InvalidPathParameter`) before anything is sent.
    public var pathParameters: [String: String]
    public var query: [QueryItem]
    /// Sent as JSON (`Content-Type: application/json`) when present.
    public var body: (any Encodable & Sendable)?

    public init(
        _ method: HTTPMethod,
        _ path: String,
        pathParameters: [String: String] = [:],
        query: [QueryItem] = [],
        body: (any Encodable & Sendable)? = nil,
        as response: Response.Type = Response.self
    ) {
        self.method = method
        self.path = path
        self.pathParameters = pathParameters
        self.query = query
        self.body = body
    }
}

/// The API, sharing one `Session`. Every request carries `Accept: application/json, application/problem+json` and,
/// while there is an access token, `Authorization: Bearer <token>`; never a cookie.
public final class API: Sendable {
    /// - Parameters:
    ///   - asUser: The user every request of this API is for. A request whose token names somebody else
    ///     (`AccessToken.userId(of:)`) is not sent and throws `WrongAccountError`: checked where the token is
    ///     attached, so the second try with a renewed token is checked too. A token that names nobody readable is
    ///     sent ("cannot tell" stops nothing).
    ///   - timeout: How long a request may wait for its answer; then it fails as `NetworkError` (NFR-03). The
    ///     request is given up even when the transport does not stop.
    public init(
        baseURL: URL,
        session: Session,
        transport: any HTTPTransport,
        timeout: Duration = .seconds(30),
        asUser: String? = nil
    ) {}

    /// Sends the request and decodes the success (200, 201, 202, 204). A success whose body does not decode is
    /// `APIProblem` `unexpected_response` with the status of the answer.
    ///
    /// On `401` with the type `unauthorized` (and no other type: a wrong password, `invalid_credentials`, is a 401
    /// too), and only for a request sent with a token of the session that is still the same (`generation`), the
    /// access token is renewed once (`Session.refresh()`, shared with every other request that finds it expired;
    /// a token another request renewed meanwhile is used as it is) and the request is sent again. A second refusal
    /// is thrown as it is. When the token cannot be renewed the first problem is thrown.
    public func send<Response>(_ endpoint: Endpoint<Response>) async throws -> Response {
        throw NotBuiltYet()
    }
}
