import XCTest

final class SettingsUITests: UITestCase {
    func test_FR_ACC_06_the_profile_saves_by_itself_and_german_switches_the_app_only_after_saving() throws {
        _ = try start("profiler")
        openMore("Settings")
        let name = app.textFields["Display name"]
        see(name)
        tap(name)
        name.typeText(" Two")
        choose("Language", "Deutsch")
        XCTAssertTrue(app.navigationBars["Settings"].exists, "the language changed before it was saved")
        tap(app.buttons["Save profile"])
        see(app.navigationBars["Einstellungen"])
        see(app.tabBars.buttons["Heute"])
    }

    func test_FR_PLAN_05_the_plan_is_changed_and_says_from_when_it_counts() throws {
        _ = try start("planner")
        openMore("Settings")
        see(text("Your limit today"))
        choose("How fast do you want to get there?", "Fast")
        tap(app.buttons["Save the plan"])
        see(text("Plan saved. Nothing you reached is reset."))
    }

    func test_NFR_07_what_friends_see_is_chosen_and_saved() throws {
        _ = try start("private")
        openMore("Settings")
        let none = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'None'")).firstMatch
        tap(none)
        XCTAssertTrue(none.isSelected)
        flip(app.switches["Show my achievements in my friends’ feed"])
        tap(app.buttons["Save"].firstMatch)
        see(text("Saved. It counts from now on."))
    }

    func test_FR_NOTIF_02_the_notification_kinds_and_times_are_saved() throws {
        _ = try start("notifier")
        openMore("Settings")
        flip(app.switches["Nudges from friends"])
        choose("Reminder time", "20:15")
        tap(app.buttons.matching(identifier: "Save").element(boundBy: app.buttons.matching(identifier: "Save").count - 1))
        see(app.staticTexts["Saved."])
    }

    func test_FR_ACC_08_the_export_goes_to_the_share_sheet() throws {
        _ = try start("exporter")
        openMore("Settings")
        tap(app.buttons["Download my data"])
        see(text("Your data is ready as a file."))
        let file = app.buttons.matching(NSPredicate(format: "label CONTAINS '.json'")).firstMatch
        tap(file)
        let sheet = app.otherElements["ActivityListView"]
        XCTAssertTrue(sheet.waitForExistence(timeout: 15), "no share sheet")
    }

    /// Without the push entitlement the system gives no device token: the settings say so and stay usable.
    func test_FR_NOTIF_01_without_an_entitlement_turning_on_says_it_could_not() throws {
        _ = try start("pusher")
        openMore("Settings")
        tap(app.buttons["Turn on notifications on this device"])
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow"]
        if allow.waitForExistence(timeout: 5) {
            allow.tap()
        }
        XCTAssertTrue(text("Notifications could not be turned on.").waitForExistence(timeout: 40))
    }

    func test_FR_GAME_08_the_progress_says_what_the_milestones_are_before_it_lists_them() throws {
        _ = try start("progressor")
        openMore("Progress")
        see(text("0 of 17 earned"))
        let disclaimer = see(text("This is general information, not medical advice."))
        XCTAssertTrue(disclaimer.exists)
        see(text("Sources: World Health Organization"))
    }

    private func choose(_ picker: String, _ value: String) {
        tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", picker)).firstMatch)
        let item = app.buttons[value].firstMatch
        if !item.waitForExistence(timeout: 3) || !item.isHittable {
            let menu = app.collectionViews.element(boundBy: app.collectionViews.count - 1)
            for _ in 0..<15 where !(item.exists && item.isHittable) {
                menu.swipeUp()
            }
        }
        item.tap()
    }
}
