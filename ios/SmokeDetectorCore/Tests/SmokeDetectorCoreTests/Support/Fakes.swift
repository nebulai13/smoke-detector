import Foundation
import SmokeDetectorCore
import XCTest

/// A value shared between a test and the closures of its fakes.
final class Locked<Value>: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: Value

    init(_ value: Value) {
        stored = value
    }

    var value: Value {
        get { lock.withLock { stored } }
        set { lock.withLock { stored = newValue } }
    }

    @discardableResult
    func withLock<Result>(_ body: (inout Value) -> Result) -> Result {
        lock.withLock { body(&stored) }
    }
}

/// What a fake `TokenStore` throws when it is told to refuse (a Keychain error).
struct KeychainRefused: Error, Equatable {}

/// The calls of a `TokenStore`.
enum StoreCall: Sendable {
    case read, write, remove
}

/// Holds the thread of one call of a fake (a slow Keychain, a slow `UserDefaults`) until the test releases it. Never
/// for ever: after `limit` the call goes on by itself, so a core that waits for it makes the test fail, not hang.
final class Blocker: @unchecked Sendable {
    private let entered = DispatchSemaphore(value: 0)
    private let released = DispatchSemaphore(value: 0)
    private let limit: TimeInterval
    private let inside = Locked(false)

    init(limit: TimeInterval = 2) {
        self.limit = limit
    }

    /// Whether the call has arrived at the blocker.
    var hasEntered: Bool { inside.value }

    /// Called by the fake: waits until released (or until `limit`).
    func hold() {
        inside.value = true
        entered.signal()
        _ = released.wait(timeout: .now() + limit)
    }

    /// Lets the held call go on.
    func release() {
        released.signal()
    }
}

/// The Keychain of the tests: one refresh token, and every write in order (`nil` for a removal). It can be told to
/// refuse a kind of call (`refuse`), or to hold the next call of a kind until the test releases it (`holdNext`).
final class FakeTokenStore: TokenStore, @unchecked Sendable {
    private let token = Locked<String?>(nil)
    private let history = Locked<[String?]>([])
    private let tried = Locked<[String?]>([])
    private let refusing = Locked<Set<StoreCall>>([])
    private let holding = Locked<[StoreCall: Blocker]>([:])

    init(_ initial: String? = nil) {
        token.value = initial
    }

    /// What is stored now.
    var stored: String? { token.value }

    /// Every `setRefreshToken` (the token) and `removeRefreshToken` (`nil`) that succeeded, in order.
    var writes: [String?] { history.value }

    /// Every `setRefreshToken` and `removeRefreshToken` that was tried, also the refused ones, in order.
    var attempts: [String?] { tried.value }

    /// From now on, calls of this kind throw `KeychainRefused` (`false`: they work again).
    func refuse(_ call: StoreCall, _ refused: Bool = true) {
        refusing.withLock { calls in
            if refused {
                calls.insert(call)
            } else {
                calls.remove(call)
            }
        }
    }

    /// The next call of this kind waits (on its own thread) until the returned blocker is released.
    func holdNext(_ call: StoreCall, limit: TimeInterval = 2) -> Blocker {
        let blocker = Blocker(limit: limit)
        holding.withLock { $0[call] = blocker }
        return blocker
    }

    private func enter(_ call: StoreCall) throws {
        holding.withLock { $0.removeValue(forKey: call) }?.hold()
        if refusing.value.contains(call) {
            throw KeychainRefused()
        }
    }

    func refreshToken() throws -> String? {
        try enter(.read)
        return token.value
    }

    func setRefreshToken(_ newToken: String) throws {
        tried.withLock { $0.append(newToken) }
        try enter(.write)
        token.value = newToken
        history.withLock { $0.append(newToken) }
    }

    func removeRefreshToken() throws {
        tried.withLock { $0.append(nil) }
        try enter(.remove)
        token.value = nil
        history.withLock { $0.append(nil) }
    }
}

/// `UserDefaults` of the tests. The next `isLogoutOwed()` can be held until the test releases it
/// (`holdNextOwedCheck`), to let something happen between that check and what follows it.
final class FakeFlags: DeviceFlags, @unchecked Sendable {
    private let owed = Locked(false)
    private let holding = Locked<Blocker?>(nil)

    init(logoutOwed: Bool = false) {
        owed.value = logoutOwed
    }

