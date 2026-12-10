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


extension LogInRequest: CustomStringConvertible, CustomDebugStringConvertible {
    /// Never the password (NFR-06).
    public var description: String {
        "LogInRequest(email: \(email), password: <redacted>, deviceLabel: \(deviceLabel ?? "nil"))"
    }

    public var debugDescription: String { description }
}

extension VerifyEmailRequest: CustomStringConvertible, CustomDebugStringConvertible {
    /// Neither the token of the link nor the password (NFR-06).
    public var description: String {
        "VerifyEmailRequest(token: <redacted>, password: <redacted>, deviceLabel: \(deviceLabel ?? "nil"))"
    }

    public var debugDescription: String { description }
}

/// The session of this device. Safe to use from any thread and task; listeners are called synchronously, on the
/// thread whose call changed the state, after the change.
///
/// Its state sits behind one lock, and so do the writes to the `TokenStore` and the `DeviceFlags` that belong to a
/// change: "is this answer still for the session that asked?" (`generation`) and "store its refresh token" are one
/// step. So an answer that arrives late can never write over the token of a newer login, and an `end()` cannot slip
/// in between the check and the write. Listeners are called after the lock is released, so a listener may use the
/// session.
public final class Session: Sendable {
    private let root: String
    private let transport: any HTTPTransport
    private let tokenStore: any TokenStore
    private let flags: any DeviceFlags
    private let timeout: Duration
    // NOT BUILT YET: not used so far; `refresh()` still makes one try.
    private let now: @Sendable () -> ContinuousClock.Instant
    private let state = Protected(State())

    /// - Parameters:
    ///   - baseURL: The API root, e.g. `https://smoke-detector.witch13.org/api/v1` (no trailing slash needed).
    ///   - timeout: How long a request may wait for its answer; then it fails as `NetworkError` (NFR-03).
    ///   - now: NOT BUILT YET. The clock of the refresh's tries: a refresh whose connection failed
    ///     (`NetworkError.Kind.connectionFailed`, not `timedOut`) is asked again at once with the same token, while
    ///     less than 8 seconds have passed since its first try was sent, at most three tries in all.
    public init(
        baseURL: URL,
        transport: any HTTPTransport,
        tokenStore: any TokenStore,
        flags: any DeviceFlags,
        timeout: Duration = .seconds(30),
        now: @escaping @Sendable () -> ContinuousClock.Instant = { ContinuousClock.now }
    ) {
        root = apiRoot(of: baseURL)
        self.transport = transport
        self.tokenStore = tokenStore
        self.flags = flags
        self.timeout = timeout
        self.now = now
    }

    /// `unknown` until it was found out.
    public var status: SessionStatus { state.withLock { $0.status } }

    /// The access token, held in this object only.
    public var accessToken: String? { state.withLock { $0.accessToken } }

    /// Whose the access token is: `AccessToken.userId(of:)`. `nil` without a token, or when it cannot be read.
    public var userId: String? { state.withLock { $0.userId } }

    /// Changes with every log in, log out and end. A request sent while it had another value belongs to another
    /// session: its answer must not renew the token of this one.
    public var generation: Int { state.withLock { $0.generation } }

    /// The generation and the access token, read together: what a request of the API is sent with.
    func snapshot() -> (generation: Int, accessToken: String?) {
        state.withLock { ($0.generation, $0.accessToken) }
    }

    /// Finds out whether somebody is signed in on this device, at the start of the app.
    ///
    /// - A logout that is still owed is delivered first (`POST /auth/logout` with the stored refresh token); the
    ///   answer is then `.signedOut` without asking for a token, also when it still cannot be delivered. Once the
    ///   server took it (2xx), the token is removed from the store and nothing is owed any more.
    /// - Without a stored refresh token: `.signedOut`, without a request.
    /// - Otherwise `refresh()`.
    ///
    /// Throws `NetworkError` without a connection (or without an answer in time): the status stays `unknown`, so the
    /// app can work offline and try again. Throws what the `TokenStore` throws when it cannot be read: "cannot tell"
    /// is not "signed out". Never answers `.unknown`.
    public func restore() async throws -> SessionStatus {
        if flags.isLogoutOwed() {
            return try await deliverOwedLogout()
        }
        return try await refresh() ? .signedIn : .signedOut
    }

