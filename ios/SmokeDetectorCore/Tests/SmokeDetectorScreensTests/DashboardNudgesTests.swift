import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Who nudged the user (SRS FR-SOC-03; HLD §6.2 "Nudges on the dashboard"), ported from the dashboard's part of
// `web/src/app/nudges.test.tsx` ("who nudged the user", 6 tests) and of `web/src/app/social.audit.test.tsx` ("who
// nudged the user: what the audit found", 2 tests), in that order. The friends screen's part ("nudging a friend")
// comes with the friends screen. Adapted: `visibilitychange` is `handle(.becameActive)`; the region "Nudges" is
// `DashboardModel.nudges` (no region when it is empty).

final class DashboardNudgesTests: XCTestCase {
    @MainActor
    func test_FR_SOC_03_the_dashboard_says_who_nudged_the_first_one_first() async throws {
        let phone = Phone()
        phone.givenADashboard(nudges: [CAROL_FRIEND, BOB_FRIEND])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.nudges, [Phrase(.dashboardNudgedBy, .text("Carol")), Phrase(.dashboardNudgedBy, .text("Bob"))])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.dashboardNudgedBy.rawValue, "en"), "%@ nudged you to check in.")
    }

    @MainActor
    func test_FR_SOC_03_without_a_nudge_there_is_nothing_about_nudges() async throws {
        let phone = Phone()
        phone.givenADashboard(nudges: [])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(phone.count("GET", "/nudges"), 1, "the nudges were asked for")
        XCTAssertEqual(model.nudges, [])
    }

    @MainActor
    func test_FR_SOC_03_nudges_that_cannot_be_loaded_cost_nothing_the_dashboard_is_there_without_a_complaint() async throws {
        let phone = Phone()
        phone.givenADashboard()
        phone.transport.on("GET", "/nudges") { _ in Reply.problem(503, "service_unavailable") }

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.nudges, [])
        XCTAssertNil(model.message)
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_FR_SOC_03_after_the_check_in_the_nudges_are_gone() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(nudges: [BOB_FRIEND])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.nudges, [Phrase(.dashboardNudgedBy, .text("Bob"))])
        server.setDashboard(today: day(checkedIn: true))
        phone.givenCheckInAnswers(day: day(checkedIn: true))

        await model.checkIn()

        let gone = await eventually { await model.nudges.isEmpty }
        XCTAssertTrue(gone)
    }

    @MainActor
    func test_FR_SOC_03_a_day_that_is_checked_in_shows_no_nudge_whatever_the_server_says() async throws {
        let phone = Phone()
        phone.givenADashboard(today: day(checkedIn: true), nudges: [BOB_FRIEND])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(phone.count("GET", "/nudges"), 1, "the nudges were asked for")
        XCTAssertTrue(model.isCheckedIn)
        XCTAssertEqual(model.nudges, [])
    }

    @MainActor
    func test_FR_SOC_03_in_German() async throws {
        let phone = Phone()
        phone.givenADashboard(me: member(locale: "de"), nudges: [BOB_FRIEND])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.nudges, [Phrase(.dashboardNudgedBy, .text("Bob"))])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.dashboardNudgesTitle.rawValue, "de"), "Anstupser")
        XCTAssertEqual(catalog.text(TextKey.dashboardNudgedBy.rawValue, "de"), "%@ hat dich angestupst: Zeit für den Check-in.")
    }

    // From `social.audit.test.tsx`.

    @MainActor
    func test_FR_SOC_03_coming_back_to_the_app_asks_for_the_nudges_again() async throws {
        let phone = Phone()
        phone.givenADashboard(nudges: [])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.nudges, [])

        phone.givenNudges([BOB_FRIEND])
        await model.handle(.becameActive)

        let shown = await eventually { await model.nudges == [Phrase(.dashboardNudgedBy, .text("Bob"))] }
        XCTAssertTrue(shown, "shown: \(model.nudges)")
    }

    @MainActor
    func test_FR_SOC_03_a_nudge_of_yesterday_is_not_shown_on_a_new_day_even_when_the_nudges_cannot_be_asked_again() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(nudges: [BOB_FRIEND])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.nudges, [Phrase(.dashboardNudgedBy, .text("Bob"))])

        // The next day begins while the app is in the background, and the nudges do not answer.
        server.setDashboard(today: day(date: "2026-12-03", count: 0, remaining: 5))
        phone.transport.on("GET", "/nudges") { _ in Reply.problem(503, "service_unavailable") }
        await model.handle(.becameActive)

        await waitForCount(model, 0, 5)
        XCTAssertEqual(model.nudges, [])
    }
}
