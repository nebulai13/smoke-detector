import Foundation
import SmokeDetectorCore
import XCTest

// Audit findings 2 and 9: a `TokenStore` (the Keychain) that refuses, or that is slow (NFR-06).

final class SessionStoreFailureTests: XCTestCase {
    private let login = LogInRequest(email: "anna@example.org", password: "pw")

    /// Refreshes answer `access-n` / `refresh-n`, n counting from 1.
    private func numberedRefreshes(_ device: Device) {
        let number = Locked(0)
        device.transport.on("POST", "/auth/refresh") { _ in
            let next = number.withLock { count -> Int in
                count += 1
                return count
            }
            return Reply.json(sessionAnswer(access: "access-\(next)", refresh: "refresh-\(next)"))
        }
    }

    private func refreshBodies(_ device: Device) -> [JSONValue?] {
        device.transport.sent.filter { $0.url.path.hasSuffix("/auth/refresh") }.map { body(of: $0) }
    }

    // MARK: Finding 2: the store cannot write the rotated token

    // Decided: `refresh()` answers `true` and throws nothing. The server has rotated the token: the new access token
    // is good, and the new refresh token is the only one that still works (the old one dies 10 seconds later). A throw
    // would make `API.send` give up a request that can be sent, and the caller cannot do anything about a Keychain
    // error anyway; the session keeps the new token in memory for this run and tries the write again at the next
    // refresh. (What stays at risk: an app ended before a write succeeds starts with the old token; that cannot be
    // helped without a working Keychain.)
    func test_NFR_06_a_rotated_token_the_store_cannot_write_is_kept_in_memory_and_the_user_stays_signed_in() async throws {
        let device = Device(refreshToken: "refresh-0")
        numberedRefreshes(device)
        let session = device.newSession()
        device.tokens.refuse(.write)

        let error = await failure { try await session.refresh() }

        XCTAssertNil(error, "a Keychain that refused the rotated token cost the refresh: \(String(describing: error))")
        XCTAssertEqual(session.status, .signedIn)
        XCTAssertEqual(session.accessToken, "access-1")
        XCTAssertEqual(device.tokens.stored, "refresh-0")
        XCTAssertEqual(device.tokens.attempts, ["refresh-1"], "the write was not even tried")

        // The next refresh in this run sends the token the server gave last, not the stale one of the store.
        device.tokens.refuse(.write, false)
        let renewed = try await session.refresh()

        XCTAssertTrue(renewed)
        XCTAssertEqual(refreshBodies(device), [["refreshToken": "refresh-0"], ["refreshToken": "refresh-1"]])
        XCTAssertEqual(session.accessToken, "access-2")
        XCTAssertEqual(device.tokens.stored, "refresh-2")
    }

    func test_NFR_06_a_write_that_failed_is_tried_again_at_the_next_refresh_also_when_that_refresh_gets_no_answer() async throws {
        let device = Device(refreshToken: "refresh-0")
        numberedRefreshes(device)
        let session = device.newSession()
        device.tokens.refuse(.write)
        _ = try? await session.refresh()
        device.tokens.refuse(.write, false)
        device.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }

        _ = await failure { try await session.refresh() }

