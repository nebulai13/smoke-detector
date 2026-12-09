import Foundation

// The session of the native app (HLD §6 "Token storage", §6.5; NFR-05, NFR-06). Mirrors
// `web/src/core/session/session.ts`, with these differences that the contract makes necessary:
//
// - The refresh token is no cookie. Login and verify-email ask for `refreshIn: body`; the answer carries
//   `refreshToken` in its body, and the session writes it to the `TokenStore` (the Keychain in the app). Refresh and
//   logout send it in the JSON body: `{"refreshToken": "…"}` (`RefreshTokenRequest`).
// - A refresh replaces the refresh token (rotation): the token of the answer is written over the old one at once.
// - Without a stored refresh token there is nothing to send: `restore()` and `refresh()` answer "signed out"
//   without a request, and `logOut()` sends nothing.
// - A logout that the server has not taken (no connection, or no 2xx) is owed, as on the web. On the web the
//   browser keeps the cookie; here the stored refresh token is KEPT while the logout is owed, because the logout
//   must carry it when it is delivered. While a logout is owed, nothing renews the session with that token. It is
//   removed from the store once the server took the logout.
// - The note "a logout is owed" is a flag in `DeviceFlags` (the web: `localStorage`); it holds nothing personal.
// - There are no tabs: nothing listens for another tab's logout.
//
// The access token lives in this object only, never in the `TokenStore`, `DeviceFlags` or anywhere on disk.
// Neither token is ever written to a log: no description of the core's types shows one (NFR-06).

/// `unknown` until `restore()`, `logIn()`, `verifyEmail()` or `refresh()` found out.
public enum SessionStatus: String, Sendable, Equatable {
    case unknown
    case signedIn
    case signedOut
}

public struct LogInRequest: Sendable, Equatable {
    public var email: String
    /// Sent exactly as typed, nothing is trimmed.
    public var password: String
    /// What the device is called, to tell sessions apart. Not sent when `nil`.
    public var deviceLabel: String?

    public init(email: String, password: String, deviceLabel: String? = nil) {
        self.email = email
        self.password = password
        self.deviceLabel = deviceLabel
    }
}

public struct VerifyEmailRequest: Sendable, Equatable {
    /// The value of `token` in the link of the mail (a universal link in the app).
    public var token: String
    /// The password chosen at sign-up, exactly as typed.
    public var password: String
    public var deviceLabel: String?

    public init(token: String, password: String, deviceLabel: String? = nil) {
        self.token = token
        self.password = password
        self.deviceLabel = deviceLabel
    }
}

/// Where the refresh token of this device is kept (NFR-06). In the app: the Keychain (built in the app target, not
/// in this package). Holds the refresh token and nothing else; never the access token.
///
/// Synchronous, like the Keychain calls behind it. A method throws when the storage refuses (a Keychain error).
public protocol TokenStore: Sendable {
    /// The stored refresh token, `nil` when there is none.
    func refreshToken() throws -> String?
    /// Stores the token in place of the one before.
    func setRefreshToken(_ token: String) throws
    /// Removes the token. Removing when there is none is no error.
    func removeRefreshToken() throws
}

/// Small notes of the device that hold nothing personal and no token (in the app: `UserDefaults`). The web keeps
/// the same note in `localStorage` under `smoke-detector.logout-owed`.
public protocol DeviceFlags: Sendable {
    /// A logout that the server has not taken yet.
    func isLogoutOwed() -> Bool
    func setLogoutOwed(_ owed: Bool)
}

/// Ends a subscription (`Session.onChange`, `Session.onUserChange`). Calling it twice does nothing more.
public struct Unsubscribe: Sendable {
    private let run: @Sendable () -> Void

    public init(_ run: @escaping @Sendable () -> Void) {
        self.run = run
    }

    public func callAsFunction() {
        run()
    }
}

/// The session of this device. Safe to use from any thread and task; listeners are called synchronously, on the
/// thread whose call changed the state, after the change.
public final class Session: @unchecked Sendable {
    /// - Parameters:
    ///   - baseURL: The API root, e.g. `https://smoke-detector.witch13.org/api/v1` (no trailing slash needed).
    ///   - timeout: How long a request may wait for its answer; then it fails as `NetworkError` (NFR-03).
    public init(
        baseURL: URL,
        transport: any HTTPTransport,
        tokenStore: any TokenStore,
        flags: any DeviceFlags,
        timeout: Duration = .seconds(30)
    ) {}

