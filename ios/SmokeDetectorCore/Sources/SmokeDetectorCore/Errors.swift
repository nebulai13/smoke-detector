import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

// What a call of the core throws (web: `web/src/core/api/errors.ts`).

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

    /// An answer that is not what the contract says, with its status.
    static func unexpected(status: Int, retryAfterSeconds: Int? = nil) -> APIProblem {
        APIProblem(status: status, type: unexpectedResponse, title: "Unexpected response", retryAfterSeconds: retryAfterSeconds)
    }

    /// The problem of an error answer. Its status is the status of the answer, whatever the document says. A body
    /// that is no problem document (no `type` text and `status` number) is `unexpected_response`; a `title` that is
    /// no text is replaced by the type; field errors that are not well formed are left out, as on the web.
    init(response: HTTPResponse) {
        let retryAfter = Self.retryAfterSeconds(response.header("Retry-After"))
        guard let document = try? JSONDecoder().decode(ProblemDocument.self, from: response.body) else {
            self = .unexpected(status: response.status, retryAfterSeconds: retryAfter)
            return
        }
        self.init(
            status: response.status,
            type: document.type,
            title: document.title ?? document.type,
            detail: document.detail,
            errors: document.errors,
            retryAfterSeconds: retryAfter
        )
    }

    /// `Retry-After` when it is a whole number of seconds; its other form, a date, is not used by the server.
    private static func retryAfterSeconds(_ header: String?) -> Int? {
        guard let text = header?.trimmingCharacters(in: .whitespaces), !text.isEmpty,
              text.unicodeScalars.allSatisfy({ ("0"..."9").contains($0) })
        else {
            return nil
        }
        return Int(text)
    }
}

/// What the core reads of a problem document. Every member but `type` and `status` is read leniently: a server
/// (or a proxy) that sends something odd in them must not turn the problem into `unexpected_response`.
private struct ProblemDocument: Decodable {
    var type: String
    var title: String?
    var detail: String?
    var errors: [FieldError]?

    private enum CodingKeys: String, CodingKey {
        case type, status, title, detail, errors
    }

    /// One entry of `errors`, `nil` when it is not a well-formed `FieldError`.
    private struct MaybeFieldError: Decodable {
        var value: FieldError?

        init(from decoder: any Decoder) throws {
            value = try? FieldError(from: decoder)
        }
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        type = try container.decode(String.self, forKey: .type)
        // Required to be a number, as on the web; its value is not used (the status of the answer counts).
        _ = try container.decode(Double.self, forKey: .status)
        title = try? container.decode(String.self, forKey: .title)
        detail = try? container.decode(String.self, forKey: .detail)
        errors = (try? container.decode([MaybeFieldError].self, forKey: .errors))?.compactMap(\.value)
    }
}

/// A request that got no answer: no connection, DNS failure, connection reset, or no answer within the time limit
/// (30 seconds unless the caller says otherwise; NFR-03).
public struct NetworkError: Error, Sendable {
    /// Why there was no answer: the transport threw (no connection, DNS failure, connection reset), or the time limit ran out. Only a failed
    /// connection is worth asking again at once: a request that ran out of time may still have reached the server.
    public enum Kind: String, Sendable, Equatable {
        case connectionFailed
        case timedOut
    }

    /// What the transport threw, as text, for diagnosis. Never holds a token.
    public var reason: String
    /// See `Kind`.
    public var kind: Kind

    public init(reason: String, kind: Kind = .connectionFailed) {
        self.reason = reason
        self.kind = kind
    }

    /// The reason of a throw of the transport: its type, and for a `URLError` its code. Not the error's own
    /// description, which could quote anything (a URL, a header) and is not the core's to print.
    static func reason(for error: any Error) -> String {
        if let urlError = error as? URLError {
            return "URLError \(urlError.code.rawValue)"
        }
        return "\(type(of: error))"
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

/// A base URL that is not `https` (NFR-05): a `Session` or an `API` made with one sends nothing and throws this from
/// every call that would send (`Session.logOut()`, which never throws, sends nothing). The initialisers do not throw:
/// "refused" means "made unusable", checked at every call. Plain `http` is allowed only for
/// `localhost` and `127.0.0.1` (a server on the developer's machine).
public struct InsecureBaseURL: Error, Equatable, Sendable {
    public var url: URL

    public init(url: URL) {
        self.url = url
    }
}
