import XCTest

/// A picture of every screen, light and dark, English and German, into `SD_SHOTS` (`ui_tests.sh --shots <folder>`;
/// local only). Not a check by itself: a person, or an agent, looks at them. Without the folder it is skipped.
final class ScreenshotUITests: UITestCase {
    /// What the simulator was told to draw; every picture is checked against it.
    private var dark = false

    func test_FR_I18N_01_pictures_of_every_screen() async throws {
        try XCTSkipIf(Self.shots == nil, "no folder for the pictures")
        for (language, name, friend) in [("en", "shota", "shotb"), ("de", "deshota", "deshotb")] {
            let other = try await Person(account(friend))
            let mine = try await Person(account(name))
            try await other.befriend(mine)
            try await other.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
            for wanted in [false, true] {
                dark = wanted
                try Host.appearance(dark: dark)
                try pictures(language, "\(language)-\(dark ? "dark" : "light")", account(name), newcomer: account("\(name)new"))
            }
        }
    }

    /// Also after a failure: the tests that follow run in light mode.
    override func tearDown() async throws {
        try? Host.appearance(dark: false)
        try await super.tearDown()
    }

    func test_NFR_09_pictures_at_the_largest_text_size() async throws {
        try XCTSkipIf(Self.shots == nil, "no folder for the pictures")
        let other = try await Person(account("bigb"))
        let mine = try await Person(account("biga"))
        try await other.befriend(mine)
        try await other.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
        largestText = true
        try Host.appearance(dark: false)
        try pictures("en", "big", account("biga"), newcomer: account("biganew"))
    }

    private func pictures(_ language: String, _ prefix: String, _ account: Account, newcomer: Account) throws {
        let german = language == "de"
        let words = german ? ("E-Mail-Adresse", "Passwort", "Anmelden") : ("E-mail address", "Password", "Log in")
        func open() { launch(language: language, locale: german ? "de_AT" : "en_US") }
        open()
        try see(app.navigationBars[words.2])
        try shot("\(prefix)-01-login", dark: dark)
        try tap(app.buttons[german ? "Konto anlegen" : "Create an account"])
        try see(app.secureTextFields.firstMatch)
        try shots("\(prefix)-02-register", pages: 2)
        open()
        try logIn(newcomer, words: words)
        try see(app.navigationBars[german ? "Dein Plan" : "Your plan"])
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

    private func shots(_ name: String, pages asked: Int) throws {
        let pages = largestText ? asked * 3 : asked
        for page in 1...pages {
            try shot(pages == 1 ? name : "\(name)-\(page)", dark: dark)
            if page < pages {
                app.swipeUp(velocity: .slow)
            }
        }
    }
}
