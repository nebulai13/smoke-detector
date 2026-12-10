import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The words of slice 4 that no ported test names (new): "Done" above the number pad (the audit of the dashboard round),
// the keys of every badge, milestone and reaction, and the dates of a moment in the account's zone.

final class Slice4WordsTests: XCTestCase {
    func test_FR_I18N_01_the_number_pad_says_done_in_both_languages() throws {
        // Passes once the generator has the key (it does): the button of `NumberPadDone` takes it from the catalog.
        XCTAssertEqual(try words([.commonDone], "en"), ["Done"])
        XCTAssertEqual(try words([.commonDone], "de"), ["Fertig"])
        XCTAssertTrue(TextKey.appOnly.contains(.commonDone))
    }

    func test_FR_I18N_01_every_badge_milestone_reaction_and_choice_has_its_key() {
        XCTAssertEqual(BadgeKey.allCases.map(\.aboutKey.rawValue), BadgeKey.allCases.map { "badges.about.\($0.rawValue)" })
        XCTAssertEqual(HealthMilestoneKey.allCases.map(\.nameKey.rawValue), HealthMilestoneKey.allCases.map { "milestones.name.\($0.rawValue)" })
        XCTAssertEqual(HealthMilestoneKey.allCases.map(\.afterKey.rawValue), HealthMilestoneKey.allCases.map { "milestones.after.\($0.rawValue)" })
        XCTAssertEqual(HealthMilestoneKey.allCases.map(\.summaryKey.rawValue), HealthMilestoneKey.allCases.map { "milestones.summary.\($0.rawValue)" })
        XCTAssertEqual(ReactionKey.allCases.map(\.nameKey.rawValue), ReactionKey.allCases.map { "feed.reaction.\($0.rawValue)" })
        XCTAssertEqual(ReactionKey.allCases.map(\.reactedKey.rawValue), ReactionKey.allCases.map { "feed.reacted.\($0.rawValue)" })
        XCTAssertEqual(MilestoneSharing.allCases.map(\.labelKey.rawValue), MilestoneSharing.allCases.map { "settings.privacy.\($0.rawValue)" })
        XCTAssertEqual(MilestoneSharing.allCases.map(\.hintKey.rawValue), MilestoneSharing.allCases.map { "settings.privacy.\($0.rawValue)Hint" })
        XCTAssertEqual(NotificationKind.allCases.map(\.labelKey.rawValue), NotificationKind.allCases.map { "settings.notifications.\($0.rawValue)" })
    }

    func test_FR_I18N_01_a_moment_is_said_in_the_accounts_zone_and_language() {
        XCTAssertEqual(LocalDate.dayMonthAndYear(at: "2026-11-30T23:30:00Z", timeZone: "Europe/Vienna", language: .en), "1 December 2026")
        XCTAssertEqual(LocalDate.dayMonthAndYear(at: "2026-11-30T23:30:00Z", timeZone: "America/New_York", language: .de), "30. November 2026")
        XCTAssertEqual(LocalDate.dateAndTime(at: "2026-12-01T07:00:00Z", timeZone: "Europe/Vienna", language: .en)?.date, "1 December 2026")
        XCTAssertEqual(LocalDate.dateAndTime(at: "2026-12-01T07:00:00Z", timeZone: "Europe/Vienna", language: .de)?.time, "08:00")
        XCTAssertEqual(LocalDate.dateAndTime(at: "2026-12-01T07:00:00Z", timeZone: "Nowhere/Unknown", language: .en)?.time, "07:00")
        XCTAssertNil(LocalDate.dayMonthAndYear(at: "yesterday", timeZone: "Europe/Vienna", language: .en))
    }
}