        // The token of the last answer reaches the store at the next refresh, whatever that refresh's own fate.
        XCTAssertEqual(device.tokens.stored, "refresh-1")
        XCTAssertTrue(refreshBodies(device).dropFirst().allSatisfy { $0 == ["refreshToken": "refresh-1"] }, "\(refreshBodies(device))")
    }

    func test_FR_ACC_05_a_logout_after_a_failed_write_carries_the_token_in_memory_and_an_owed_one_keeps_it() async throws {
        let device = Device(refreshToken: "refresh-0")
        numberedRefreshes(device)
        device.transport.on("POST", "/auth/logout") { _ in throw ConnectionLost() }
        let session = device.newSession()
        device.tokens.refuse(.write)
        _ = try? await session.refresh()
        device.tokens.refuse(.write, false)

        await session.logOut()

        // `refresh-0` is no good any more: a logout with it would leave the session of `refresh-1` alive.
        let logouts = device.transport.sent.filter { $0.url.path.hasSuffix("/auth/logout") }
        XCTAssertEqual(logouts.map { body(of: $0) }, [["refreshToken": "refresh-1"]])
        // Owed: the next start must deliver it with the token it is owed for.
        XCTAssertTrue(device.flags.isLogoutOwed())
        XCTAssertEqual(device.tokens.stored, "refresh-1")
    }

    func test_NFR_06_a_store_that_cannot_be_read_at_restore_or_refresh_is_cannot_tell_not_signed_out() async throws {
        for owed in [false, true] {
            let device = Device(refreshToken: "refresh-0", logoutOwed: owed)
            numberedRefreshes(device)
            device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
            device.tokens.refuse(.read)
            let session = device.newSession()

            let restoring = await failure { try await session.restore() }
            XCTAssertEqual(restoring as? KeychainRefused, KeychainRefused(), "owed: \(owed): \(String(describing: restoring))")
            XCTAssertEqual(session.status, .unknown, "owed: \(owed)")
            if !owed {
                // (While a logout is owed, a refresh answers "signed out" without reading the store.)
                let refreshing = await failure { try await session.refresh() }
                XCTAssertEqual(refreshing as? KeychainRefused, KeychainRefused(), "\(String(describing: refreshing))")
                XCTAssertEqual(session.status, .unknown)
            }
            XCTAssertEqual(device.transport.calls, [], "owed: \(owed)")
            XCTAssertEqual(device.tokens.stored, "refresh-0", "owed: \(owed)")
            XCTAssertEqual(device.flags.isLogoutOwed(), owed)
        }
    }

    func test_FR_ACC_04_a_store_that_refuses_the_token_of_a_login_makes_the_login_throw_and_nobody_is_signed_in() async throws {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        device.transport.on("POST", "/auth/verify-email") { _ in Reply.json(sessionAnswer()) }
        device.tokens.refuse(.write)
        let session = device.newSession()

        let loggingIn = await failure { try await session.logIn(self.login) }
        let verifying = await failure { try await session.verifyEmail(VerifyEmailRequest(token: "link-token", password: "pw")) }

        XCTAssertEqual(loggingIn as? KeychainRefused, KeychainRefused(), "\(String(describing: loggingIn))")
        XCTAssertEqual(verifying as? KeychainRefused, KeychainRefused(), "\(String(describing: verifying))")
        XCTAssertNotEqual(session.status, .signedIn)
        XCTAssertNil(session.accessToken)
        XCTAssertNil(device.tokens.stored)
    }

    func test_FR_ACC_05_log_out_and_end_never_throw_and_always_sign_out_whatever_the_store_does() async throws {
        for ending in ["logOut", "end"] {
            let device = Device()
            device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
            device.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
            let session = device.newSession()
            try await session.logIn(login)
            device.tokens.refuse(.read)
            device.tokens.refuse(.write)
            device.tokens.refuse(.remove)

            // Neither is `throws`: that they cannot throw is checked by the compiler.
            if ending == "logOut" {
                await session.logOut()
            } else {
                session.end()
            }

            XCTAssertEqual(session.status, .signedOut, ending)
            XCTAssertNil(session.accessToken, ending)
            if ending == "logOut" {
                // Either the logout was delivered (with the token the session holds), or, when the session had to
                // read a store that cannot be read, it is owed (to be delivered at a start).
                let delivered = device.transport.calls.contains("POST /auth/logout")
                XCTAssertTrue(delivered || device.flags.isLogoutOwed(), "neither delivered nor owed")
            } else {
                XCTAssertFalse(device.flags.isLogoutOwed())
            }
        }
    }

    // MARK: Finding 9: session reads never wait for the secure store

    /// Reads `status`, `accessToken`, `userId` and `generation` on a thread of their own; `true` when all four
    /// answered within `seconds`.
    private func readsAnswer(_ session: Session, within seconds: TimeInterval) -> Bool {
        let done = DispatchSemaphore(value: 0)
        Thread.detachNewThread {
            _ = session.status
            _ = session.accessToken
            _ = session.userId
            _ = session.generation
            done.signal()
        }
        return done.wait(timeout: .now() + seconds) == .success
    }

    private func waitUntil(_ seconds: TimeInterval = 2, _ condition: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while Date() < deadline {
            if condition() {
                return true
            }
            Thread.sleep(forTimeInterval: 0.005)
        }
        return condition()
    }

    /// Runs `body` in a task and waits for it on this (non-async) test's thread.
    private func finish(_ body: @escaping @Sendable () async -> Void) -> XCTestExpectation {
        let done = expectation(description: "finished")
        Task.detached {
            await body()
            done.fulfill()
        }
        return done
    }

    func test_NFR_02_while_the_store_writes_the_token_of_a_login_the_session_still_answers_at_once() {
        let device = Device()
        device.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        let slowKeychain = device.tokens.holdNext(.write)
        let login = self.login
        let loggedIn = finish { _ = try? await session.logIn(login) }
        XCTAssertTrue(waitUntil { slowKeychain.hasEntered }, "the login never wrote its token")

        let answered = readsAnswer(session, within: 0.3)
        slowKeychain.release()
        wait(for: [loggedIn], timeout: 5)

        XCTAssertTrue(answered, "status, accessToken, userId or generation waited for the TokenStore")
    }

    func test_NFR_02_while_the_store_reads_the_token_of_a_refresh_the_session_still_answers_at_once() {
        let device = Device(refreshToken: "refresh-0")
        device.transport.on("POST", "/auth/refresh") { _ in Reply.json(sessionAnswer()) }
        let session = device.newSession()
        let slowKeychain = device.tokens.holdNext(.read)
        let restored = finish { _ = try? await session.restore() }
        XCTAssertTrue(waitUntil { slowKeychain.hasEntered }, "the restore never read the store")

        let answered = readsAnswer(session, within: 0.3)
        slowKeychain.release()
        wait(for: [restored], timeout: 5)

        XCTAssertTrue(answered, "status, accessToken, userId or generation waited for the TokenStore")
    }

    func test_NFR_02_while_the_store_removes_the_token_at_end_the_session_still_answers_at_once() {
        let device = Device(refreshToken: "refresh-0")
        let session = device.newSession()
        let slowKeychain = device.tokens.holdNext(.remove)
        let ended = finish { session.end() }
        XCTAssertTrue(waitUntil { slowKeychain.hasEntered }, "end() never removed the token")

        let answered = readsAnswer(session, within: 0.3)
        slowKeychain.release()
        wait(for: [ended], timeout: 5)

        XCTAssertTrue(answered, "status, accessToken, userId or generation waited for the TokenStore")
    }
}
