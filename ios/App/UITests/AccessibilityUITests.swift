import XCTest

/// `performAccessibilityAudit()` on every screen (NFR-09). Every issue of a screen is listed, not only the first.
final class AccessibilityUITests: UITestCase {
    func test_NFR_09_the_screens_before_the_login_pass_the_audit() throws {
        continueAfterFailure = true
        launch()
        see(app.navigationBars["Log in"])
        try audit("login")
        app.buttons["Forgot your password?"].tap()
        see(app.navigationBars["Reset your password"])
        try audit("forgot")
        tap(app.buttons["Back to the login"])
        tap(app.buttons["Create an account"])
        see(app.textFields["Your name for friends"])
        try audit("register")
    }

    func test_NFR_09_the_onboarding_passes_the_audit() throws {
        continueAfterFailure = true
        launch()
        logIn(try account("auditnew"))
        see(app.navigationBars["Your plan"])
        try audit("onboarding")
    }

    func test_NFR_09_the_screens_of_the_main_menu_pass_the_audit() async throws {
        let friend = try await Person(account("auditb"))
        let mine = try await Person(account("audita"))
        try await friend.befriend(mine)
        try await friend.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
        _ = try start("audita")
        continueAfterFailure = true
        see(text("0 of "))
        try audit("today")
        for tab in ["Friends", "Duels", "Leagues", "More"] {
            openTab(tab)
            see(app.navigationBars[tab])
            sleep(1)
            try audit(tab)
        }
        for page in ["Feed", "Progress", "Settings"] {
            openMore(page)
            sleep(1)
            try audit(page)
        }
    }

    private func audit(_ screen: String) throws {
        try app.performAccessibilityAudit { issue in
            XCTContext.runActivity(named: "audit \(screen)") { _ in
                print("AUDIT|\(screen)|\(issue.auditType.rawValue)|\(issue.compactDescription)|\(issue.element?.label.prefix(60) ?? "-")|\(issue.element?.frame.debugDescription ?? "-")")
            }
            return false
        }
    }
}