    /// `POST /auth/login` with `refreshIn: body`. Keeps the access token in memory and writes the refresh token of
    /// the answer to the store. Clears an owed logout: the new token replaces the one it was owed for.
    /// Throws the problem of the server as `APIProblem`, a missing connection as `NetworkError`; an answer without
    /// `refreshToken` is `APIProblem` `unexpected_response`. Throws what the `TokenStore` throws when it refuses the
    /// token: a session that cannot be kept is not begun. Nobody is signed in after a throw.
    public func logIn(_ request: LogInRequest) async throws {
        try await signIn("/auth/login", body: LoginRequestBody(
            email: request.email,
            password: request.password,
            deviceLabel: request.deviceLabel,
            refreshIn: .body
        ))
    }

    /// Confirms the e-mail address (FR-ACC-03): `POST /auth/verify-email` with `refreshIn: body`. The answer is a
    /// session, adopted like the one of `logIn`. Throws like `logIn`.
    public func verifyEmail(_ request: VerifyEmailRequest) async throws {
        try await signIn("/auth/verify-email", body: VerifyEmailRequestBody(
            token: request.token,
            password: request.password,
            deviceLabel: request.deviceLabel,
            refreshIn: .body
        ))
    }

    /// Renews the access token: `POST /auth/refresh` with the stored refresh token in the body, and stores the new
    /// refresh token of the answer in place of the old one (rotation).
    ///
    /// `true` with a new token. `false` when the server refuses (400, 401, 422: then signed out and the token is
    /// removed from the store), when no token is stored (signed out, without a request), and while a logout is
    /// owed (signed out, without a request). Overlapping calls share one request. Throws `NetworkError` without a
    /// connection and `APIProblem` for a failure of the server (5xx): the user stays signed in and the stored token
    /// stays. An answer that arrives after `logOut()`, `end()` or a new login changes nothing, neither the status
    /// nor the store, and answers `false`.
    public func refresh() async throws -> Bool {
        let running: Task<Bool, any Error>? = try change { state in
            if flags.isLogoutOwed() {
                // The stored token may still be good on the server: renewing it would undo the logout.
                state.forgetHere()
                return nil
            }
            if let refreshing = state.refreshing {
                return refreshing.task
            }
            guard let token = try tokenStore.refreshToken() else {
                // Nothing to renew with: nobody can stay signed in once the access token runs out.
                state.forgetHere()
                return nil
            }
            let started = state.generation
            state.lastRefreshId += 1
            let id = state.lastRefreshId
            let task = Task {
                defer {
                    self.state.withLock { state in
                        if state.refreshing?.id == id {
                            state.refreshing = nil
                        }
                    }
                }
                return try await self.requestRefresh(with: token, started: started)
            }
            state.refreshing = (id, task)
            return task
        }
        guard let running else {
            return false
        }
        return try await running.value
    }

    /// Forgets the access token at once, whatever the server says, and sends `POST /auth/logout` with the stored
    /// refresh token. Never throws. When the server took it (2xx) the token is removed from the store; otherwise
    /// the token stays and the logout stays noted as owed (`DeviceFlags`), to be delivered by the next `restore()`.
    /// Without a stored token nothing is sent and nothing is owed.
    ///
    /// The note is written before the request is sent, not after the answer (the web writes it after): an app that
    /// is ended while the logout is in the air still delivers it at the next start, instead of renewing the session
    /// the user ended.
    public func logOut() async {
        let (started, token) = change { state -> (Int, String?) in
            state.generation += 1
            state.refreshing = nil
            state.set(.signedOut, token: nil)
            let token: String?
            do {
                token = try tokenStore.refreshToken()
            } catch {
                // A store that cannot be read may hold a token: owed, so the next start tries again (and finds
                // nothing to deliver when there was none).
                flags.setLogoutOwed(true)
                return (state.generation, nil)
            }
            // Without a token there is nothing to deliver, now or later.
            flags.setLogoutOwed(token != nil)
            return (state.generation, token)
        }
        guard let token else {
            return
        }
        let answer = try? await post("/auth/logout", body: RefreshTokenRequest(refreshToken: token))
        // Only a 2xx is delivery: a 429, a 5xx or the error page of a proxy did not end the session.
        guard answer?.isSuccess == true else {
            return
        }
        change { state in
            // Not when a login came in between: its token replaced this one, and its login cleared the note.
            guard state.generation == started else {
                return
            }
            flags.setLogoutOwed(false)
            try? tokenStore.removeRefreshToken()
        }
    }

