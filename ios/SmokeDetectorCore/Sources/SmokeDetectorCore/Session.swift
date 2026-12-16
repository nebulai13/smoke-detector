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
// - A logout that the server has not taken (no connection, or no 204) is owed, as on the web. On the web the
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


extension LogInRequest: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    /// Neither the password nor the e-mail address (NFR-06).
    public var description: String {
        "LogInRequest(email: \(redacted), password: \(redacted), deviceLabel: \(deviceLabel ?? "nil"))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["email": redacted, "password": redacted, "deviceLabel": deviceLabel ?? "nil"])
    }
}

extension VerifyEmailRequest: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    /// Neither the token of the link nor the password (NFR-06).
    public var description: String {
        "VerifyEmailRequest(token: \(redacted), password: \(redacted), deviceLabel: \(deviceLabel ?? "nil"))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["token": redacted, "password": redacted, "deviceLabel": deviceLabel ?? "nil"])
    }
}

/// The session of this device. Safe to use from any thread and task.
///
/// Two locks, never held across an `await`:
/// - `state` guards what is in memory (status, access token, generation, the refresh in the air, the listeners).
///   It is only ever held for a few assignments, never while the `TokenStore` or the `DeviceFlags` are called: so
///   `status`, `accessToken`, `userId` and `generation` answer at once, also while the Keychain is slow (NFR-02).
/// - `storeTurn` orders the calls of the `TokenStore` and the `DeviceFlags`: one step of the session at a time
///   reads or writes them. A step checks "is this answer still for the session that asked?" (`generation`), writes,
///   and then commits to `state`, checking `generation` once more. Whatever changed `generation` in between (only
///   `logOut()` and `end()` can: everything else that raises it takes `storeTurn` first) does its own store step
///   after this one, so the store ends in the state of the last change. Lock order: `storeTurn` before `state`,
///   never the other way round.
///
/// Listeners are called after both locks are released, one change after the other in the order the changes
/// happened (`Notifier`): normally on the thread whose call made the change, before that call returns; when another
/// thread is still calling the listeners of an earlier change, that thread calls them too, after the earlier ones. A
/// listener may use the session.
public final class Session: Sendable {
    private let root: String
    /// Set for a base URL that is not https: every call that would send throws it, and nothing is sent (NFR-05).
    private let insecure: InsecureBaseURL?
    private let transport: any HTTPTransport
    private let tokenStore: any TokenStore
    private let flags: any DeviceFlags
    private let timeout: Duration
    private let now: @Sendable () -> ContinuousClock.Instant
    private let state = Protected(State())
    private let storeTurn = Protected(())
    private let notifier = Notifier()

    /// A refresh whose connection failed is asked again only while less than this has passed since its first try.
    static let refreshRetryWindow: Duration = .seconds(8)
    /// The most tries of one refresh.
    static let refreshTries = 3

