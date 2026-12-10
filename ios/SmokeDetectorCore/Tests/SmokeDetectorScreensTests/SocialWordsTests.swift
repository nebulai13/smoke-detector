import Foundation
import SmokeDetectorScreens
import XCTest

// The words of slice 3 that the app says differently from the web (new tests, no web counterpart).
//
// - The sentences with a percentage ("You: 40 % less") are the web's words under keys of the app's own, with the
//   percent sign escaped (`%%`): a catalog entry is a format string, in which a bare `%` starts a placeholder.
// - The rank of an award is an ordinal (`OrdinalWords`, the web's `leagues.ordinal*` by the CLDR ordinal rules).
// - The dates of a period and of a moment (`LocalDate`), as the web's `dates.ts` says them.

final class SocialWordsTests: XCTestCase {
    func test_FR_I18N_01_the_sentences_with_a_percentage_are_the_webs_words_with_the_percent_sign_escaped() throws {
        let catalog = try Catalog.load()
        let web = ["en": try WebMessages.load("en"), "de": try WebMessages.load("de")]

        XCTAssertEqual(Set(TextKey.percentKeysOfTheWeb.keys), [.duelsYouLess, .duelsYouMore, .duelsTheyLess, .duelsTheyMore, .leaguesLess, .leaguesMore])
        for (key, webKey) in TextKey.percentKeysOfTheWeb {
            XCTAssertTrue(TextKey.appOnly.contains(key), "\(key.rawValue) is no key of the app's own")
            for language in ["en", "de"] {
                let theirs = try XCTUnwrap(web[language]?[webKey], "the web has no \(webKey)")
                XCTAssertTrue(theirs.contains("%"), "\(webKey) has no percent sign any more: take the web's key")
                let wanted = WebMessages.inCatalogForm(theirs.replacingOccurrences(of: "%", with: "%%"), placeholders: key.argumentKinds.map(\.placeholder))
                XCTAssertEqual(catalog.text(key.rawValue, language), wanted, "\(key.rawValue) \(language)")
            }
        }
        // No other word of the catalog has a bare percent sign.
        for (key, entry) in catalog.entries {
            for forms in entry.texts.values {
                for text in forms.values {
                    let rest = text.replacingOccurrences(of: "%%", with: "").replacingOccurrences(of: "%lld", with: "").replacingOccurrences(of: "%@", with: "")
                    XCTAssertFalse(rest.contains("%"), "\(key): \(text)")
                }
            }
        }
    }

    func test_FR_COMP_08_a_rank_is_an_ordinal_in_the_language_of_the_app() {
        let english = [1: "1st", 2: "2nd", 3: "3rd", 4: "4th", 11: "11th", 12: "12th", 13: "13th", 21: "21st", 22: "22nd", 23: "23rd", 101: "101st", 111: "111th"]
        for (rank, words) in english {
            XCTAssertEqual(OrdinalWords.format(rank, language: .en), words)
        }
        XCTAssertEqual(OrdinalWords.format(2, language: .de), "2.")
        XCTAssertEqual(OrdinalWords.format(11, language: .de), "11.")
    }

    func test_FR_COMP_06_the_dates_of_a_period_and_of_a_moment_as_the_web_says_them() {
        XCTAssertEqual(LocalDate.dayMonthAndYear("2026-11-22", language: .en), "22 November 2026")
        XCTAssertEqual(LocalDate.dayMonthAndYear("2026-11-22", language: .de), "22. November 2026")
        XCTAssertNil(LocalDate.dayMonthAndYear("22.11.2026", language: .en))

        let same = LocalDate.periodEnds(startsOn: "2026-11-16", endsOn: "2026-11-22", language: .en)
        XCTAssertEqual(same?.from, "16 November")
        XCTAssertEqual(same?.to, "22 November 2026")
        let crossing = LocalDate.periodEnds(startsOn: "2026-12-28", endsOn: "2027-01-03", language: .de)
        XCTAssertEqual(crossing?.from, "28. Dezember 2026")
        XCTAssertEqual(crossing?.to, "3. Januar 2027")

        // A moment in the account's zone, not the device's: 23:30 UTC is the next day in Vienna.
        XCTAssertEqual(LocalDate.dayAndMonth(at: "2026-12-03T23:30:00Z", timeZone: "Europe/Vienna", language: .en), "4 December")
        XCTAssertEqual(LocalDate.dayAndMonth(at: "2026-12-03T23:30:00Z", timeZone: "America/New_York", language: .en), "3 December")
        // A zone this device does not know: UTC.
        XCTAssertEqual(LocalDate.dayAndMonth(at: "2026-12-03T23:30:00Z", timeZone: "Mars/Olympus", language: .de), "3. Dezember")
    }

    func test_FR_COMP_06_the_key_of_the_period_before_is_worked_out_from_the_date_alone() {
        XCTAssertEqual(LeaguePeriod.before(.week, startsOn: "2026-11-16"), "2026-W46")
        XCTAssertEqual(LeaguePeriod.before(.week, startsOn: "2027-01-04"), "2026-W53")
        XCTAssertEqual(LeaguePeriod.before(.month, startsOn: "2026-01-01"), "2025-12")
        XCTAssertEqual(LeaguePeriod.before(.quarter, startsOn: "2026-01-01"), "2025-Q4")
        XCTAssertEqual(LeaguePeriod.before(.halfYear, startsOn: "2026-07-01"), "2026-H1")
        XCTAssertNil(LeaguePeriod.before(.week, startsOn: "soon"))
    }
}
