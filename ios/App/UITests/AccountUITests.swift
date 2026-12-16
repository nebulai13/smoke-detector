import XCTest

final class AccountUITests: UITestCase {
    func test_FR_ACC_02_registering_needs_all_three_consents_and_the_confirmed_account_can_log_in() async throws {
        let address = "ios-new.\(Int(Date().timeIntervalSince1970))@example.org"
        let password = UUID().uuidString
        launch()
        try tap(app.buttons["Create an account"])
        try see(app.textFields["Your name for friends"])

        let consents = app.switches
        let labels = ["I am 18 or older.", "I explicitly agree", "I have read the privacy policy"]
        try type("Nora", into: app.textFields["Your name for friends"])
        try type(address, into: app.textFields["E-mail address"])
        try tap(app.secureTextFields["Password"])
        closeStrongPassword()
        app.secureTextFields["Password"].typeText(password)
        let switches = labels.map { label in
            consents.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
        }
        for element in switches {
            try see(element)
            XCTAssertEqual(element.value as? String, "0", "a consent was given beforehand: \(element)")
        }
        try flip(switches[0])
        try flip(switches[1])
        try tap(app.buttons["Create my account"])
        try see(text("Without this the app cannot be used."))

        try flip(switches[2])
        try tap(app.buttons["Create my account"])
        dismissSavePassword()
        try see(text("Look into your inbox"))
        try see(text("A mail to \(address)"))

        // The mail's link opens the web page, which is not running here: confirmed through the API.
        let token = try await Mails.token(for: address)
        try await confirm(token: token, password: password)
        try tap(app.buttons["Log in"])
        try logIn(Account(email: address, password: password, displayName: "Nora", userId: ""))
        try see(app.navigationBars["Your plan"])
    }

    private func confirm(token: String, password: String) async throws {
        var request = URLRequest(url: URL(string: Self.api + "/auth/verify-email")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: ["token": token, "password": password, "refreshIn": "body"])
        let (_, response) = try await URLSession.shared.data(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
    }

    func test_FR_ACC_03_a_wrong_password_is_said_and_keeps_the_address() throws {
        var account = try account("wrongpw")
        account.password = "not-the-password"
        launch()
        try logIn(account)
        try see(app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'password'")).firstMatch)
        XCTAssertEqual(app.textFields["E-mail address"].value as? String, account.email)
        XCTAssertFalse(app.tabBars.firstMatch.exists)
    }

    func test_FR_ACC_04_asking_for_a_new_password_says_the_mail_is_on_its_way() throws {
        launch()
        try tap(app.buttons["Forgot your password?"])
        try type("ios-nobody@example.org", into: app.textFields["E-mail address"])
        try tap(app.buttons["Send the link"])
        try see(text("If this address has an account"))
        try tap(app.buttons["Nothing arrived?"])
        try see(app.buttons["Ask again"])
        try tap(app.buttons["Back to the login"])
        try see(app.navigationBars["Log in"])
    }

    func test_FR_PLAN_01_the_onboarding_shows_the_disclaimer_checks_the_number_and_opens_the_dashboard() throws {
        let account = try account("newcomer")
        launch()
        try logIn(account)
        try see(app.navigationBars["Your plan"])
        let baseline = app.textFields["How many do you smoke on a normal day?"]
        try type("0", into: baseline)
        XCTAssertTrue(app.buttons["Done"].waitForExistence(timeout: 3), "no Done above the number pad")
        app.buttons["Done"].tap()
        try gone(app.keyboards.firstMatch)
        try see(text("Smoke Detector helps you smoke less. It is not a medical device"))
        try tap(app.buttons["Start"])
        try see(text("Please fill in a number."))

        try type("6", into: app.textFields["How many a day do you want to get to?"])
        app.buttons["Done"].tap()
        try tap(app.buttons["Start"])
        try see(text("A whole number from 1 to 80."))

        try tap(baseline)
        baseline.typeText(XCUIKeyboardKey.delete.rawValue + "12")
        app.buttons["Done"].tap()
        try tap(app.buttons["Start"])
        try see(app.tabBars.buttons["Today"])
        try see(text("0 of "))
    }

    func test_FR_ACC_05_a_session_survives_a_restart_and_a_logout_ends_it() throws {
        _ = try start("restarts")
        app.terminate()
        launch(fresh: false)
        try see(app.tabBars.buttons["Today"])
        XCTAssertFalse(app.navigationBars["Log in"].exists)

        try openTab("More")
        try tap(app.buttons["Log out"])
        try see(app.navigationBars["Log in"])
        app.terminate()
        launch(fresh: false)
        try see(app.navigationBars["Log in"])
    }

    func test_FR_ACC_05_after_a_reinstall_nobody_is_signed_in() throws {
        _ = try start("reinstall")
        app.terminate()
        launch(fresh: true)
        try see(app.navigationBars["Log in"])
    }

    func test_FR_ACC_07_deleting_the_account_asks_for_the_password_and_says_so_once() throws {
        let account = try start("leaver")
        try openMore("Settings")
        let submit = app.buttons["Delete my account"]
        try tap(submit)
        try see(text("Enter your password."))

        try type("not-the-password", into: app.secureTextFields["Your password"])
        app.typeText("\n")
        try flip(app.switches.matching(NSPredicate(format: "label BEGINSWITH 'I understand that my account'")).firstMatch)
        try tap(submit)
        try see(text("That is not your password. Nothing was deleted."))

        try type(account.password, into: app.secureTextFields["Your password"])
        app.typeText("\n")
        try tap(submit)
        try see(app.navigationBars["Log in"])
        try see(text("Your account and everything stored about you is deleted."))

        app.terminate()
        launch(fresh: false)
        try see(app.navigationBars["Log in"])
        XCTAssertFalse(text("Your account and everything stored").exists)
        try logIn(account)
        try see(app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'password'")).firstMatch)
        XCTAssertFalse(app.tabBars.firstMatch.exists)
    }
}
