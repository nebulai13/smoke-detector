import Foundation
import SmokeDetectorCore
import XCTest

// What the audit of the dashboard round found in the session (slice 4, finding A1): the test of "a login called off by
// a newer one that then fails" (`SessionSecondAuditTests`) began with an empty Keychain only. Here the phone holds a
// token AND the note of a logout that is owed before login A: both must be as they were afterwards. (This pins what
// `Session.signIn` already does: it passes today.)

final class SessionThirdAuditTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")
    private let annaId = "0193a000-0000-7000-8000-00000000000a"

    private func calledOffOverAnOwedLogout(firstPath: String, first: @escaping @Sendable (Session) async throws -> Void) async throws {
        let device = Device(refreshToken: "refresh-before", logoutOwed: true)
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
        // As before A: the old token, and the logout still owed for it.
        XCTAssertEqual(device.tokens.stored, "refresh-before")
        XCTAssertTrue(device.flags.isLogoutOwed(), "the note of the owed logout was lost")

        // The next start delivers the owed logout with the token it was owed for, and signs nobody in.
        let delivered = Locked<[String?]>([])
        device.transport.on("POST", "/auth/logout") { request in
            var token: String?
            if case let .string(text)? = body(of: request)?["refreshToken"] {
                token = text
            }
            delivered.withLock { [token] in $0.append(token) }
            return Reply.noContent()
        }
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer(access: tokenFor(annaId), refresh: "refresh-A2")) }
        let status = try await device.newSession().restore()
        XCTAssertEqual(status, .signedOut)
        XCTAssertEqual(delivered.value, ["refresh-before"])
        XCTAssertFalse(device.transport.calls.contains("POST /auth/refresh"))
    }

    func test_NFR_06_a_login_called_off_by_a_newer_login_that_fails_restores_the_token_and_the_owed_logout_of_before() async throws {
        let login = self.login
        try await calledOffOverAnOwedLogout(firstPath: "/auth/login") { session in
            try await session.logIn(login)
        }
    }

    func test_NFR_06_a_confirmation_called_off_by_a_newer_login_that_fails_restores_the_token_and_the_owed_logout_of_before() async throws {
        try await calledOffOverAnOwedLogout(firstPath: "/auth/verify-email") { session in
            try await session.verifyEmail(VerifyEmailRequest(token: "mail-token", password: "pw"))
        }
    }
}