    /// The session is over on the server already (the account was deleted, the password was reset): forgets the
    /// access token at once, removes the refresh token from the store, clears an owed logout and sends nothing.
    /// An answer still on its way (a refresh) belongs to the session that is over.
    public func end() {
        change { state in
            state.generation += 1
            state.refreshing = nil
            flags.setLogoutOwed(false)
            // Should the store refuse, the token left there is one the server has ended: the next start's refresh
            // is refused, which removes it.
            try? tokenStore.removeRefreshToken()
            state.set(.signedOut, token: nil)
        }
    }

    /// Called when `status` changes, and only then.
    @discardableResult
    public func onChange(_ listener: @escaping @Sendable (SessionStatus) -> Void) -> Unsubscribe {
        let id = state.withLock { state -> Int in
            state.lastListenerId += 1
            state.statusListeners[state.lastListenerId] = listener
            return state.lastListenerId
        }
        return Unsubscribe { [weak self] in
            self?.state.withLock { _ = $0.statusListeners.removeValue(forKey: id) }
        }
    }

    /// Called when `userId` changes (also to and from `nil`), and only then.
    @discardableResult
    public func onUserChange(_ listener: @escaping @Sendable (String?) -> Void) -> Unsubscribe {
        let id = state.withLock { state -> Int in
            state.lastListenerId += 1
            state.userListeners[state.lastListenerId] = listener
            return state.lastListenerId
        }
        return Unsubscribe { [weak self] in
            self?.state.withLock { _ = $0.userListeners.removeValue(forKey: id) }
        }
    }

    // MARK: - Inside

    private struct State {
        var status: SessionStatus = .unknown
        var accessToken: String?
        var userId: String?
        /// Raised by every log in, log out and end: an answer to a request made before belongs to another session
        /// and must not change this one (a refresh that returns after a log out, for example).
        var generation = 0
        /// The one refresh in the air, shared by everybody who asks meanwhile.
        var refreshing: (id: Int, task: Task<Bool, any Error>)?
        var lastRefreshId = 0
        var lastListenerId = 0
        var statusListeners: [Int: @Sendable (SessionStatus) -> Void] = [:]
        var userListeners: [Int: @Sendable (String?) -> Void] = [:]
        /// The listener calls a change has caused, made after the lock is released (`change`).
        var notifications: [() -> Void] = []

        mutating func set(_ nextStatus: SessionStatus, token: String?) {
            accessToken = token
            let nextUser = AccessToken.userId(of: token)
            if nextUser != userId {
                userId = nextUser
                for (_, listener) in userListeners.sorted(by: { $0.key < $1.key }) {
                    notifications.append { listener(nextUser) }
                }
            }
            if nextStatus != status {
                status = nextStatus
                for (_, listener) in statusListeners.sorted(by: { $0.key < $1.key }) {
                    notifications.append { listener(nextStatus) }
                }
            }
        }

        /// Forgets the token on this device only, without telling the server.
        mutating func forgetHere() {
            if accessToken != nil || status == .signedIn {
                // Like a log out: an answer to a request of the session before must not renew it.
                generation += 1
            }
            refreshing = nil
            set(.signedOut, token: nil)
        }
    }

