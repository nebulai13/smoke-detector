import XCTest

/// `performAccessibilityAudit()` on every screen (NFR-09). Every issue of a screen is listed, not only the first.
final class AccessibilityUITests: UITestCase {
    func test_NFR_09_the_screens_before_the_login_pass_the_audit() throws {
        launch()
        try see(app.navigationBars["Log in"])
        try audit("login")
        app.buttons["Forgot your password?"].tap()
        try see(app.navigationBars["Reset your password"])
        try audit("forgot")
        try tap(app.buttons["Back to the login"])
        try tap(app.buttons["Create an account"])
        try see(app.textFields["Your name for friends"])
        try audit("register", pages: 2)
    }

    func test_NFR_09_the_onboarding_passes_the_audit() throws {
        launch()
        try logIn(try account("auditnew"))
        try see(app.navigationBars["Your plan"])
        try audit("onboarding", pages: 2)
    }

    func test_NFR_09_the_screens_of_the_main_menu_pass_the_audit() async throws {
        let friend = try await Person(account("auditb"))
        let mine = try await Person(account("audita"))
        try await friend.befriend(mine)
        try await friend.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
        _ = try start("audita")
        try see(text("0 of "))
        try audit("today", pages: 2)
        for tab in ["Friends", "Duels", "Leagues", "More"] {
            try openTab(tab)
            try see(app.navigationBars[tab])
            sleep(1)
            try audit(tab, pages: ["Friends", "Duels"].contains(tab) ? 2 : 1)
        }
        for (page, pages) in [("Feed", 1), ("Progress", 4), ("Settings", 6)] {
            try openMore(page)
            sleep(1)
            try audit(page, pages: pages)
        }
    }

    /// The text follows the size the person chose: at the largest one every text and button of the app's pages, to their
    /// end, is clearly taller. (The audit cannot say so: see `audit`.)
    func test_NFR_09_the_text_grows_with_the_chosen_text_size() throws {
        let account = try account("audita")
        func heights() throws -> [String: [String: CGFloat]] {
            var found: [String: [String: CGFloat]] = [:]
            launch()
            try see(app.navigationBars["Log in"])
            found["Log in"] = try heightsOnThePage()
            app.swipeDown(velocity: .fast)
            try logIn(account)
            try see(text("0 of "))
            found["Today"] = try heightsOnThePage()
            for tab in ["Friends", "Duels", "Leagues", "More"] {
                try openTab(tab)
                try see(app.navigationBars[tab])
                sleep(1)
                found[tab] = try heightsOnThePage()
            }
            for page in ["Progress", "Settings"] {
                try openMore(page)
                sleep(1)
                found[page] = try heightsOnThePage()
            }
            return found
        }
        let normal = try heights()
        largestText = true
        let largest = try heights()
        for (screen, texts) in normal {
            XCTAssertGreaterThan(texts.count, 2, "\(screen): too little to compare")
            for (label, height) in texts {
                guard let grown = largest[screen]?[label] else {
                    XCTFail("\(screen): not found at the largest size: \(label)")
                    continue
                }
                XCTAssertGreaterThan(grown, height * 1.4, "\(screen): \(label)")
            }
        }
    }

    /// The height of each text and button of the form on the screen, by its words, from here to the end of the page.
    private func heightsOnThePage() throws -> [String: CGFloat] {
        var heights: [String: CGFloat] = [:]
        var places: [String: CGFloat] = [:]
        func collect(_ element: any XCUIElementSnapshot) {
            if [.staticText, .button].contains(element.elementType), !element.label.isEmpty, element.frame.height > 0 {
                heights[element.label] = max(heights[element.label] ?? 0, element.frame.height)
                places[element.label] = element.frame.minY
            }
            element.children.forEach(collect)
        }
        for _ in 0..<40 {
            let before = places
            places = [:]
            try collect(app.collectionViews.firstMatch.snapshot())
            if places == before {
                return heights
            }
            app.swipeUp(velocity: .slow)
        }
        XCTFail("the page has no end")
        return heights
    }

    /// Audits what is on the screen, then the rest of a long page, `pages` screens in all. Everything the audit says is
    /// printed (`AUDIT|…`), also what is let through, because it is no fault of the app:
    /// - contrast "nearly passed": measured in pixels, near the limit. `ColourTests` works the colours out exactly.
    /// - contrast of what lies under the translucent bars, beyond the edge of a row that scrolls sideways, or names no
    ///   element: not measured on its own background.
    /// - Dynamic Type "partially unsupported": the system's own rows. The test above measures that the text grows.
    ///
    /// After scrolling the audit's text sizes and contrast are not asked for: it changes the text size itself, the page
    /// moves under it, and it calls rows unsupported or clipped that are not (the same header passes on one page and
    /// fails on the next; seen with Xcode 27.3). The text size is measured above, the colours by `ColourTests`, and
    /// whether something is cut off is looked at in the pictures (`ScreenshotUITests`).
    private func audit(_ screen: String, pages: Int = 1) throws {
        let height = app.frame.height
        let width = app.frame.width
        let bar = app.tabBars.firstMatch.exists ? app.tabBars.firstMatch.frame.minY : height
        for page in 1...pages {
            let types: XCUIAccessibilityAuditType = page == 1 ? .all : [.elementDetection, .hitRegion, .sufficientElementDescription, .trait]
            try app.performAccessibilityAudit(for: types) { issue in
                let frame = issue.element?.frame
                print("AUDIT|\(screen) \(page)|\(issue.auditType.rawValue)|\(issue.compactDescription)|\(issue.element?.label.prefix(60) ?? "-")|\(frame?.debugDescription ?? "-")")
                switch issue.auditType {
                case .contrast:
                    let notOnItsGround = frame.map { $0.maxY > bar - 20 || $0.minY < 110 || $0.maxX > width } ?? true
                    return notOnItsGround || issue.compactDescription.contains("nearly passed")
                case .dynamicType:
                    return issue.compactDescription.contains("partially unsupported")
                default:
                    return false
                }
            }
            if page < pages {
                app.swipeUp(velocity: .slow)
                sleep(1)
            }
        }
    }
}
