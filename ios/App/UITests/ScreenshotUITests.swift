import XCTest

/// A picture of every screen, light and dark, English and German, into `SD_SHOTS` (`ui_tests.sh --shots <folder>`;
/// local only). Not a check by itself: a person, or an agent, looks at them. Without the folder it is skipped.
final class ScreenshotUITests: UITestCase {
    func test_FR_I18N_01_pictures_of_every_screen() async throws {
        try XCTSkipIf(Self.shots == nil, "no folder for the pictures")
        for (language, name, friend) in [("en", "shota", "shotb"), ("de", "deshota", "deshotb")] {
            let other = try await Person(account(friend))
            let mine = try await Person(account(name))
            try await other.befriend(mine)
            try await other.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
            for appearance in [XCUIDevice.Appearance.light, .dark] {
                XCUIDevice.shared.appearance = appearance
                try pictures(language, "\(language)-\(appearance == .dark ? "dark" : "light")", account(name), newcomer: account("\(name)new"))
            }
        }
        XCUIDevice.shared.appearance = .light
    }

    private func pictures(_ language: String, _ prefix: String, _ account: Account, newcomer: Account) throws {
        let german = language == "de"
        let words = german ? ("E-Mail-Adresse", "Passwort", "Anmelden") : ("E-mail address", "Password", "Log in")
        func open() { launch(language: language, locale: german ? "de_AT" : "en_US") }
        open()
        try see(app.navigationBars[words.2])
        try shot("\(prefix)-01-login")
        app.buttons.element(boundBy: app.buttons.count - 1).tap()
        try see(app.secureTextFields.firstMatch)
        try shots("\(prefix)-02-register", pages: 2)
        open()
        try logIn(newcomer, words: words)
        try see(app.textFields.firstMatch)
        try gone(app.secureTextFields.firstMatch)
        try shots("\(prefix)-03-onboarding", pages: 2)
        open()
        try logIn(account, words: words)
        try see(app.tabBars.firstMatch)
        sleep(2)
        try shots("\(prefix)-04-today", pages: 2)
        for (index, name) in ["05-friends", "06-duels", "07-leagues", "08-more"].enumerated() {
            app.tabBars.buttons.element(boundBy: index + 1).tap()
            sleep(2)
            try shots("\(prefix)-\(name)", pages: index < 2 ? 2 : 1)
        }
        for (page, name, pages) in [(german ? "Feed" : "Feed", "09-feed", 1), (german ? "Fortschritt" : "Progress", "10-progress", 4), (german ? "Einstellungen" : "Settings", "11-settings", 6)] {
            app.tabBars.buttons.element(boundBy: 4).tap()
            try tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", page)).firstMatch)
            sleep(2)
            try shots("\(prefix)-\(name)", pages: pages)
            let back = app.navigationBars.buttons.firstMatch
            if back.exists {
                back.tap()
            }
        }
    }

    private func shots(_ name: String, pages: Int) throws {
        for page in 1...pages {
            try shot(pages == 1 ? name : "\(name)-\(page)")
            if page < pages {
                app.swipeUp(velocity: .slow)
            }
        }
    }
}
