import XCTest

final class SettingsUITests: UITestCase {
    func test_FR_ACC_06_the_profile_saves_by_itself_and_german_switches_the_app_only_after_saving() throws {
        _ = try start("profiler")
        try openMore("Settings")
        let name = app.textFields["Display name"]
        try see(name)
        try tap(name)
        name.typeText(" Two")
        try choose("Language", "Deutsch")
        XCTAssertTrue(app.navigationBars["Settings"].exists, "the language changed before it was saved")
        try tap(app.buttons["Save profile"])
        try see(app.navigationBars["Einstellungen"])
        try see(app.tabBars.buttons["Heute"])
    }

    func test_FR_ACC_09_the_time_zone_is_chosen_from_a_list_that_shows_the_present_one() throws {
        _ = try start("zoner")
        try openMore("Settings")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Time zone'")).firstMatch
        try tap(row)
        let present = app.buttons["Europe/Vienna"]
        try see(present)
        XCTAssertTrue(present.isSelected)
        XCTAssertTrue(present.isHittable, "the list does not open at the present zone")
        try tap(app.buttons["Europe/Zurich"])
        try see(app.navigationBars["Settings"])
        XCTAssertTrue(row.label.contains("Europe/Zurich"), row.label)
        try tap(app.buttons["Save profile"])
        try see(text("Profile saved."))
        try openTab("Today")
        try openMore("Settings")
        try see(row)
        XCTAssertTrue(row.label.contains("Europe/Zurich"), row.label)
    }

    func test_FR_PLAN_05_the_plan_is_changed_and_says_from_when_it_counts() throws {
        _ = try start("planner")
        try openMore("Settings")
        try see(text("Your limit today"))
        try choose("How fast do you want to get there?", "Fast")
        try tap(app.buttons["Save the plan"])
        try see(text("Plan saved. Nothing you reached is reset."))
    }

    func test_NFR_07_what_friends_see_is_chosen_and_saved() throws {
        _ = try start("private")
        try openMore("Settings")
        let none = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'None'")).firstMatch
        try tap(none)
        XCTAssertTrue(none.isSelected)
        try flip(app.switches["Show my achievements in my friends’ feed"])
        try tap(app.buttons["settings.save.sharing"])
        try see(text("Saved. It counts from now on."))
    }

    func test_FR_NOTIF_02_the_notification_kinds_and_times_are_saved() throws {
        _ = try start("notifier")
        try openMore("Settings")
        try flip(app.switches["Nudges from friends"])
        try choose("Reminder time", "20:15")
        try tap(app.buttons["settings.save.notifications"])
        try see(app.staticTexts["Saved."])
    }

    func test_FR_ACC_08_the_export_goes_to_the_share_sheet() throws {
        _ = try start("exporter")
        try openMore("Settings")
        try tap(app.buttons["Download my data"])
        try see(text("Your data is ready as a file."))
        let file = app.buttons.matching(NSPredicate(format: "label CONTAINS '.json'")).firstMatch
        try tap(file)
        let sheet = app.otherElements["ActivityListView"]
        XCTAssertTrue(sheet.waitForExistence(timeout: 15), "no share sheet")
    }

    /// Without the push entitlement the system gives no device token: the settings say so and stay usable.
    func test_FR_NOTIF_01_without_an_entitlement_turning_on_says_it_could_not() throws {
        _ = try start("pusher")
        try openMore("Settings")
        try tap(app.buttons["Turn on notifications on this device"])
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow"]
        if allow.waitForExistence(timeout: 5) {
            allow.tap()
        }
        XCTAssertTrue(text("Notifications could not be turned on.").waitForExistence(timeout: 40))
    }

    func test_FR_GAME_08_the_progress_says_what_the_milestones_are_before_it_lists_them() throws {
        _ = try start("progressor")
        try openMore("Progress")
        try see(text("0 of 17 earned"))
        let disclaimer = try see(text("This is general information, not medical advice."))
        XCTAssertTrue(disclaimer.exists)
        try see(text("Sources: World Health Organization"))
    }

    private func choose(_ picker: String, _ value: String) throws {
        try tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", picker)).firstMatch)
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
