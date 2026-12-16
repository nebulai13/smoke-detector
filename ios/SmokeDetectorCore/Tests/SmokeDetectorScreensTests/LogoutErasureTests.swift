import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The audit of the dashboard round, finding A4 (slice 4): a logout erases what the device keeps of the account's logs
// (`Logbook.erase()`, not only `clear()`), from the account gate and from the dashboard; an erasure that fails, or a
// logbook that cannot be opened, does not stop the logout and is reported (`AppModel.storageReporter`,
// `StorageReport.eraseFailed`). Account deletion erases too (`DeleteAccountTests`).

final class LogoutErasureTests: XCTestCase {
    @MainActor
    func test_NFR_03_logging_out_erases_the_accounts_logbook_on_the_device() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let knobs = StoreKnobs()
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        await app.start()

        await app.logOut()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(knobs.erasures, [anna])
    }

    @MainActor
    func test_NFR_03_log_out_anyway_on_the_dashboard_erases_the_logs_that_waited() async throws {
        let phone = Phone()
        phone.givenADashboard()
        phone.givenNoConnectionForLogs()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let knobs = StoreKnobs()
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()
        await model.log()
        await model.logOut()
        XCTAssertNotNil(model.logoutQuestion)

        await model.logOutAnyway()

        await waitForRoute(app, .login)
        XCTAssertEqual(knobs.erasures, [anna])
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 0)
    }

    @MainActor
    func test_NFR_03_an_erasure_that_fails_does_not_stop_the_logout_and_is_reported() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let knobs = StoreKnobs()
        knobs.eraseFails.value = true
        let reporter = FakeStorageReporter()
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        app.storageReporter = reporter
        await app.start()

        await app.logOut()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(app.services.session.status, .signedOut)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
        XCTAssertEqual(phone.accountData.forgotten, [anna])
        XCTAssertEqual(reporter.reports, [.eraseFailed])
    }

    @MainActor
    // Changed by the final audit (G1). It accepted that the files of a logbook that cannot be opened stay on the device
    // (it expected `.eraseFailed` and nothing else). Now they are deleted all the same, through `eraseLogbookFiles`,
    // and a failure is reported only when that fails too (`FinalAuditTests` checks it with real files).
    func test_NFR_03_a_logbook_that_cannot_be_opened_at_the_logout_is_deleted_all_the_same_and_the_logout_goes_on() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let knobs = StoreKnobs()
        knobs.cannotOpen.value = true
        let reporter = FakeStorageReporter()
        let erased = Locked<[String]>([])
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        app.storageReporter = reporter
        app.eraseLogbookFiles = { userId in erased.withLock { $0.append(userId) } }
        await app.start()

        await app.logOut()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
        XCTAssertEqual(erased.value, [anna], "the files of the logbook that could not be opened were left alone")
        XCTAssertEqual(reporter.reports, [], "reported although nothing is left")
    }
}
