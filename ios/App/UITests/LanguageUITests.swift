import XCTest

final class LanguageUITests: UITestCase {
    func test_FR_I18N_01_german_from_the_login_to_the_settings() throws {
        let account = try account("deutsch")
        launch(language: "de", locale: "de_AT")
        try see(app.navigationBars["Anmelden"])
        try logIn(account, words: ("E-Mail-Adresse", "Passwort", "Anmelden"))
        try see(app.tabBars.buttons["Heute"])
        try see(text("0 von "))
        for tab in ["Freunde", "Duelle", "Ligen", "Mehr"] {
            try openTab(tab)
            try see(app.navigationBars[tab])
            assertNoEnglishAndNoKeys(tab)
        }
    }

    /// The plural forms as the system chooses them: one day, no days.
    func test_FR_I18N_01_german_counts_one_day_in_the_singular() throws {
        let account = try account("deplural")
        launch(language: "de", locale: "de_AT")
        try logIn(account, words: ("E-Mail-Adresse", "Passwort", "Anmelden"))
        try see(app.staticTexts.matching(NSPredicate(format: "label ENDSWITH '0 Tage'")).firstMatch)
        try tap(app.buttons["Fertig für heute"])
        try see(app.staticTexts.matching(NSPredicate(format: "label == '1 Tag' OR label ENDSWITH ', 1 Tag'")).firstMatch)
    }

    /// The device speaks German, the account English: after the login the account's language counts.
    func test_FR_I18N_02_the_accounts_language_counts_after_the_login() throws {
        let account = try account("english")
        launch(language: "de", locale: "de_AT")
        try logIn(account, words: ("E-Mail-Adresse", "Passwort", "Anmelden"))
        try see(app.tabBars.buttons["Today"])
    }

    private func assertNoEnglishAndNoKeys(_ screen: String) {
        for element in app.staticTexts.allElementsBoundByIndex {
            let label = element.label
            XCTAssertNil(label.range(of: "^[a-z]+(\\.[A-Za-z_]+)+$", options: .regularExpression), "a key instead of words on \(screen): \(label)")
            XCTAssertFalse(label.contains("%lld") || label.contains("%@") || label.contains("%%"), "a placeholder on \(screen): \(label)")
            XCTAssertNil(label.range(of: "\\b(your|you|the|friends)\\b", options: [.regularExpression, .caseInsensitive]), "English on \(screen): \(label)")
        }
    }
}