    func holdNextOwedCheck(limit: TimeInterval = 2) -> Blocker {
        let blocker = Blocker(limit: limit)
        holding.value = blocker
        return blocker
    }

    /// A held check answers what the flag was when it was asked, after it is released (like a thread that is
    /// paused right after the check).
    func isLogoutOwed() -> Bool {
        let answer = owed.value
        holding.withLock { held -> Blocker? in
            defer { held = nil }
            return held
        }?.hold()
        return answer
    }

    func setLogoutOwed(_ value: Bool) {
        owed.value = value
    }
}

/// One device: its network, its Keychain and its flags. A new `Session` on the same device is the next start of
/// the app.
final class Device: Sendable {
    let transport = FakeTransport()
    let tokens: FakeTokenStore
    let flags: FakeFlags

    init(refreshToken: String? = nil, logoutOwed: Bool = false) {
        tokens = FakeTokenStore(refreshToken)
        flags = FakeFlags(logoutOwed: logoutOwed)
    }

    /// A start of the app. `now` is the clock of a refresh's tries (default: the real one).
    func newSession(timeout: Duration = .seconds(30), now: (@Sendable () -> ContinuousClock.Instant)? = nil) -> Session {
        Session(
            baseURL: baseURL,
            transport: transport,
            tokenStore: tokens,
            flags: flags,
            timeout: timeout,
            now: now ?? { ContinuousClock.now }
        )
    }

    func newAPI(_ session: Session, timeout: Duration = .seconds(30), asUser: String? = nil) -> API {
        API(baseURL: baseURL, session: session, transport: transport, timeout: timeout, asUser: asUser)
    }
}

/// A door a fake request waits behind until the test opens it.
actor Gate {
    private var isOpen = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if isOpen {
            return
        }
        await withCheckedContinuation { waiting.append($0) }
    }

    func open() {
        isOpen = true
        let continuations = waiting
        waiting = []
        for continuation in continuations {
            continuation.resume()
        }
    }
}

/// Waits until `condition` holds, at most `timeout`. `false` when it never did.
func eventually(timeout: Duration = .seconds(2), _ condition: @Sendable () async -> Bool) async -> Bool {
    let clock = ContinuousClock()
    let deadline = clock.now + timeout
    while clock.now < deadline {
        if await condition() {
            return true
        }
        try? await Task.sleep(for: .milliseconds(5))
    }
    return await condition()
}

/// Runs `body` and returns what it threw, `nil` when it threw nothing.
func failure<T>(of body: () async throws -> T) async -> (any Error)? {
    do {
        _ = try await body()
        return nil
    } catch {
        return error
    }
}

/// An access token of the shape the server makes (a JWT whose payload names the user in `sub`).
func tokenFor(_ userId: String) -> String {
    "\(base64URL(#"{"typ":"JWT","alg":"HS256"}"#)).\(base64URL(#"{"sub":"\#(userId)","iat":1,"exp":2}"#)).signature"
}

func base64URL(_ text: String) -> String {
    Data(text.utf8).base64EncodedString()
        .replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_")
        .replacingOccurrences(of: "=", with: "")
}

/// Standard base64 with padding, like the browser's `btoa` of ASCII text.
func btoa(_ text: String) -> String {
    Data(text.utf8).base64EncodedString()
}

/// `2026-11-17T12:00:00Z` or `2026-11-16T21:30:15.250Z` as a `Date`.
func instant(_ text: String) -> Date {
    let formatter = ISO8601DateFormatter()
    formatter.formatOptions = text.contains(".") ? [.withInternetDateTime, .withFractionalSeconds] : [.withInternetDateTime]
    guard let date = formatter.date(from: text) else {
        fatalError("not an instant: \(text)")
    }
    return date
}

/// The body of a `Session` answer in body mode (the native app's `refreshIn: body`).
func sessionAnswer(access: String = "access-1", refresh: String = "refresh-1") -> JSONValue {
    ["accessToken": .string(access), "tokenType": "Bearer", "expiresIn": 900, "refreshToken": .string(refresh)]
}

/// A clock that stands still until the test moves it.
final class FakeClock: @unchecked Sendable {
    private let current = Locked(ContinuousClock.now)

    var now: ContinuousClock.Instant { current.value }

    func advance(by duration: Duration) {
        current.withLock { $0 = $0 + duration }
    }

    /// For `Session(now:)`.
    var reading: @Sendable () -> ContinuousClock.Instant {
        { [self] in now }
    }
}
