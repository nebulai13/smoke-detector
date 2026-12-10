// Copied from SmokeDetectorCoreTests/Support/Fakes.swift (the core's tests are not changed; a test target cannot share
// another's support code). Keep the two copies alike.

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

/// The Keychain of the tests: one refresh token, and every write in order (`nil` for a removal).
final class FakeTokenStore: TokenStore, @unchecked Sendable {
    private let token = Locked<String?>(nil)
    private let history = Locked<[String?]>([])

    init(_ initial: String? = nil) {
        token.value = initial
    }

    /// What is stored now.
    var stored: String? { token.value }

    /// Every `setRefreshToken` (the token) and `removeRefreshToken` (`nil`), in order.
    var writes: [String?] { history.value }

    func refreshToken() throws -> String? {
        token.value
    }

    func setRefreshToken(_ newToken: String) throws {
        token.value = newToken
        history.withLock { $0.append(newToken) }
    }

    func removeRefreshToken() throws {
        token.value = nil
        history.withLock { $0.append(nil) }
    }
}

/// `UserDefaults` of the tests.
final class FakeFlags: DeviceFlags, @unchecked Sendable {
    private let owed = Locked(false)

    init(logoutOwed: Bool = false) {
        owed.value = logoutOwed
    }

    func isLogoutOwed() -> Bool {
        owed.value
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

    /// A start of the app.
    func newSession(timeout: Duration = .seconds(30)) -> Session {
        Session(baseURL: baseURL, transport: transport, tokenStore: tokens, flags: flags, timeout: timeout)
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
