import XCTest

/// A tapped notification (FR-NOTIF-01): its `type` decides the screen, whatever the app was doing. The notification
/// is delivered by `simctl push`; that Apple's service delivers one is a check on a device.
final class NotificationUITests: UITestCase {
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    /// Found by hand: the tap crashed the app when it was not in front ("Call must be made on main thread").
    func test_FR_NOTIF_01_a_tap_opens_its_screen_with_the_app_in_front_behind_and_killed() throws {
        _ = try start("tapper")
        try openMore("Settings")
        try tap(app.buttons["Turn on notifications on this device"])
        let allow = springboard.buttons["Allow"]
        if allow.waitForExistence(timeout: 8) {
            allow.tap()
        }

        try openTab("Today")
        try tapNotification("duel_invitation")
        try see(app.navigationBars["Duels"])

        XCUIDevice.shared.press(.home)
        try tapNotification("league_overtaken")
        try see(app.navigationBars["Leagues"])

        app.terminate()
        try tapNotification("reaction")
        try see(app.navigationBars["Feed"], timeout: 20)

        app.terminate()
        try tapNotification(nil)
        try see(app.navigationBars["Today"], timeout: 20)
    }

    private func tapNotification(_ type: String?) throws {
        try Host.push(type: type)
        let banner = springboard.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'A test'")).firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 10), "no banner")
        // Where a banner is: its element says nothing about its place while it slides in.
        usleep(800_000)
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.105)).tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 15), "the app is not in front after the tap")
    }
}
