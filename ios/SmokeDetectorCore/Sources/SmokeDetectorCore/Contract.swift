import Foundation

// The shapes of `api/openapi.yaml` the core needs, written by hand (HLD §6 plans `swift-openapi-generator`; it
// needs Swift packages and a build plugin, and the core is meant to have no dependency: see `ios/README.md`).
// Names and members as in the contract. Optional members are left out of the JSON when they are `nil`.

/// `refreshIn` of `LoginRequest` and `VerifyEmailRequest`. The native app always asks for `body`.
public enum RefreshDelivery: String, Codable, Sendable {
    case body
    case cookie
}

/// `LoginRequest`.
public struct LoginRequestBody: Codable, Equatable, Sendable {
    public var email: String
    public var password: String
    public var deviceLabel: String?
    public var refreshIn: RefreshDelivery

    public init(email: String, password: String, deviceLabel: String? = nil, refreshIn: RefreshDelivery) {
        self.email = email
        self.password = password
        self.deviceLabel = deviceLabel
        self.refreshIn = refreshIn
    }
}

/// `VerifyEmailRequest`.
public struct VerifyEmailRequestBody: Codable, Equatable, Sendable {
    public var token: String
    public var password: String
    public var deviceLabel: String?
    public var refreshIn: RefreshDelivery

    public init(token: String, password: String, deviceLabel: String? = nil, refreshIn: RefreshDelivery) {
        self.token = token
        self.password = password
        self.deviceLabel = deviceLabel
        self.refreshIn = refreshIn
    }
}

/// `Session`: the answer of login, verify-email and refresh. In body mode (the native app) `refreshToken` is
/// present; an answer without it is not what the contract says.
public struct SessionBody: Codable, Equatable, Sendable {
    public var accessToken: String
    public var tokenType: String
    /// Seconds until the access token expires.
    public var expiresIn: Int
    public var refreshToken: String?

    public init(accessToken: String, tokenType: String = "Bearer", expiresIn: Int, refreshToken: String? = nil) {
        self.accessToken = accessToken
        self.tokenType = tokenType
        self.expiresIn = expiresIn
        self.refreshToken = refreshToken
    }
}

// What carries a password, a token or (at login) the e-mail address prints none of them (NFR-06): not by
// `description` and `debugDescription`, and not by reflection either (`dump`, `Mirror`, the debugger's `po`, a crash
// report), so a value printed while debugging cannot leak one.

/// Shown in place of a secret.
let redacted = "<redacted>"

extension SessionBody: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    /// Names `tokenType` and `expiresIn`, and shows both tokens as `<redacted>` (NFR-06: never logged).
    public var description: String {
        "SessionBody(accessToken: \(redacted), tokenType: \(tokenType), expiresIn: \(expiresIn), refreshToken: \(refreshToken == nil ? "nil" : redacted))"
    }

    /// The same as `description`.
    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: [
            "accessToken": redacted,
            "tokenType": tokenType,
            "expiresIn": expiresIn,
            "refreshToken": refreshToken == nil ? "nil" : redacted,
        ])
    }
}

extension LoginRequestBody: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var description: String {
        "LoginRequestBody(email: \(redacted), password: \(redacted), deviceLabel: \(deviceLabel ?? "nil"), refreshIn: \(refreshIn.rawValue))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["email": redacted, "password": redacted, "deviceLabel": deviceLabel ?? "nil", "refreshIn": refreshIn.rawValue])
    }
}

extension VerifyEmailRequestBody: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var description: String {
        "VerifyEmailRequestBody(token: \(redacted), password: \(redacted), deviceLabel: \(deviceLabel ?? "nil"), refreshIn: \(refreshIn.rawValue))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["token": redacted, "password": redacted, "deviceLabel": deviceLabel ?? "nil", "refreshIn": refreshIn.rawValue])
    }
}

extension RefreshTokenRequest: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var description: String { "RefreshTokenRequest(refreshToken: \(redacted))" }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["refreshToken": redacted])
    }
}

/// `RefreshTokenRequest`: the body of `/auth/refresh` and `/auth/logout` in body mode.
public struct RefreshTokenRequest: Codable, Equatable, Sendable {
    public var refreshToken: String

    public init(refreshToken: String) {
        self.refreshToken = refreshToken
    }
}

/// `ProductType`.
public enum ProductType: String, Codable, Sendable, CaseIterable {
    case cigarette, rolled, cigar, pipe, shisha, vape
    case heatedTobacco = "heated_tobacco"
    case other
}

/// `LogItem`: a log (`smokedAt`, `productType` and `count`, all three) or a deletion (`deleted: true` and nothing
/// else).
public struct LogItem: Codable, Equatable, Sendable {
    public var id: String
    /// UTC, whole seconds: `YYYY-MM-DDTHH:MM:SSZ`.
    public var smokedAt: String?
    public var productType: ProductType?
    public var count: Int?
    public var deleted: Bool?

    public init(id: String, smokedAt: String? = nil, productType: ProductType? = nil, count: Int? = nil, deleted: Bool? = nil) {
        self.id = id
        self.smokedAt = smokedAt
        self.productType = productType
        self.count = count
        self.deleted = deleted
    }

    /// The deletion of the log with this id.
    public static func deletion(of id: String) -> LogItem {
        LogItem(id: id, deleted: true)
    }
}

/// `LogSyncRequest`: at most `Logbook.syncBatchSize` items.
public struct LogSyncRequest: Codable, Equatable, Sendable {
    public var items: [LogItem]

    public init(items: [LogItem]) {
        self.items = items
    }
}

/// `LogItemResult`.
public struct LogItemResult: Codable, Equatable, Sendable {
    public enum Status: String, Codable, Sendable {
        case accepted, rejected
    }

    public var id: String
    public var status: Status
    /// Only with `rejected`. Kept as text: the contract may add reasons (`RejectReason` maps them).
    public var reason: String?

    public init(id: String, status: Status, reason: String? = nil) {
        self.id = id
        self.status = status
        self.reason = reason
    }
}

/// `Day`.
public struct Day: Codable, Equatable, Sendable {
    public enum Status: String, Codable, Sendable {
        case provisional, final
    }

    /// A local day of the user, `YYYY-MM-DD`.
    public var date: String
    public var count: Int
    public var limit: Int
    public var remaining: Int
    public var checkedIn: Bool
    public var status: Status

    public init(date: String, count: Int, limit: Int, remaining: Int, checkedIn: Bool, status: Status) {
        self.date = date
        self.count = count
        self.limit = limit
        self.remaining = remaining
        self.checkedIn = checkedIn
        self.status = status
    }
}

/// `LogSyncResult`.
public struct LogSyncResult: Codable, Equatable, Sendable {
    public var results: [LogItemResult]
    public var days: [Day]

    public init(results: [LogItemResult], days: [Day]) {
        self.results = results
        self.days = days
    }
}
