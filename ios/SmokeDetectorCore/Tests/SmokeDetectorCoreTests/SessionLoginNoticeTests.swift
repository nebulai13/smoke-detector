import XCTest
@testable import SmokeDetectorCore

/// `Session.onLogin(_:)`: somebody signed in here, as opposed to a stored session that was renewed. The app's install
/// marker is written then: the token in the Keychain is this install's own, and the next start must not remove it.
final class SessionLoginNoticeTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    private func device() -> Device {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: "access-2", refresh: "refresh-2")) }
        device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        return device
    }

    func test_FR_ACC_05_a_login_is_told_once_however_often_the_session_is_renewed() async throws {
        let session = device().newSession()
        let logins = Locked(0)
        session.onLogin { logins.withLock { $0 += 1 } }

        let before = try await session.restore()
        XCTAssertEqual(before, .signedOut)
        XCTAssertEqual(logins.value, 0)
        try await session.logIn(login)
        _ = try await session.refresh()
        XCTAssertEqual(logins.value, 1)

        await session.logOut()
        XCTAssertEqual(logins.value, 1)
        try await session.logIn(login)
        XCTAssertEqual(logins.value, 2)
    }

    /// The stored token may be one that an earlier install left behind: renewing it proves nothing.
    func test_NFR_06_a_stored_session_that_is_renewed_is_no_login() async throws {
        let device = device()
        try await device.newSession().logIn(login)
        let session = device.newSession()
        let logins = Locked(0)
        session.onLogin { logins.withLock { $0 += 1 } }

        let status = try await session.restore()

        XCTAssertEqual(status, .signedIn)
        XCTAssertEqual(logins.value, 0)
    }
}
