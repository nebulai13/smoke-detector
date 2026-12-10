import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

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

extension Endpoint: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    /// The method and the path as the contract writes it, and whether there is a body: never the body itself, nor
    /// the values of the parameters (a body may carry a password, `DeleteMeRequest`; NFR-06).
    public var description: String {
        "Endpoint(\(method.rawValue) \(path), body: \(body == nil ? "none" : redacted))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["method": method.rawValue, "path": path, "body": body == nil ? "none" : redacted])
    }
}

/// The API, sharing one `Session`. Every request carries `Accept: application/json, application/problem+json` and,
/// while there is an access token, `Authorization: Bearer <token>`; never a cookie.
public final class API: Sendable {
    private let root: String
    /// Set for a base URL that is not https: then every call throws it and nothing is sent (NFR-05).
    private let insecure: InsecureBaseURL?
    private let session: Session
    private let transport: any HTTPTransport
    private let timeout: Duration
    private let asUser: String?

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
    ) {
        root = apiRoot(of: baseURL)
        insecure = insecurity(of: baseURL)
        self.session = session
        self.transport = transport
        self.timeout = timeout
        self.asUser = asUser
    }

    /// Sends the request and decodes the success (200, 201, 202, 204). Throws `InsecureBaseURL`, and sends nothing,
    /// when the API was made with a base URL that is not https. A success whose body does not decode is
    /// `APIProblem` `unexpected_response` with the status of the answer.
    ///
    /// On `401` with the type `unauthorized` (and no other type: a wrong password, `invalid_credentials`, is a 401
    /// too), and only for a request sent with a token of the session that is still the same (`generation`), the
    /// access token is renewed once (`Session.refresh()`, shared with every other request that finds it expired;
    /// a token another request renewed meanwhile is used as it is) and the request is sent again. A second refusal
    /// is thrown as it is. When the token cannot be renewed the first problem is thrown; when the renewal gets no
    /// answer, its `NetworkError` is thrown (a missing connection, as everywhere).
    public func send<Response>(_ endpoint: Endpoint<Response>) async throws -> Response {
        if let insecure {
            throw insecure
        }
        // Before anything is read or sent: a path parameter must not lead the request elsewhere.
        let url = try url(of: endpoint)
        let body = try endpoint.body.map { try JSONEncoder().encode($0) }
        let (generationUsed, tokenUsed) = session.snapshot()
        let response = try await sendOnce(endpoint.method, url, body, token: tokenUsed)
        if response.isSuccess {
            return try decode(response)
        }
        let problem = APIProblem(response: response)
        // Only an expired or unknown access token is renewed: a new token would not change a wrong password. And
        // only for a request of the session that is still the same: after a log out (or a log in of somebody
        // else) a renewal would act on behalf of a session that is gone.
        guard problem.status == 401, problem.type == "unauthorized", let tokenUsed, session.generation == generationUsed else {
            throw problem
        }
        // Another request may have renewed the token while this one was in the air.
        let renewed: Bool
        if let current = session.accessToken, current != tokenUsed {
            renewed = true
        } else {
            renewed = try await session.refresh()
        }
        let (generationNow, renewedToken) = session.snapshot()
        guard renewed, let renewedToken, generationNow == generationUsed else {
            throw problem
        }
        let again = try await sendOnce(endpoint.method, url, body, token: renewedToken)
        if again.isSuccess {
            return try decode(again)
        }
        // Refused again, also with 401: there is no second renewal.
        throw APIProblem(response: again)
    }

    private func sendOnce(_ method: HTTPMethod, _ url: URL, _ body: Data?, token: String?) async throws -> HTTPResponse {
        // Checked at the very place where the token is attached: a renewal in the middle of a sync is checked too.
        if let asUser, let owner = AccessToken.userId(of: token), owner != asUser {
            throw WrongAccountError()
        }
        var headers = ["Accept": acceptHeader]
        if let token {
            headers["Authorization"] = "Bearer \(token)"
        }
        if body != nil {
            headers["Content-Type"] = "application/json"
        }
        return try await perform(
            HTTPRequest(method: method.rawValue, url: url, headers: headers, body: body),
            via: transport,
            timeout: timeout
        )
    }

    /// The body of a success. Nothing (204, or an empty body) is only right for `NoContent`; a body that is not
    /// what the endpoint says (a captive portal's login page with 200) is `unexpected_response`, never wrong data.
    private func decode<Response: Decodable>(_ response: HTTPResponse) throws -> Response {
        if response.status == 204 || response.body.isEmpty {
            if let nothing = NoContent() as? Response {
                return nothing
            }
            throw APIProblem.unexpected(status: response.status)
        }
        do {
            return try JSONDecoder().decode(Response.self, from: response.body)
        } catch {
            throw APIProblem.unexpected(status: response.status)
        }
    }

    /// The URL below the API root, with the path parameters and the query percent-encoded.
    private func url<Response>(of endpoint: Endpoint<Response>) throws -> URL {
        for (name, value) in endpoint.pathParameters.sorted(by: { $0.key < $1.key }) where ["", ".", ".."].contains(value) {
            throw InvalidPathParameter(name: name, value: value)
        }
        var path = ""
        var rest = Substring(endpoint.path)
        while let open = rest.firstIndex(of: "{"), let close = rest[open...].firstIndex(of: "}") {
            path += rest[..<open]
            let name = String(rest[rest.index(after: open)..<close])
            guard let value = endpoint.pathParameters[name] else {
                // A parameter the caller did not give is as empty as one given empty.
                throw InvalidPathParameter(name: name, value: "")
            }
            path += percentEncoded(value)
            rest = rest[rest.index(after: close)...]
        }
        path += rest
        if !endpoint.query.isEmpty {
            path += "?" + endpoint.query.map { "\(percentEncoded($0.name))=\(percentEncoded($0.value))" }.joined(separator: "&")
        }
        return try apiURL(root: root, path: path)
    }
}

/// What every request of the core accepts: the data of a success, or a problem document.
let acceptHeader = "application/json, application/problem+json"

/// The API root as text, without the trailing slashes: paths of the contract begin with one.
func apiRoot(of baseURL: URL) -> String {
    var root = baseURL.absoluteString
    while root.hasSuffix("/") {
        root.removeLast()
    }
    return root
}

/// The URL of a path below the API root.
func apiURL(root: String, path: String) throws -> URL {
    guard let url = URL(string: root + path) else {
        throw URLError(.badURL)
    }
    return url
}

/// Everything but the unreserved characters of RFC 3986 percent-encoded: a value cannot add a `/`, a `?` or a `#`.
private func percentEncoded(_ value: String) -> String {
    value.addingPercentEncoding(withAllowedCharacters: unreserved) ?? ""
}

private let unreserved = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