    /// - Parameters:
    ///   - baseURL: The API root, e.g. `https://api.example.org/api/v1` (no trailing slash needed). Must be
    ///     https (plain http only to `localhost` and `127.0.0.1`); otherwise every call that would send throws
    ///     `InsecureBaseURL` and nothing is sent.
    ///   - timeout: How long a request may wait for its answer; then it fails as `NetworkError` `.timedOut` (NFR-03).
    ///     A refresh's tries keep this limit.
    ///   - now: The clock of a refresh's tries (see `refresh()`).
    public init(
        baseURL: URL,
        transport: any HTTPTransport,
        tokenStore: any TokenStore,
        flags: any DeviceFlags,
        timeout: Duration = .seconds(30),
        now: @escaping @Sendable () -> ContinuousClock.Instant = { ContinuousClock.now }
    ) {
        root = apiRoot(of: baseURL)
        insecure = insecurity(of: baseURL)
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
    /// - A logout that is still owed is delivered first (`POST /auth/logout` with the stored refresh token, read in
    ///   the same step as the note, so it is the token the logout is owed for); the answer is then `.signedOut`
    ///   without asking for a token, also when it still cannot be delivered. Once the server took it (204), or
    ///   refused it with its own problem document for 400 or 422 (it read the request and will never take it), the
    ///   token is removed from the store and nothing is owed any more. A login that came in meanwhile is left alone.
    /// - Without a stored refresh token: `.signedOut`, without a request.
    /// - Otherwise `refresh()`.
    ///
    /// Throws `NetworkError` without a connection (or without an answer in time): the status stays `unknown`, so the
    /// app can work offline and try again. Throws what the `TokenStore` throws when it cannot be read: "cannot tell"
    /// is not "signed out". Throws `InsecureBaseURL` for a base URL that is not https. Never answers `.unknown`.
    public func restore() async throws -> SessionStatus {
        if let insecure {
            throw insecure
        }
        let owed: (token: String?, started: Int)? = try inStoreTurn {
            guard flags.isLogoutOwed() else {
                return nil
            }
            let started = state.withLock { $0.generation }
            return (try tokenStore.refreshToken(), started)
        }
        if let owed {
            return await deliverOwedLogout(owed.token, started: owed.started)
        }
        return try await refresh() ? .signedIn : .signedOut
    }

    /// `POST /auth/login` with `refreshIn: body`. Keeps the access token in memory and writes the refresh token of
    /// the answer to the store. Clears an owed logout: the new token replaces the one it was owed for.
    ///
    /// Throws the problem of the server as `APIProblem`, a missing connection as `NetworkError`; an answer that is
    /// not a `Session` as the contract defines it (`tokenType` `Bearer`, `expiresIn` at least 1, both tokens not
    /// empty) is `APIProblem` `unexpected_response`. Throws what the `TokenStore` throws when it refuses the token: a
    /// session that cannot be kept is not begun. Throws `CancellationError` when the answer arrives after
    /// `logOut()`, `end()` or a login started later: it is dropped, writes no token and clears no owed logout.
    /// Nobody is signed in by it after a throw.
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

    /// Renews the access token: `POST /auth/refresh` with the refresh token in the body, and stores the new refresh
    /// token of the answer in place of the old one (rotation).
    ///
    /// `true` with a new token. `false` when the server refuses the token as the contract says (401
    /// `invalid_refresh_token`, or 422 `validation_failed`, each with the server's problem document: then signed out
    /// and the token is removed from the store), when no token is stored (signed out, without a request), and while
    /// a logout is owed (signed out, without a request). Overlapping calls share one refresh, tries included.
    ///
    /// Tries: when the connection failed (`NetworkError.Kind.connectionFailed`: the request never got through, or
    /// its answer was lost), the refresh is asked again at once with the same token, while less than 8 seconds have
    /// passed since its first try was sent (the clock `now`), at most three tries in all. The server answers a
    /// repeated refresh of the token it has just replaced with the same new token (10 seconds of grace), so a lost
    /// answer does not cost the login. A try that ran out of time (`.timedOut`) is not asked again: it may have
    /// reached the server. Each try keeps the normal time limit. An answer of any kind is final. A `logOut()`,
    /// `end()` or login in between ends the tries.
    ///
    /// Throws `NetworkError` when no try got an answer and `APIProblem` for any other answer (5xx; a 400, 401 or 422
    /// that is not the refusal above; an answer that is not a `Session`): the user stays signed in and the stored
    /// token stays. Throws what the `TokenStore` throws when it cannot be read ("cannot tell"; the status stays).
    /// When the store cannot write the rotated token, the refresh still succeeds: the token is kept in memory for
    /// this run, written at the next refresh, and a logout carries it. An answer that arrives after `logOut()`,
    /// `end()` or a new login changes nothing, neither the status nor the store, and answers `false`.
    public func refresh() async throws -> Bool {
        if let insecure {
            throw insecure
        }
        let running = state.withLock { state -> Task<Bool, any Error> in
            if let refreshing = state.refreshing {
                return refreshing.task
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
                return try await self.runRefresh(started: started)
            }
            state.refreshing = (id, task)
            return task
        }
        return try await running.value
    }

    /// Forgets the access token at once, whatever the server says, and sends `POST /auth/logout` with the refresh
    /// token (the one held in memory when the store could not write it, otherwise the stored one). Never throws.
    /// When the server took it (204), or refused it with its own problem document for 400 or 422, the token is
    /// removed from the store; otherwise the token stays and the logout stays noted as owed (`DeviceFlags`), to be
    /// delivered by the next `restore()`. Without a token nothing is sent and nothing is owed. When the store
    /// cannot be read, the logout is noted as owed. With a base URL that is not https nothing is sent.
    ///
    /// The note is written before the request is sent, not after the answer (the web writes it after): an app that
    /// is ended while the logout is in the air still delivers it at the next start, instead of renewing the session
    /// the user ended.
    public func logOut() async {
        let started = change { state -> Int in
            state.generation += 1
            state.refreshing = nil
            state.set(.signedOut, token: nil)
            return state.generation
        }
        guard insecure == nil else {
            return
        }
        let token: String? = inStoreTurn {
            // A login that came in meanwhile has replaced the token: this logout has nothing left to do.
            guard state.withLock({ $0.generation }) == started else {
                return nil
            }
            let unsaved = state.withLock { state -> String? in
                defer { state.unsaved = nil }
                return state.unsaved
            }
            if let unsaved {
                // The newest token: the stored one was replaced on the server. Stored now if the store lets it, so
                // that an owed logout can be delivered with it at the next start.
                try? tokenStore.setRefreshToken(unsaved)
                flags.setLogoutOwed(true)
                return unsaved
            }
            do {
                let stored = try tokenStore.refreshToken()
                // Without a token there is nothing to deliver, now or later.
                flags.setLogoutOwed(stored != nil)
                return stored
            } catch {
                // A store that cannot be read may hold a token: owed, so the next start tries again (and finds
                // nothing to deliver when there was none).
                flags.setLogoutOwed(true)
                return nil
            }
        }
        guard let token else {
            return
        }
        guard await sendLogout(token) != .owed else {
            return
        }
        inStoreTurn {
            // Not when a login came in between: its token replaced this one, and its login cleared the note.
            guard state.withLock({ $0.generation }) == started else {
                return
            }
            flags.setLogoutOwed(false)
            try? tokenStore.removeRefreshToken()
        }
    }

    /// The session is over on the server already (the account was deleted, the password was reset): forgets the
    /// access token at once, removes the refresh token from the store, clears an owed logout and sends nothing.
    /// An answer still on its way (a refresh, a login) belongs to the session that is over. Never throws.
    ///
    /// Synchronous: it waits for a store step of the session that is under way (a slow Keychain), never for the
    /// network.
    public func end() {
        let started = mutate { state -> Int in
            state.generation += 1
            state.refreshing = nil
            state.set(.signedOut, token: nil)
            return state.generation
        }
        inStoreTurn {
            guard state.withLock({ $0.generation }) == started else {
                // A login came in meanwhile: its token is not the one of the session that is over.
                return
            }
            state.withLock { $0.unsaved = nil }
            flags.setLogoutOwed(false)
            // Should the store refuse, the token left there is one the server has ended: the next start's refresh
            // is refused, which removes it.
            try? tokenStore.removeRefreshToken()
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

    /// Called when somebody signs in here who was signed out before. Not for a stored session that `restore()` renews:
    /// its token may be one that an earlier install left behind.
    @discardableResult
    public func onLogin(_ listener: @escaping @Sendable () -> Void) -> Unsubscribe {
        let before = Protected(status)
        return onChange { status in
            let wasSignedOut = before.withLock { before in
                defer { before = status }
                return before == .signedOut
            }
            if wasSignedOut, status == .signedIn {
                listener()
            }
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
        /// Raised when a login or a confirmation is sent: of two at once, only the answer of the last one counts.
        var signIns = 0
        /// The one refresh in the air, shared by everybody who asks meanwhile.
        var refreshing: (id: Int, task: Task<Bool, any Error>)?
        var lastRefreshId = 0
        /// The rotated refresh token of the last refresh, when the store refused to write it: the only one that
        /// still works on the server. Used (and written again) by the next refresh, carried by a logout.
        var unsaved: String?
        var lastListenerId = 0
        var statusListeners: [Int: @Sendable (SessionStatus) -> Void] = [:]
        var userListeners: [Int: @Sendable (String?) -> Void] = [:]
        /// The listener calls a change has caused, with the id of each listener, handed to the `Notifier` before the
        /// lock is released.
        var notifications: [(listener: Int, call: @Sendable () -> Void)] = []

        mutating func set(_ nextStatus: SessionStatus, token: String?) {
            accessToken = token
            let nextUser = AccessToken.userId(of: token)
            if nextUser != userId {
                userId = nextUser
                for (id, listener) in userListeners.sorted(by: { $0.key < $1.key }) {
                    notifications.append((id, { listener(nextUser) }))
                }
            }
            if nextStatus != status {
                status = nextStatus
                for (id, listener) in statusListeners.sorted(by: { $0.key < $1.key }) {
                    notifications.append((id, { listener(nextStatus) }))
                }
            }
        }

        /// Forgets the token on this device only, without telling the server.
        mutating func forgetHere() {
            if accessToken != nil || status == .signedIn {
                // Like a log out: an answer to a request of the session before must not renew it.
                generation += 1
            }
            set(.signedOut, token: nil)
        }
    }

    /// Runs `body` under the state lock and hands the listener calls it made due to the notifier, in the same locked
    /// step (so they are queued in the order of the changes). Does not call them: see `change` and `inStoreTurn`.
    private func mutate<Result>(_ body: (inout State) throws -> Result) rethrows -> Result {
        try state.withLock { state in
            defer {
                // Each call asks, when its turn comes, whether its listener is still subscribed: a listener that
                // unsubscribed meanwhile (an earlier listener of the same change may unsubscribe it) is not called.
                notifier.enqueue(state.notifications.map { [state = self.state] due in
                    {
                        let subscribed = state.withLock { $0.statusListeners[due.listener] != nil || $0.userListeners[due.listener] != nil }
                        if subscribed {
                            due.call()
                        }
                    }
                })
                state.notifications = []
            }
            return try body(&state)
        }
    }

    /// `mutate`, then calls the listeners.
    private func change<Result>(_ body: (inout State) throws -> Result) rethrows -> Result {
        defer { notifier.deliver() }
        return try mutate(body)
    }

    /// Runs `body` in the turn of the store (see the class comment), then calls the listeners its changes made due,
    /// after the turn is over. `body` may use `mutate` and `state`, never `change`.
    private func inStoreTurn<Result>(_ body: () throws -> Result) rethrows -> Result {
        defer { notifier.deliver() }
        return try storeTurn.withLock { _ in try body() }
    }

    private enum LogoutOutcome {
        /// 204: the server ended the session.
        case delivered
        /// The server's own 400 or 422: it read the request and will never take it. Asking again is pointless.
        case givenUp
        /// Anything else (no answer, 5xx, 429, a 200 of a captive portal, the page of a proxy).
        case owed
    }

    private func sendLogout(_ token: String) async -> LogoutOutcome {
        guard let answer = try? await post("/auth/logout", body: RefreshTokenRequest(refreshToken: token)) else {
            return .owed
        }
        if answer.status == 204 {
            return .delivered
        }
        if answer.status == 400 || answer.status == 422, APIProblem(response: answer).type != APIProblem.unexpectedResponse {
            return .givenUp
        }
        return .owed
    }

    private func deliverOwedLogout(_ token: String?, started: Int) async -> SessionStatus {
        // The refresh token may still be good on the server: a refresh would sign the user in again.
        var outcome = LogoutOutcome.owed
        if let token {
            outcome = await sendLogout(token)
        }
        return inStoreTurn {
            guard state.withLock({ $0.generation }) == started else {
                // Logged in (or out) meanwhile: that session is the one that counts.
                return state.withLock { $0.status } == .signedIn ? .signedIn : .signedOut
            }
            if outcome != .owed {
                flags.setLogoutOwed(false)
                try? tokenStore.removeRefreshToken()
            } else if token == nil {
                // Owed, but there is no token to deliver it with: nothing can be delivered, ever.
                flags.setLogoutOwed(false)
            }
            return mutate { state -> SessionStatus in
                if state.generation == started {
                    state.set(.signedOut, token: nil)
                    return .signedOut
                }
                return state.status == .signedIn ? .signedIn : .signedOut
            }
        }
    }

    /// A request whose answer is a new session (login, confirmation of the address).
    private func signIn(_ path: String, body: some Encodable & Sendable) async throws {
        if let insecure {
            throw insecure
        }
        let (started, mine) = state.withLock { state -> (Int, Int) in
            state.signIns += 1
            return (state.generation, state.signIns)
        }
        let isCurrent = { @Sendable [state] in
            state.withLock { $0.generation == started && $0.signIns == mine }
        }
        let response = try await post(path, body: body)
        guard response.isSuccess else {
            throw APIProblem(response: response)
        }
        let answer = try readSession(response)
        try inStoreTurn {
            // Too late: the user logged out, the session was ended, or a login started after this one.
            guard isCurrent() else {
                throw CancellationError()
            }
            // What the store and the note hold now, to be put back should this answer not be adopted after all.
            // `nil`: the store cannot be read (then nothing is put back but the new token is taken out again).
            let tokenBefore: String?? = try? tokenStore.refreshToken()
            let owedBefore = flags.isLogoutOwed()
            // Written first: when the store refuses it, nothing else has changed.
            try tokenStore.setRefreshToken(answer.refreshToken)
            // The token of this answer has replaced the one an owed logout was meant for. Cleared before the session
            // counts as signed in: an app ended in between must not log the new session out at its next start.
            if owedBefore {
                flags.setLogoutOwed(false)
            }
            let adopted = mutate { state -> Bool in
                // A newer login started, or a `logOut()` or `end()` came in after the check.
                guard state.generation == started, state.signIns == mine else {
                    return false
                }
                state.generation += 1
                state.refreshing = nil
                state.unsaved = nil
                state.set(.signedIn, token: answer.accessToken)
                return true
            }
            guard adopted else {
                // Called off: the Keychain and the note are left as they were before this answer (a token left
                // behind would sign the next start in as the account of a login nobody wanted any more). A `logOut()`
                // or `end()` that called it off does its own store step after this one.
                if case let .some(.some(previous)) = tokenBefore {
                    try? tokenStore.setRefreshToken(previous)
                } else {
                    try? tokenStore.removeRefreshToken()
                }
                if owedBefore {
                    flags.setLogoutOwed(true)
                }
                throw CancellationError()
            }
        }
    }

    /// The refresh, inside its single-flight task: reads the token, sends the tries and adopts the answer.
    private func runRefresh(started: Int) async throws -> Bool {
        let isCurrent = { @Sendable [state] in state.withLock { $0.generation == started } }
        let token: String? = try inStoreTurn {
            if flags.isLogoutOwed() {
                // The stored token may still be good on the server: renewing it would undo the logout.
                forgetHere(ifStill: started)
                return nil
            }
            if let unsaved = state.withLock({ $0.unsaved }) {
                // The store refused it at the last refresh: try again, and send it whatever the store says.
                if (try? tokenStore.setRefreshToken(unsaved)) != nil {
                    state.withLock { state in
                        if state.unsaved == unsaved {
                            state.unsaved = nil
                        }
                    }
                }
                return unsaved
            }
            guard let stored = try tokenStore.refreshToken() else {
                // Nothing to renew with: nobody can stay signed in once the access token runs out.
                forgetHere(ifStill: started)
                return nil
            }
            return stored
        }
        guard let token else {
            return false
        }

        let firstTry = now()
        var tries = 0
        while true {
            tries += 1
            let response: HTTPResponse
            do {
                response = try await post("/auth/refresh", body: RefreshTokenRequest(refreshToken: token))
            } catch let error as NetworkError where error.kind == .connectionFailed {
                guard isCurrent() else {
                    // Logged out, ended or replaced by a login meanwhile: nothing more to ask.
                    return false
                }
                if tries < Self.refreshTries, now() - firstTry < Self.refreshRetryWindow {
                    continue
                }
                throw error
            }
            return try adoptRefresh(response, started: started)
        }
    }

    /// The answer of a refresh: adopted, a refusal, or thrown.
    private func adoptRefresh(_ response: HTTPResponse, started: Int) throws -> Bool {
        if response.isSuccess {
            let answer = try readSession(response)
            return inStoreTurn {
                guard state.withLock({ $0.generation }) == started else {
                    // The session that asked is over (logged out, ended, or replaced by a login).
                    return false
                }
                // The server has replaced the token it was sent (rotation): the old one is no good any more. Should
                // the store refuse the new one, it is kept in memory for this run (a throw would cost the user a
                // session that works, and the caller could do nothing about a Keychain error).
                let saved = (try? tokenStore.setRefreshToken(answer.refreshToken)) != nil
                return mutate { state -> Bool in
                    // Also when a `logOut()` came in after the check: its store step follows and carries it.
                    state.unsaved = saved ? nil : answer.refreshToken
                    guard state.generation == started else {
                        return false
                    }
                    state.set(.signedIn, token: answer.accessToken)
                    return true
                }
            }
        }
        let problem = APIProblem(response: response)
        let refused = (response.status == 401 && problem.type == "invalid_refresh_token")
            || (response.status == 422 && problem.type == "validation_failed")
        guard refused else {
            // A 5xx, a 400 (the request could not be read), or a 400, 401 or 422 that is not the server's refusal
            // (the page of a proxy): it says nothing about the token.
            throw problem
        }
        // The token is unknown, expired or can never be valid: nobody is signed in on this device.
        inStoreTurn {
            guard state.withLock({ $0.generation }) == started else {
                return
            }
            try? tokenStore.removeRefreshToken()
            mutate { state in
                state.unsaved = nil
                if state.generation == started {
                    state.set(.signedOut, token: nil)
                }
            }
        }
        return false
    }

    private func forgetHere(ifStill started: Int) {
        mutate { state in
            if state.generation == started {
                state.forgetHere()
            }
        }
    }

    /// The tokens of a `Session` answer in body mode, checked against the contract; `unexpected_response` for
    /// anything else.
    private func readSession(_ response: HTTPResponse) throws -> (accessToken: String, refreshToken: String) {
        guard let body = try? JSONDecoder().decode(SessionBody.self, from: response.body),
              body.tokenType == "Bearer",
              body.expiresIn >= 1,
              !body.accessToken.isEmpty,
              let refreshToken = body.refreshToken, !refreshToken.isEmpty
        else {
            throw APIProblem.unexpected(status: response.status)
        }
        return (body.accessToken, refreshToken)
    }

    /// The auth requests carry no access token and no cookie: their body is the whole request.
    private func post(_ path: String, body: some Encodable & Sendable) async throws -> HTTPResponse {
        if let insecure {
            throw insecure
        }
        let request = HTTPRequest(
            method: "POST",
            url: try apiURL(root: root, path: path),
            headers: ["Accept": acceptHeader, "Content-Type": "application/json"],
            body: try JSONEncoder().encode(body)
        )
        return try await perform(request, via: transport, timeout: timeout)
    }
}

extension Session: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    /// The status only: never a token, nor the API root's secrets (NFR-06).
    public var description: String { "Session(status: \(status.rawValue))" }

    public var debugDescription: String { description }

    /// What `dump`, `Mirror` and the debugger show: the status, and nothing of the state behind it.
    public var customMirror: Mirror {
        Mirror(self, children: ["status": status.rawValue], displayStyle: .class)
    }
}

/// Calls the listeners of the session's changes one after the other, in the order the changes happened. Whoever
/// finds nobody calling them calls them all (its own and any that come in meanwhile); whoever finds somebody calling
/// them leaves its own to that caller. So the listeners of a later change are never called before those of an
/// earlier one, also when two changes happen on two threads at once, and a listener that changes the session
/// itself does not call into the listeners again (its change is called after it returns).
private final class Notifier: @unchecked Sendable {
    private let lock = NSLock()
    private var queue: [@Sendable () -> Void] = []
    private var delivering = false

    func enqueue(_ calls: [@Sendable () -> Void]) {
        guard !calls.isEmpty else {
            return
        }
        lock.withLock { queue += calls }
    }

    func deliver() {
        let begins = lock.withLock { () -> Bool in
            guard !delivering, !queue.isEmpty else {
                return false
            }
            delivering = true
            return true
        }
        guard begins else {
            return
        }
        while let next = lock.withLock({ () -> (@Sendable () -> Void)? in
            guard !queue.isEmpty else {
                delivering = false
                return nil
            }
            return queue.removeFirst()
        }) {
            next()
        }
    }
}
