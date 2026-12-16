import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Sending the waiting logs in the background (FR-LOG-02, NFR-03; HLD §6 "Background sync", §6.5). iOS starts the app
// for a moment (`BGAppRefreshTask`); what is decided then is decided here, and the app only registers the task:
// - only for the account last signed in here, and only when the stored session is that account's;
// - nothing waiting: no request at all. A renewal rotates the refresh token, and one cut off by the system can cost
//   the login (issue #61), so it is never made without a reason;
// - nothing is shown, nothing is loaded for a screen, nobody is logged out by a failure.

final class BackgroundSendTests: XCTestCase {
    private func sender(_ phone: Phone, services: Services? = nil) -> BackgroundSend {
        BackgroundSend(services: services ?? phone.services(), lastAccount: phone.lastAccount)
    }

    func test_FR_LOG_02_the_background_sends_what_waits_for_the_account_whose_session_is_stored() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette, .vape])
        let sent = phone.givenLogsAreAccepted()

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .sent)
        XCTAssertEqual(sent.value.map(\.ids.count), [2])
        XCTAssertEqual(sent.value.first?.authorization, "Bearer \(tokenFor(anna))")
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 0)
    }

    func test_FR_LOG_02_the_background_loads_nothing_for_a_screen() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        _ = phone.givenLogsAreAccepted()

        _ = await sender(phone).run()

        XCTAssertEqual(phone.transport.sent.map { FakeTransport.path(of: $0.url) }, ["/auth/refresh", "/logs/sync"])
    }

    func test_NFR_03_with_nothing_waiting_the_background_sends_no_request_so_no_refresh_token_is_rotated() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .nothingWaits)
        XCTAssertEqual(phone.transport.sent.count, 0)
        XCTAssertEqual(try phone.device.tokens.refreshToken(), "refresh-0")
    }

    func test_NFR_03_with_nobody_remembered_the_background_does_nothing() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .nothingWaits)
        XCTAssertEqual(phone.transport.sent.count, 0)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_06_logs_of_one_account_are_never_sent_with_the_session_of_another() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn(member(id: bob, displayName: "Bob"))
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        let sent = phone.givenLogsAreAccepted()

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .notSent)
        XCTAssertEqual(sent.value.count, 0)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_03_without_a_stored_session_nothing_is_sent_and_the_logs_stay() async throws {
        let phone = Phone(lastAccount: anna)
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        let sent = phone.givenLogsAreAccepted()

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .notSent)
        XCTAssertEqual(sent.value.count, 0)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_03_without_a_connection_the_logs_the_session_and_the_remembered_account_stay() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenNoConnection()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .notSent)
        XCTAssertEqual(try phone.device.tokens.refreshToken(), "refresh-0")
        XCTAssertEqual(phone.lastAccount.stored, anna)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    func test_NFR_03_a_server_that_fails_the_sync_leaves_the_logs_for_the_next_time() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        phone.transport.on("POST", "/logs/sync") { _ in Reply.problem(503, "unavailable") }

        let outcome = await sender(phone).run()

        XCTAssertEqual(outcome, .notSent)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    /// The app was only suspended: its session lives in memory, so nothing is renewed and nothing rotated.
    func test_NFR_06_a_session_already_signed_in_is_used_as_it_is() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        _ = phone.givenLogsAreAccepted()
        let services = phone.services()
        _ = try await services.session.restore()
        XCTAssertEqual(phone.count("POST", "/auth/refresh"), 1)
        _ = try await services.logbook(for: anna).log(LogInput(productType: .cigarette))

        let outcome = await sender(phone, services: services).run()

        XCTAssertEqual(outcome, .sent)
        XCTAssertEqual(phone.count("POST", "/auth/refresh"), 1)
        XCTAssertEqual(phone.count("POST", "/logs/sync"), 1)
    }

    /// The logbook file or the Keychain cannot be read (the phone was not unlocked since it started).
    func test_NFR_03_a_logbook_that_cannot_be_opened_is_cannot_tell_and_costs_nothing() async throws {
        struct Locked: Error {}
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        let services = Services(baseURL: baseURL, transport: phone.transport, tokenStore: phone.device.tokens, flags: phone.device.flags) { _ in
            throw Locked()
        }

        let outcome = await sender(phone, services: services).run()

        XCTAssertEqual(outcome, .notSent)
        XCTAssertEqual(phone.transport.sent.count, 0)
        XCTAssertEqual(try phone.device.tokens.refreshToken(), "refresh-0")
    }

    /// Whether the app asks the system for a background run when it goes to the background.
    func test_FR_LOG_02_a_background_run_is_wanted_only_while_logs_wait_for_the_remembered_account() async throws {
        let phone = Phone(lastAccount: anna)
        let nothing = await sender(phone).isWanted()
        XCTAssertFalse(nothing)

        try await phone.givenLogsWaiting(of: bob, [.cigarette])
        let somebodyElses = await sender(phone).isWanted()
        XCTAssertFalse(somebodyElses)

        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        let own = await sender(phone).isWanted()
        XCTAssertTrue(own)
        XCTAssertEqual(phone.transport.sent.count, 0)
    }

    /// The same rule as everywhere (NFR-06): what the outcome prints tells nothing about the account.
    /// "Cannot tell" is no "nothing waits": a run that met a locked phone must be asked for again, or the logs stay until
    /// somebody opens the app.
    func test_FR_LOG_02_a_background_run_stays_wanted_while_the_logbook_cannot_be_opened() async throws {
        struct Locked: Error {}
        let phone = Phone(lastAccount: anna)
        let services = Services(baseURL: baseURL, transport: phone.transport, tokenStore: phone.device.tokens, flags: phone.device.flags) { _ in
            throw Locked()
        }

        let wanted = await sender(phone, services: services).isWanted()

        XCTAssertTrue(wanted)
        XCTAssertEqual(phone.transport.sent.count, 0)
    }

    func test_NFR_06_what_the_background_run_prints_names_nobody() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        _ = phone.givenLogsAreAccepted()
        let sender = sender(phone)
        let outcome = await sender.run()

        for text in ["\(outcome)", String(reflecting: sender), "\(sender)"] {
            XCTAssertFalse(text.contains(anna), text)
            XCTAssertFalse(text.contains("refresh-"), text)
        }
    }
}
