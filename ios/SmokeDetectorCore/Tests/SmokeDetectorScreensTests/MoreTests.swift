import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The main menu with "More" (HLD §6.2 "The main menu"), ported from `web/src/app/more.test.tsx`, one test per web test
// in the same order (each case of the `it.each` a test of its own).
//
// Adapted: links and `aria-current` are `Route.mainMenu`, `MoreModel.entries` and `menuEntry`; the back button is
// `Route.parent`. Dropped: the two cases "an address with a slash at its end is the same page" (`/feed/`, `/more/`):
// the app has no addresses.

final class MoreTests: XCTestCase {
    @MainActor
    private func signedIn(_ language: Language = .en) async -> AppModel {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member(locale: language.rawValue))
        let app = phone.app(language: language)
        await app.start()
        return app
    }

    @MainActor
    func test_the_menu_has_five_entries_in_this_order() async throws {
        let app = await signedIn()
        XCTAssertEqual(app.route, .home)

        XCTAssertEqual(try words(Route.mainMenu.compactMap(\.menuLabel)), ["Today", "Friends", "Duels", "Leagues", "More"])
    }

    @MainActor
    func test_more_is_a_page_that_leads_to_the_feed_the_progress_and_the_settings_each_with_a_word_on_what_is_there() async throws {
        let app = await signedIn()

        app.show(.more)

        XCTAssertEqual(app.route, .more)
        XCTAssertEqual(app.route.menuEntry, .more)
        XCTAssertEqual(try words([.moreTitle]), ["More"])
        XCTAssertEqual(MoreModel.entries.map(\.route), [.feed, .progress, .settings])
        XCTAssertEqual(try words(MoreModel.entries.map(\.title)), ["Feed", "Progress", "Settings"])
        XCTAssertEqual(try words(MoreModel.entries.map(\.line)), [
            "What you and your friends reached.",
            "Your badges and health milestones.",
            "Your profile, what friends see, notifications and your data.",
        ])
    }

    @MainActor
    private func marksMore(_ route: Route, file: StaticString = #filePath, line: UInt = #line) async {
        let app = await signedIn()

        app.show(route)

        XCTAssertEqual(app.route, route, file: file, line: line)
        XCTAssertEqual(app.route.menuEntry, .more, file: file, line: line)
        XCTAssertEqual(Route.mainMenu.filter { $0 == app.route.menuEntry }, [.more], file: file, line: line)
    }

    @MainActor
    func test_on_the_feed_the_menu_marks_more_and_nothing_else() async {
        await marksMore(.feed)
    }

    @MainActor
    func test_on_the_progress_the_menu_marks_more_and_nothing_else() async {
        await marksMore(.progress)
    }

    @MainActor
    func test_on_the_settings_the_menu_marks_more_and_nothing_else() async {
        await marksMore(.settings)
    }

    @MainActor
    func test_on_the_dashboard_the_menu_marks_today_and_not_more() async {
        let app = await signedIn()

        XCTAssertEqual(app.route.menuEntry, .home)
        XCTAssertNotEqual(app.route.menuEntry, .more)
    }

    @MainActor
    func test_the_back_button_leads_from_a_page_behind_more_back_to_more() async {
        let app = await signedIn()
        app.show(.more)
        app.show(.feed)

        XCTAssertEqual(app.route.parent, .more)
        app.show(app.route.parent ?? .home)

        XCTAssertEqual(app.route, .more)
        XCTAssertEqual([Route.feed, .progress, .settings].map(\.parent), [.more, .more, .more])
        XCTAssertEqual(Route.mainMenu.map(\.parent), [nil, nil, nil, nil, nil])
    }

    @MainActor
    func test_nobody_who_is_signed_out_sees_more() async {
        let app = Phone().app()
        await app.start()

        app.show(.more)

        XCTAssertEqual(app.route, .login)
    }

    @MainActor
    func test_FR_I18N_01_in_German() async throws {
        let app = await signedIn(.de)
        app.show(.more)

        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(try words([.moreTitle], "de"), ["Mehr"])
        XCTAssertEqual(try words(Route.mainMenu.compactMap(\.menuLabel), "de"), ["Heute", "Freunde", "Duelle", "Ligen", "Mehr"])
        XCTAssertEqual(try words(MoreModel.entries.map(\.title), "de"), ["Feed", "Fortschritt", "Einstellungen"])
    }
}