    /// Runs `body` under the lock, then calls the listeners it has made due, outside the lock.
    private func change<Result>(_ body: (inout State) throws -> Result) rethrows -> Result {
        var due: [() -> Void] = []
        defer {
            for notify in due {
                notify()
            }
        }
        return try state.withLock { state in
            defer {
                due = state.notifications
                state.notifications = []
            }
            return try body(&state)
        }
    }

    private func deliverOwedLogout() async throws -> SessionStatus {
        let (started, token) = try state.withLock { state in
            (state.generation, try tokenStore.refreshToken())
        }
        var delivered = false
        if let token {
            // The refresh token may still be good on the server: a refresh would sign the user in again.
            let answer = try? await post("/auth/logout", body: RefreshTokenRequest(refreshToken: token))
            // A 429, a 5xx or the error page of a proxy did not end the session: it stays owed for the next start.
            delivered = answer?.isSuccess == true
        }
        return change { state in
            guard state.generation == started else {
                // Logged in meanwhile: that session is the one that counts.
                return state.status == .signedIn ? .signedIn : .signedOut
            }
            if delivered {
                flags.setLogoutOwed(false)
                try? tokenStore.removeRefreshToken()
            } else if token == nil {
                // Owed, but there is no token to deliver it with: nothing can be delivered, ever.
                flags.setLogoutOwed(false)
            }
            state.set(.signedOut, token: nil)
            return .signedOut
        }
    }

    /// A request whose answer is a new session (login, confirmation of the address).
    private func signIn(_ path: String, body: some Encodable & Sendable) async throws {
        let response = try await post(path, body: body)
        guard response.isSuccess else {
            throw APIProblem(response: response)
        }
        let answer = try readSession(response)
        try change { state in
            // Written first: when the store refuses it, nothing else has changed.
            try tokenStore.setRefreshToken(answer.refreshToken)
            state.generation += 1
            state.refreshing = nil
            // The token of this answer has replaced the one an owed logout was meant for.
            flags.setLogoutOwed(false)
            state.set(.signedIn, token: answer.accessToken)
        }
    }

    /// Throws `NetworkError`, and `APIProblem` for an answer that is neither a session nor a refusal.
    private func requestRefresh(with token: String, started: Int) async throws -> Bool {
        let response = try await post("/auth/refresh", body: RefreshTokenRequest(refreshToken: token))
        if response.isSuccess {
            let answer = try readSession(response)
            return try change { state in
                guard state.generation == started else {
                    // The session that asked is over (logged out, ended, or replaced by a login).
                    return false
                }
                // The server has replaced the token it was sent (rotation): the old one is no good any more.
                try tokenStore.setRefreshToken(answer.refreshToken)
                state.set(.signedIn, token: answer.accessToken)
                return true
            }
        }
        if response.status == 400 || response.status == 401 || response.status == 422 {
            // The token is missing, unknown, expired or malformed: nobody is signed in on this device.
            change { state in
                guard state.generation == started else {
                    return
                }
                try? tokenStore.removeRefreshToken()
                state.set(.signedOut, token: nil)
            }
            return false
        }
        // 5xx and the like: the server could not answer, which says nothing about the token.
        throw APIProblem(response: response)
    }

    /// The tokens of a `Session` answer in body mode; `unexpected_response` for anything else.
    private func readSession(_ response: HTTPResponse) throws -> (accessToken: String, refreshToken: String) {
        guard let body = try? JSONDecoder().decode(SessionBody.self, from: response.body),
              !body.accessToken.isEmpty,
              let refreshToken = body.refreshToken, !refreshToken.isEmpty
        else {
            throw APIProblem.unexpected(status: response.status)
        }
        return (body.accessToken, refreshToken)
    }

    /// The auth requests carry no access token and no cookie: their body is the whole request.
    private func post(_ path: String, body: some Encodable & Sendable) async throws -> HTTPResponse {
        let request = HTTPRequest(
            method: "POST",
            url: try apiURL(root: root, path: path),
            headers: ["Accept": acceptHeader, "Content-Type": "application/json"],
            body: try JSONEncoder().encode(body)
        )
        return try await perform(request, via: transport, timeout: timeout)
    }
}
