import XCTest

final class AccountUITests: UITestCase {
    func test_FR_ACC_02_registering_needs_all_three_consents_and_the_confirmed_account_can_log_in() async throws {
        let address = "new.\(Int(Date().timeIntervalSince1970))@example.org"
        let password = UUID().uuidString
        launch()
        tap(app.buttons["Create an account"])
        see(app.textFields["Your name for friends"])

        let consents = app.switches
        let labels = ["I am 18 or older.", "I explicitly agree", "I have read the privacy policy"]
        type("Nora", into: app.textFields["Your name for friends"])
        type(address, into: app.textFields["E-mail address"])
        type(password, into: app.secureTextFields["Password"])
        let switches = labels.map { label in
            consents.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
        }
        for element in switches {
            see(element)
            XCTAssertEqual(element.value as? String, "0", "a consent was given beforehand: \(element)")
        }
        flip(switches[0])
        flip(switches[1])
        tap(app.buttons["Create my account"])
        see(text("Without this the app cannot be used."))

        flip(switches[2])
        tap(app.buttons["Create my account"])
        see(text("Look into your inbox"))
        see(text("A mail to \(address)"))

        // The mail's link opens the web page, which is not running here: confirmed through the API.
        let token = try await Mails.token(for: address)
        try await confirm(token: token, password: password)
        tap(app.buttons["Log in"])
        logIn(Account(email: address, password: password, displayName: "Nora", userId: ""))
        see(app.navigationBars["Your plan"])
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
        logIn(account)
        see(app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'password'")).firstMatch)
        XCTAssertEqual(app.textFields["E-mail address"].value as? String, account.email)
        XCTAssertFalse(app.tabBars.firstMatch.exists)
    }

    func test_FR_ACC_04_asking_for_a_new_password_says_the_mail_is_on_its_way() throws {
        launch()
        tap(app.buttons["Forgot your password?"])
        type("nobody@example.org", into: app.textFields["E-mail address"])
        tap(app.buttons["Send the link"])
        see(text("If this address has an account"))
        tap(app.buttons["Nothing arrived?"])
        see(app.buttons["Ask again"])
        tap(app.buttons["Back to the login"])
        see(app.navigationBars["Log in"])
    }

    func test_FR_PLAN_01_the_onboarding_shows_the_disclaimer_checks_the_number_and_opens_the_dashboard() throws {
        let account = try account("newcomer")
        launch()
        logIn(account)
        see(app.navigationBars["Your plan"])
        let baseline = app.textFields["How many do you smoke on a normal day?"]
        type("0", into: baseline)
        XCTAssertTrue(app.buttons["Done"].waitForExistence(timeout: 3), "no Done above the number pad")
        app.buttons["Done"].tap()
        gone(app.keyboards.firstMatch)
        see(text("Smoke Detector helps you smoke less. It is not a medical device"))
        tap(app.buttons["Start"])
        see(text("A whole number from 1 to 80."))

        tap(baseline)
        baseline.typeText(XCUIKeyboardKey.delete.rawValue + "12")
        app.buttons["Done"].tap()
        type("6", into: app.textFields["How many a day do you want to get to?"])
        app.buttons["Done"].tap()
        tap(app.buttons["Start"])
        see(app.tabBars.buttons["Today"])
        see(text("0 of "))
    }

    func test_FR_ACC_05_a_session_survives_a_restart_and_a_logout_ends_it() throws {
        _ = try start("restarts")
        app.terminate()
        launch(fresh: false)
        see(app.tabBars.buttons["Today"])
        XCTAssertFalse(app.navigationBars["Log in"].exists)

        openTab("More")
        tap(app.buttons["Log out"])
        see(app.navigationBars["Log in"])
        app.terminate()
        launch(fresh: false)
        see(app.navigationBars["Log in"])
    }

    func test_FR_ACC_05_after_a_reinstall_nobody_is_signed_in() throws {
        _ = try start("reinstall")
        app.terminate()
        launch(fresh: true)
        see(app.navigationBars["Log in"])
    }

    func test_FR_ACC_07_deleting_the_account_asks_for_the_password_and_says_so_once() throws {
        let account = try start("leaver")
        openMore("Settings")
        let submit = app.buttons["Delete my account"]
        tap(submit)
        see(text("Enter your password."))

        type("not-the-password", into: app.secureTextFields["Your password"])
        app.typeText("\n")
        flip(app.switches.matching(NSPredicate(format: "label BEGINSWITH 'I understand that my account'")).firstMatch)
        tap(submit)
        see(text("That is not your password. Nothing was deleted."))

        type(account.password, into: app.secureTextFields["Your password"])
        app.typeText("\n")
        tap(submit)
        see(app.navigationBars["Log in"])
        see(text("Your account and everything stored about you is deleted."))

        app.terminate()
        launch(fresh: false)
        see(app.navigationBars["Log in"])
        XCTAssertFalse(text("Your account and everything stored").exists)
        logIn(account)
        see(app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'password'")).firstMatch)
        XCTAssertFalse(app.tabBars.firstMatch.exists)
    }
}
