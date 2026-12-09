import Foundation

// What a call of the core throws besides `NotBuiltYet` (web: `web/src/core/api/errors.ts`).

/// One entry of `errors` of a problem document (`FieldError` in `api/openapi.yaml`). Decide by `code`, never by
/// `message`.
public struct FieldError: Codable, Equatable, Sendable {
    public var field: String
    public var code: String
    public var message: String

    public init(field: String, code: String, message: String) {
        self.field = field
        self.code = code
        self.message = message
    }
}

/// An answer of the server that is not a success: its problem document (RFC 9457, `application/problem+json`).
///
/// Decide by `type` (a stable slug of the contract), never by `title` or `detail` (English, for developers). An
/// error answer that is no problem document (the HTML of a proxy, for example), and a success whose body is not
/// what the contract says (a captive portal's login page with 200), have the type `unexpected_response` and the
/// status of the answer.
public struct APIProblem: Error, Equatable, Sendable {
    public var status: Int
    public var type: String
    public var title: String
    public var detail: String?
    public var errors: [FieldError]?
    /// From the `Retry-After` header, when it is a whole number of seconds.
    public var retryAfterSeconds: Int?

    public init(status: Int, type: String, title: String, detail: String? = nil, errors: [FieldError]? = nil, retryAfterSeconds: Int? = nil) {
        self.status = status
        self.type = type
        self.title = title
        self.detail = detail
        self.errors = errors
        self.retryAfterSeconds = retryAfterSeconds
    }

    /// The type of an answer that is not what the contract says.
    public static let unexpectedResponse = "unexpected_response"
}

/// A request that got no answer: no connection, DNS failure, connection reset, or no answer within the time limit
/// (30 seconds unless the caller says otherwise; NFR-03).
public struct NetworkError: Error, Sendable {
    /// What the transport threw, as text, for diagnosis. Never holds a token.
    public var reason: String

    public init(reason: String) {
        self.reason = reason
    }
}

/// A request of one account that was not sent, because the access token it would have carried names another user
/// (the `sub` of the token, `AccessToken.userId(of:)`). Nothing went out (HLD §6.1, NFR-03).
///
/// On the web this happens when somebody else logs in in another tab. On iOS there are no tabs, but a logbook of one
/// user can still be sending while another user logs in on the same device: the guard stays.
public struct WrongAccountError: Error, Equatable, Sendable {
    public init() {}
}

/// A path parameter that is empty, `.` or `..`: the request would reach another path once the URL is resolved
/// (`/days/../me`). Refused before anything is sent (web: `RangeError`).
public struct InvalidPathParameter: Error, Equatable, Sendable {
    public var name: String
    public var value: String

    public init(name: String, value: String) {
        self.name = name
        self.value = value
    }
}
