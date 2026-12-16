import XCTest

final class DashboardUITests: UITestCase {
    func test_FR_LOG_01_a_tap_logs_one_and_undo_takes_it_back() throws {
        _ = try start("logger")
        see(text("0 of "))
        tap(app.buttons["+1 Cigarette"])
        see(text("1 of "))
        tap(app.buttons["Undo"])
        see(text("0 of "))
        gone(app.buttons["Undo"])

        tap(app.buttons["Something else"])
        tap(app.buttons["Vape"])
        see(text("1 of "))
        see(app.buttons["+1 Vape"])

        // The server has it: the same count after a restart.
        app.terminate()
        launch(fresh: false)
        see(text("1 of "))
    }

    func test_FR_LOG_06_over_the_limit_nothing_shames() throws {
        _ = try start("overlimit")
        let log = app.buttons["+1 Cigarette"]
        see(log)
        for count in 1...13 {
            tap(log)
            see(text("\(count) of "))
        }
        see(text("Over your limit today. It happens: tomorrow is a new day."))
    }

    func test_FR_LOG_04_a_check_in_celebrates_and_is_done_for_today() throws {
        _ = try start("checker")
        tap(app.buttons["Done for today"])
        see(text("Checked in for today."))
        see(text("Checked in"))
        gone(app.buttons["Done for today"])
        // One day: the singular.
        see(app.staticTexts["1 day"])
    }

    func test_NFR_09_the_count_is_read_as_a_whole() throws {
        _ = try start("reader")
        see(text("0 of "))
        let count = app.staticTexts.matching(NSPredicate(format: "label MATCHES '0 of [0-9]+.*(left|Smoke-free).*'")).firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 5), "the count and its words are not one element")
    }
}
