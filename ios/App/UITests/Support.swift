import XCTest

// What the UI tests share: the real app in the simulator against the local development server (`make serve`), started
// by `ios/tools/ui_tests.sh`, which makes the accounts (`dev_accounts.py`) and hands them over in a file. Every test
// takes an account of its own, so no test depends on another or on their order. Words are the catalog's, written out:
// the tests see what a user sees.

struct Account: Decodable {
    var email: String
    var password: String
    var displayName: String
    var userId: String
}

@MainActor
class UITestCase: XCTestCase {
    let app = XCUIApplication()

    private static let environment = ProcessInfo.processInfo.environment
    static let api = environment["SD_API"] ?? "http://localhost:8080/api/v1"
    static let mails = environment["SD_MAILS"] ?? "http://localhost:8025/api/v1"
    static let shots = environment["SD_SHOTS"].flatMap { $0.isEmpty ? nil : $0 }

    override func setUp() async throws {
        continueAfterFailure = false
    }

    override func tearDown() async throws {
        app.terminate()
    }

    /// The account `name` of `dev_accounts.py`.
    func account(_ name: String) throws -> Account {
        let path = try XCTUnwrap(Self.environment["SD_ACCOUNTS"], "run the UI tests with ios/tools/ui_tests.sh")
        let all = try JSONDecoder().decode([String: Account].self, from: Data(contentsOf: URL(fileURLWithPath: path)))
        return try XCTUnwrap(all[name], "no account \(name): add it in ios/tools/ui_tests.sh")
    }

    /// Starts the app. `fresh`: as after an install. The install marker reads as missing (the argument domain of
    /// `UserDefaults`), so the app itself removes the Keychain item of the test before; no test hook in the app.
    func launch(fresh: Bool = true, language: String = "en", locale: String = "en_US") {
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", locale]
        if fresh {
            app.launchArguments += ["-smoke-detector.installed", "NO"]
        }
        app.launch()
    }

    func logIn(_ account: Account, words: (email: String, password: String, submit: String) = ("E-mail address", "Password", "Log in")) {
        type(account.email, into: app.textFields[words.email])
        type(account.password, into: app.secureTextFields[words.password])
        tap(app.buttons[words.submit])
        dismissSavePassword()
    }

    /// Starts fresh and signs in: the dashboard of an account with a plan.
    func start(_ name: String) throws -> Account {
        let account = try account(name)
        launch()
        logIn(account)
        see(app.tabBars.buttons["Today"])
        return account
    }

    /// iOS may offer to save the password after a login.
    func dismissSavePassword() {
        for owner in [app, XCUIApplication(bundleIdentifier: "com.apple.springboard")] {
            let notNow = owner.buttons["Not Now"]
            if notNow.waitForExistence(timeout: 1.5) {
                notNow.tap()
                return
            }
        }
    }

    // MARK: - Finding and touching

    /// The element is there (waits for it, then scrolls the list down and up again).
    @discardableResult
    func see(_ element: XCUIElement, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        if element.waitForExistence(timeout: timeout) {
            return element
        }
        scroll(to: element) { $0.exists }
        XCTAssertTrue(element.exists, "not on the screen: \(element)", file: file, line: line)
        return element
    }

    /// A text that starts with, or is, these words.
    func text(_ words: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", words)).firstMatch
    }

    func tap(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        if !(element.waitForExistence(timeout: 3) && element.isHittable && !coveredByABar(element)) {
            scroll(to: element) { $0.exists && $0.isHittable && !self.coveredByABar($0) }
        }
        XCTAssertTrue(element.exists, "nothing to tap: \(element)", file: file, line: line)
        element.tap()
    }

    func type(_ words: String, into field: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        tap(field, file: file, line: line)
        field.typeText(words)
    }

    /// A switch of SwiftUI: its row is the element, the switch itself is at its trailing end.
    func flip(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        if !(element.waitForExistence(timeout: 3) && element.isHittable && !coveredByABar(element)) {
            scroll(to: element) { $0.exists && $0.isHittable && !self.coveredByABar($0) }
        }
        XCTAssertTrue(element.exists, "no switch: \(element)", file: file, line: line)
        let before = element.value as? String
        let inner = element.switches.firstMatch
        (inner.exists ? inner : element).tap()
        if element.value as? String == before {
            element.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
        }
        XCTAssertNotEqual(element.value as? String, before, "the switch did not move: \(element)", file: file, line: line)
    }

