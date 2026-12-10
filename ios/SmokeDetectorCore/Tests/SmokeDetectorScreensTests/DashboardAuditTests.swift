import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What an audit of the web's dashboard found on 2026-12-02 (HLD §6.2 "Changed after the audits of 2026-12-02"),
// ported from `web/src/app/dashboard.audit.test.tsx`, in the same order.
//
// Dropped: "NFR-09: the count is read out when it changes, as a whole" and "NFR-09: taking a log back leaves the focus
// on the big button" (`aria-live` and the focus are the view's: hand checks in `ios/README.md`); "NFR-03: when somebody
// else signed in in another tab, their token never carries this account's logs" (no tabs: on the phone only a login
// in this app changes whose the session is, and that goes through a logout and the login screen; that a logbook never
// sends with another account's token is the core's `AccountGuardTests`).
// Adapted: Escape is `closeProducts()` and the focus a hand check; the keyboard inside the modal question is the
// system alert's, and its Escape is dismissing it (`stayLoggedIn()`); "a browser that keeps no data" (IndexedDB
// refused) is a logbook store the device cannot open.

/// What a store that cannot be opened throws.
struct StorageRefused: Error {}

final class DashboardAuditTests: XCTestCase {
    @MainActor
    func test_FR_LOG_01_the_tap_counts_before_the_server_has_answered() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        let gate = Gate()
        phone.transport.on("POST", "/logs/sync") { request in
            await gate.wait()
            return Reply.json(["results": [], "days": []])
        }
        _ = server

        let logging = await whileOnItsWay({ await model.log() }, until: { phone.count("POST", "/logs/sync") == 1 })

        // The answer is still behind the gate.
        XCTAssertEqual(model.count, countOf(4, 5))
        await gate.open()
        await logging.value
    }

    @MainActor
    func test_NFR_09_choosing_another_product_closes_the_list_and_the_list_closes_without_a_choice() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreCounted(by: server)

        model.toggleProducts()
        XCTAssertTrue(model.productListOpen)
        model.closeProducts()

        XCTAssertFalse(model.productListOpen)
        XCTAssertEqual(model.productChoices, [])
        XCTAssertEqual(server.items, [])

        model.toggleProducts()
        await model.log(.vape)

        XCTAssertFalse(model.productListOpen)
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productVape)))
    }

    @MainActor
    func test_NFR_09_the_question_before_logging_out_is_dismissed_as_staying_logged_in() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        await model.logOut()
        XCTAssertEqual(model.logoutQuestion, Phrase(.logoutLost, .number(1)))

        // Dismissed (the system's cancel gesture): the safe answer.
        model.stayLoggedIn()

        XCTAssertNil(model.logoutQuestion)
        XCTAssertFalse(model.loggingOut)
        XCTAssertTrue(model.canLog)
        XCTAssertEqual(app.services.session.status, .signedIn)
        XCTAssertEqual(app.route, .home)
    }

    @MainActor
    func test_NFR_03_a_device_that_cannot_keep_the_logs_says_so_when_a_log_is_made_and_logging_out_still_works() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let services = Services(baseURL: baseURL, transport: phone.transport, tokenStore: phone.device.tokens, flags: phone.device.flags) { _ in
            throw StorageRefused()
        }
        let app = AppModel(services: services, lastAccount: phone.lastAccount, accountData: phone.accountData, language: .en, timeZone: "Europe/Vienna")
        await app.start()
        XCTAssertEqual(app.route, .home)
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()
        XCTAssertEqual(model.count, countOf(3, 5))

        await model.log()

        XCTAssertEqual(model.message, Phrase(.dashboardNotKept))
        // Not counted: what cannot be kept is not shown as logged.
        XCTAssertEqual(model.count, countOf(3, 5))

        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        await model.logOut()

        await waitForRoute(app, .login)
    }

    @MainActor
    func test_FR_LOG_07_a_reason_this_version_does_not_know_is_said_in_general_words_not_shown_raw() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreRefused("something_new")

        await model.log()

        XCTAssertEqual(model.notes.map(\.text), [Phrase(.rejectionUnknown)])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.rejectionUnknown.rawValue, "en"), "A log was not counted.")
    }

    @MainActor
    func test_FR_LOG_04_an_earlier_day_that_became_final_meanwhile_is_taken_out_of_still_open() async throws {
        let phone = Phone()
        phone.givenADashboard(earlierDays: [day(date: YESTERDAY, count: 6, remaining: 0)])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.openDayRows.map(\.date), [YESTERDAY])
        phone.transport.on("POST", "/days/:date/check-in") { _ in Reply.problem(409, "day_finalized") }

        await model.checkIn(date: YESTERDAY)

        XCTAssertEqual(model.message, Phrase(.dashboardDayClosed))
        XCTAssertEqual(model.openDayRows, [])
        XCTAssertEqual(model.openDays, [])
    }

    @MainActor
    private func checkInCannotBe(_ type: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone, file: file, line: line)
        phone.transport.on("POST", "/days/:date/check-in") { _ in Reply.problem(409, type) }

        await model.checkIn()

        XCTAssertEqual(model.message, Phrase(.dashboardCannotCheckIn), file: file, line: line)
        XCTAssertNotEqual(model.message, Phrase(.problemUnexpected), file: file, line: line)
    }

    @MainActor
    func test_FR_LOG_04_day_in_future_is_said_as_what_it_is_not_as_try_again() async throws {
        try await checkInCannotBe("day_in_future")
    }

    @MainActor
    func test_FR_LOG_04_day_before_start_is_said_as_what_it_is_not_as_try_again() async throws {
        try await checkInCannotBe("day_before_start")
    }

    @MainActor
    func test_FR_PLAN_01_a_check_in_that_says_there_is_no_plan_leads_to_the_onboarding() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.transport.on("POST", "/days/:date/check-in") { _ in Reply.problem(409, "plan_required") }

        await model.checkIn()

        XCTAssertEqual(app.route, .onboarding)
        XCTAssertNil(model.message)
    }
}
