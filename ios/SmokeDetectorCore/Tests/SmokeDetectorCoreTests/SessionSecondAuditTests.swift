import Foundation
import SmokeDetectorCore
import XCTest

// What a second audit of the session found (findings A1, A2, A4): a login called off by a newer one left its token in
// the Keychain; a login over an owed logout counted as signed in before the note was cleared; a listener that had
// unsubscribed still heard a change queued before.

/// `UserDefaults` of the tests that notes, at each change of the flag, what the session's status was at that moment.
private final class WatchedFlags: DeviceFlags, @unchecked Sendable {
    private let owed: Locked<Bool>
    let session = Locked<Session?>(nil)
    /// "owed=<value> while <status>", in order.
    let changes = Locked<[String]>([])
    /// The shared record of the test: flag changes and what the listeners heard, in order.
    let record: Locked<[String]>

    init(logoutOwed: Bool, record: Locked<[String]>) {
        owed = Locked(logoutOwed)
        self.record = record
    }

    func isLogoutOwed() -> Bool {
        owed.value
    }

    func setLogoutOwed(_ value: Bool) {
        let status = session.value.map { "\($0.status)" } ?? "?"
        changes.withLock { $0.append("owed=\(value) while \(status)") }
        record.withLock { $0.append("owed=\(value)") }
        owed.value = value
    }
}

final class SessionSecondAuditTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")
    private let annaId = "0193a000-0000-7000-8000-00000000000a"

    private func refreshCalls(_ device: Device) -> [String] {
        device.transport.calls.filter { $0.hasPrefix("POST /auth/refresh") }
    }

    // MARK: A1: a sign-in called off by a newer one leaves nothing behind

    /// Login (or confirmation) A is answered while the Keychain is slow; login B starts meanwhile and is refused.
    private func signInCalledOffByAFailedLogin(firstPath: String, first: @escaping @Sendable (Session) async throws -> Void) async throws {
        let device = Device()
        let annaId = self.annaId
        device.transport.on("POST", firstPath) { _ in Reply.json(sessionAnswer(access: tokenFor(annaId), refresh: "refresh-A")) }
        let session = device.newSession()
        let slowKeychain = device.tokens.holdNext(.write)
        let signingIn = Task { try await first(session) }
        let writing = await eventually { slowKeychain.hasEntered }
        XCTAssertTrue(writing, "sign-in A never wrote its token")

        // Login B is sent while A's token is being written, and is refused.
        device.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }
        let refused = await failure { try await session.logIn(self.login) }
        slowKeychain.release()
        let calledOff = await failure { try await signingIn.value }

        XCTAssertEqual((refused as? APIProblem)?.type, "invalid_credentials")
        XCTAssertTrue(calledOff is CancellationError, "sign-in A was not called off: \(String(describing: calledOff))")
        XCTAssertNotEqual(session.status, .signedIn)
        // The Keychain holds what it held before A: nothing.
        XCTAssertNil(device.tokens.stored, "the token of the sign-in that was called off stayed in the Keychain")

        // The next start signs nobody in as A, and does not even ask.
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: tokenFor(annaId), refresh: "refresh-A2")) }
        let next = device.newSession()
        let status = try await next.restore()
        XCTAssertEqual(status, .signedOut)
        XCTAssertEqual(refreshCalls(device), [])
    }

    func test_NFR_06_a_login_called_off_by_a_newer_login_that_then_fails_leaves_the_keychain_as_it_was() async throws {
        let login = self.login
        try await signInCalledOffByAFailedLogin(firstPath: "/auth/login") { session in
            try await session.logIn(login)
        }
    }

    func test_NFR_06_a_confirmation_called_off_by_a_newer_login_that_then_fails_leaves_the_keychain_as_it_was() async throws {
        try await signInCalledOffByAFailedLogin(firstPath: "/auth/verify-email") { session in
            try await session.verifyEmail(VerifyEmailRequest(token: "mail-token", password: "pw"))
        }
    }

    // MARK: A2: the note "a logout is owed" is cleared before the login counts

    func test_FR_ACC_05_a_login_over_an_owed_logout_clears_the_note_before_the_session_counts_as_signed_in() async throws {
        let device = Device(refreshToken: "refresh-old")
        let record = Locked<[String]>([])
        let flags = WatchedFlags(logoutOwed: true, record: record)
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: "access-new", refresh: "refresh-new")) }
        let session = Session(baseURL: baseURL, transport: device.transport, tokenStore: device.tokens, flags: flags)
        flags.session.value = session
        _ = session.onChange { status in record.withLock { $0.append("heard \(status)") } }

        try await session.logIn(login)

        XCTAssertEqual(session.status, .signedIn)
        // A crash between the two must not leave a new session with the note: the next start would log it out.
        XCTAssertTrue(flags.changes.value.contains { $0.hasPrefix("owed=false") }, "the note was never cleared")
        XCTAssertFalse(flags.changes.value.contains("owed=false while signedIn"), "the note was cleared after the session counted as signed in: \(flags.changes.value)")
        let cleared = record.value.firstIndex(of: "owed=false")
        let heard = record.value.firstIndex(of: "heard signedIn")
        XCTAssertNotNil(cleared)
        XCTAssertNotNil(heard)
        if let cleared, let heard {
            XCTAssertLessThan(cleared, heard, "\(record.value)")
        }
        XCTAssertEqual(device.tokens.stored, "refresh-new")
    }

    // MARK: A4: a listener that unsubscribed hears nothing more

    func test_NFR_06_a_listener_that_unsubscribed_is_not_called_for_a_change_queued_before() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        let heard = Locked<[String]>([])
        let second = Locked<Unsubscribe?>(nil)
        // The first listener, hearing the change, unsubscribes the second, whose call for the same change is queued.
        _ = session.onChange { status in
            heard.withLock { $0.append("first \(status)") }
            second.value?()
        }
        second.value = session.onChange { status in
            heard.withLock { $0.append("second \(status)") }
        }

        try await session.logIn(login)

        XCTAssertEqual(heard.value, ["first signedIn"])
    }
}
