import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// A check-in of an earlier day whose streak a later open day has ended (SRS FR-GAME-06; decided by the owner on
// 2026-12-09), ported from `web/src/app/streak-hint.test.tsx` in the same order: the server leaves the streak out of
// what the day celebrates, and the screen says which day is still open and that checking it in keeps the streak.
// Adapted: "in the region that is read out" is `DashboardModel.celebration` (the view's status region).

final class StreakHintTests: XCTestCase {
    private let noStreak = [event("checked_in"), event("under_limit_day", 4)]
    private var withStreak: [JSONValue] { noStreak + [event("streak_extended", 4)] }

    @MainActor
    private func checkInTheDayBeforeYesterday(
        events: [JSONValue],
        yesterdayCheckedIn: Bool = false,
        me: JSONValue = member(),
        file: StaticString = #filePath,
        line: UInt = #line
    ) async throws -> DashboardModel {
        let phone = Phone()
        phone.givenADashboard(
            me: me,
            earlierDays: [day(date: TWO_DAYS_AGO, count: 2, remaining: 3), day(date: YESTERDAY, count: 1, remaining: 4, checkedIn: yesterdayCheckedIn)]
        )
        let (_, model) = try await openDashboard(phone, file: file, line: line)
        phone.givenCheckInAnswers(
            day: day(date: TWO_DAYS_AGO, count: 2, remaining: 3, checkedIn: true),
            events: events,
            progress: progress(checkIn: events.count == noStreak.count ? 0 : 4)
        )
        XCTAssertTrue(model.openDayRows.contains { $0.date == TWO_DAYS_AGO }, "30 November is offered", file: file, line: line)
        await model.checkIn(date: TWO_DAYS_AGO)
        return model
    }

    @MainActor
    func test_FR_GAME_06_says_that_yesterday_is_still_open_and_that_checking_it_in_keeps_the_streak() async throws {
        let model = try await checkInTheDayBeforeYesterday(events: noStreak)

        XCTAssertEqual(model.celebration?.lines, [
            Phrase(.eventCheckedIn),
            Phrase(.eventUnderLimitDay, .number(4)),
            Phrase(.dashboardStreakEndedYesterday),
        ])
        // The hint is no event: nothing to play for it.
        XCTAssertEqual(model.celebration?.events, [.checkedIn, .underLimitDay])
        // The way to do it is still there.
        XCTAssertEqual(model.openDayRows.map(\.button), [Phrase(.dashboardCheckInYesterday)])
        let catalog = try Catalog.load()
        XCTAssertEqual(
            catalog.text(TextKey.dashboardStreakEndedYesterday.rawValue, "en"),
            "Yesterday is not checked in yet, and that ended your check-in streak. Check in yesterday while it is open, and the streak goes on."
        )
    }

    @MainActor
    func test_FR_GAME_06_says_nothing_of_the_kind_when_the_day_celebrates_its_streak() async throws {
        let model = try await checkInTheDayBeforeYesterday(events: withStreak)

        XCTAssertEqual(model.celebration?.lines.last, Phrase(.eventStreakExtended, .number(4)))
        XCTAssertFalse(model.celebration?.lines.contains(Phrase(.dashboardStreakEndedYesterday)) ?? true)
    }

    @MainActor
    func test_FR_GAME_06_says_nothing_of_the_kind_when_no_later_day_is_open_and_not_checked_in() async throws {
        // No streak in the answer for another reason (an app from before, a server that says less): nothing to point at.
        let model = try await checkInTheDayBeforeYesterday(events: noStreak, yesterdayCheckedIn: true)

        XCTAssertEqual(model.celebration?.lines, [Phrase(.eventCheckedIn), Phrase(.eventUnderLimitDay, .number(4))])
    }

    @MainActor
    func test_FR_ACC_09_in_German() async throws {
        let model = try await checkInTheDayBeforeYesterday(events: noStreak, me: member(locale: "de"))

        XCTAssertEqual(model.celebration?.lines.last, Phrase(.dashboardStreakEndedYesterday))
        let catalog = try Catalog.load()
        XCTAssertEqual(
            catalog.text(TextKey.dashboardStreakEndedYesterday.rawValue, "de"),
            "Für gestern fehlt noch der Check-in, und das hat deine Check-in-Serie beendet. Hol ihn nach, solange der Tag offen ist, dann läuft die Serie weiter."
        )
    }
}
