import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What the dashboard of the app must do that the web's tests do not say (not ported: new): the device's midnight, the
// server's day against the device's, the logs of the offline start, the product forgotten at logout, and the words of
// dates and numbers in English.

final class DashboardNativeTests: XCTestCase {
    @MainActor
    func test_FR_LOG_05_when_the_devices_day_changes_the_day_is_asked_again_and_the_servers_new_today_is_shown() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(nudges: [BOB_FRIEND])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.nudges.count, 1)

        // The device's midnight (`significantTimeChangeNotification`); the server's today is the 3rd now.
        server.setDashboard(today: day(date: "2026-12-03", count: 0, remaining: 5))
        phone.givenNudges([])
        await model.dayMayHaveChanged()

        await waitForCount(model, 0, 5)
        XCTAssertEqual(model.today?.date, "2026-12-03")
        // The nudges of yesterday are gone, and the earlier days are those of the new today.
        XCTAssertEqual(model.nudges, [])
        let asked = await eventually { phone.daysAsked.last == "?from=\(YESTERDAY)&to=\(TODAY)" }
        XCTAssertTrue(asked, "asked: \(phone.daysAsked)")
    }

    @MainActor
    func test_FR_I18N_02_the_earlier_days_are_those_of_the_servers_today_not_of_the_devices_clock() async throws {
        // The server's today is New Year's Day 2027, whatever the device's clock says.
        let phone = Phone()
        phone.givenADashboard(today: day(date: "2027-01-01"), earlierDays: [day(date: "2026-12-31", count: 1, remaining: 4)])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(phone.daysAsked, ["?from=2026-12-30&to=2026-12-31"])
        XCTAssertEqual(model.openDayRows.map(\.button), [Phrase(.dashboardCheckInYesterday)])
        XCTAssertEqual(LocalDate.adding(-2, to: "2027-01-01"), "2026-12-30")
        XCTAssertEqual(LocalDate.adding(1, to: "2028-02-28"), "2028-02-29")
        XCTAssertEqual(LocalDate.adding(1, to: "2026-02-28"), "2026-03-01")
        XCTAssertNil(LocalDate.adding(1, to: "2026-2-28"))
    }

    @MainActor
    func test_NFR_03_the_logs_of_the_offline_start_go_out_when_the_dashboard_opens_and_are_counted() async throws {
        let phone = Phone(lastAccount: anna)
        phone.givenNoConnection()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
        let offline = OfflineStartModel(app: app, accountId: anna)
        await offline.log()
        XCTAssertEqual(offline.status, Phrase(.offlineLogged, .number(1)))

        // The connection is back: the server knows three, the log of the offline start makes four.
        let server = phone.givenADashboard()
        phone.givenLogsAreCounted(by: server)
        await app.handle(.connectionRestored)
        await waitForRoute(app, .home)
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()

        await waitForCount(model, 4, 5)
        XCTAssertEqual(server.items.count, 1)
        XCTAssertNil(model.waiting)
    }

    @MainActor
    func test_NFR_03_logging_out_forgets_the_product_this_account_logged_last() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let products = FakeLastProducts()
        let (app, model) = try await openDashboard(phone, products: products)
        phone.givenLogsAreCounted(by: server)
        await model.log(.shisha)
        XCTAssertEqual(products.lastProduct(of: anna), .shisha)
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await model.logOut()

        await waitForRoute(app, .login)
        XCTAssertNil(products.lastProduct(of: anna))
        XCTAssertEqual(products.forgottenAccounts, [anna])
    }

    func test_FR_I18N_01_numbers_and_dates_in_English_and_German() {
        XCTAssertEqual(NumberWords.format(12500, language: .en), "12,500")
        XCTAssertEqual(NumberWords.format(12500, language: .de), "12.500")
        XCTAssertEqual(NumberWords.format(7, language: .de), "7")
        XCTAssertEqual(LocalDate.dayAndMonth("2026-11-30", language: .en), "30 November")
        XCTAssertEqual(LocalDate.dayAndMonth("2026-11-30", language: .de), "30. November")
        XCTAssertEqual(LocalDate.dayAndMonth("2027-03-01", language: .de), "1. März")
        XCTAssertNil(LocalDate.dayAndMonth("30.11.2026", language: .en))
    }
}