    private func coveredByABar(_ element: XCUIElement) -> Bool {
        let frame = element.frame
        let bar = app.tabBars.firstMatch
        if bar.exists, frame.midY > bar.frame.minY - 8 {
            return !bar.frame.contains(CGPoint(x: frame.midX, y: frame.midY)) || !bar.buttons[element.label].exists
        }
        let keyboard = app.keyboards.firstMatch
        return keyboard.exists && frame.midY > keyboard.frame.minY - 50 && !keyboard.frame.contains(frame)
    }

    private func scroll(to element: XCUIElement, until done: (XCUIElement) -> Bool) {
        for direction in [true, false] {
            for _ in 0..<14 {
                if done(element) {
                    return
                }
                let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: direction ? 0.5 : 0.3))
                let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: direction ? 0.22 : 0.58))
                from.press(forDuration: 0.02, thenDragTo: to, withVelocity: .default, thenHoldForDuration: 0.05)
            }
        }
    }

    func openTab(_ name: String) {
        let tab = app.tabBars.buttons[name]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    /// A page behind "More", by its title there.
    func openMore(_ page: String) {
        openTab("More")
        tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", page)).firstMatch)
        see(app.navigationBars[page])
    }

    func gone(_ element: XCUIElement, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForNonExistence(timeout: timeout), "still there: \(element)", file: file, line: line)
    }

    /// A picture of the screen into `SD_SHOTS` (local only), when asked for.
    func shot(_ name: String) throws {
        guard let folder = Self.shots else {
            return
        }
        try XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent("\(name).png"))
    }
}

/// Another person, who uses the server without the app.
struct Person {
    let account: Account
    private let token: String

    struct Refused: Error, CustomStringConvertible {
        var description: String
    }

    init(_ account: Account) async throws {
        self.account = account
        let answer = try await Self.ask("POST", "/auth/login", ["email": account.email, "password": account.password, "refreshIn": "body"], token: nil)
        token = answer["accessToken"] as? String ?? ""
    }

    @discardableResult
    func ask(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws -> [String: Any] {
        try await Self.ask(method, path, body, token: token)
    }

    func inviteCode() async throws -> String {
        try await ask("GET", "/me/invite")["code"] as? String ?? ""
    }

    /// Asks `other` to be friends and lets them accept.
    func befriend(_ other: Person) async throws {
        try await ask("POST", "/friends/requests", ["code": other.inviteCode()])
        try await other.ask("POST", "/friends/requests/accept", ["userId": account.userId])
    }

    private static func ask(_ method: String, _ path: String, _ body: [String: Any]?, token: String?) async throws -> [String: Any] {
        let base = ProcessInfo.processInfo.environment["SD_API"] ?? "http://localhost:8080/api/v1"
        var request = URLRequest(url: URL(string: base + path)!)
        request.httpMethod = method
        if let body {
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        if let token {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            throw Refused(description: "\(method) \(path): \(status) \(String(decoding: data, as: UTF8.self))")
        }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
    }
}

/// The mail catcher.
enum Mails {
    /// The token of the newest mail to `address` (waits for `ui_tests.sh`, which sends the waiting mails).
    static func token(for address: String) async throws -> String {
        let base = ProcessInfo.processInfo.environment["SD_MAILS"] ?? "http://localhost:8025/api/v1"
        for _ in 0..<40 {
            let list = try await get("\(base)/messages?limit=200")["messages"] as? [[String: Any]] ?? []
            let mine = list.first { mail in
                (mail["To"] as? [[String: Any]])?.first?["Address"] as? String == address
            }
            if let id = mine?["ID"] as? String, let text = try await get("\(base)/message/\(id)")["Text"] as? String,
               let found = text.range(of: "token=[A-Za-z0-9_.~-]+", options: .regularExpression) {
                return String(text[found].dropFirst("token=".count))
            }
            try await Task.sleep(for: .seconds(1))
        }
        throw Person.Refused(description: "no mail to the new account in the mail catcher")
    }

    private static func get(_ url: String) async throws -> [String: Any] {
        let (data, _) = try await URLSession.shared.data(from: URL(string: url)!)
        return try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
    }
}