    /// `unknown` until it was found out.
    public var status: SessionStatus { .signedIn } // NOT BUILT YET

    /// The access token, held in this object only.
    public var accessToken: String? { "not built yet" } // NOT BUILT YET

    /// Whose the access token is: `AccessToken.userId(of:)`. `nil` without a token, or when it cannot be read.
    public var userId: String? { "not built yet" } // NOT BUILT YET

    /// Changes with every log in, log out and end. A request sent while it had another value belongs to another
    /// session: its answer must not renew the token of this one.
    public var generation: Int { -1 } // NOT BUILT YET

    /// Finds out whether somebody is signed in on this device, at the start of the app.
    ///
    /// - A logout that is still owed is delivered first (`POST /auth/logout` with the stored refresh token); the
    ///   answer is then `.signedOut` without asking for a token, also when it still cannot be delivered. Once the
    ///   server took it (2xx), the token is removed from the store and nothing is owed any more.
    /// - Without a stored refresh token: `.signedOut`, without a request.
    /// - Otherwise `refresh()`.
    ///
    /// Throws `NetworkError` without a connection (or without an answer in time): the status stays `unknown`, so the
    /// app can work offline and try again. Never answers `.unknown`.
    public func restore() async throws -> SessionStatus {
        throw NotBuiltYet()
    }

    /// `POST /auth/login` with `refreshIn: body`. Keeps the access token in memory and writes the refresh token of
    /// the answer to the store. Clears an owed logout: the new token replaces the one it was owed for.
    /// Throws the problem of the server as `APIProblem`, a missing connection as `NetworkError`; an answer without
    /// `refreshToken` is `APIProblem` `unexpected_response`. Nobody is signed in after a throw.
    public func logIn(_ request: LogInRequest) async throws {
        throw NotBuiltYet()
    }

    /// Confirms the e-mail address (FR-ACC-03): `POST /auth/verify-email` with `refreshIn: body`. The answer is a
    /// session, adopted like the one of `logIn`. Throws like `logIn`.
    public func verifyEmail(_ request: VerifyEmailRequest) async throws {
        throw NotBuiltYet()
    }

    /// Renews the access token: `POST /auth/refresh` with the stored refresh token in the body, and stores the new
    /// refresh token of the answer in place of the old one (rotation).
    ///
    /// `true` with a new token. `false` when the server refuses (400, 401, 422: then signed out and the token is
    /// removed from the store), when no token is stored, and while a logout is owed (signed out, without a request).
    /// Overlapping calls share one request. Throws `NetworkError` without a connection and `APIProblem` for a
    /// failure of the server (5xx): the user stays signed in and the stored token stays. An answer that arrives
    /// after `logOut()` or `end()` changes nothing, neither the status nor the store.
    public func refresh() async throws -> Bool {
        throw NotBuiltYet()
    }

    /// Forgets the access token at once, whatever the server says, and sends `POST /auth/logout` with the stored
    /// refresh token. Never throws. When the server took it (2xx) the token is removed from the store; otherwise
    /// the token stays and the logout is noted as owed (`DeviceFlags`), to be delivered by the next `restore()`.
    /// Without a stored token nothing is sent and nothing is owed.
    public func logOut() async {
        // NOT BUILT YET
    }

    /// The session is over on the server already (the account was deleted, the password was reset): forgets the
    /// access token at once, removes the refresh token from the store, clears an owed logout and sends nothing.
    /// An answer still on its way (a refresh) belongs to the session that is over.
    public func end() {
        // NOT BUILT YET
    }

    /// Called when `status` changes, and only then.
    @discardableResult
    public func onChange(_ listener: @escaping @Sendable (SessionStatus) -> Void) -> Unsubscribe {
        Unsubscribe {} // NOT BUILT YET
    }

    /// Called when `userId` changes (also to and from `nil`), and only then.
    @discardableResult
    public func onUserChange(_ listener: @escaping @Sendable (String?) -> Void) -> Unsubscribe {
        Unsubscribe {} // NOT BUILT YET
    }
}
