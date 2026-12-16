import XCTest

final class DashboardUITests: UITestCase {
    func test_FR_LOG_01_a_tap_logs_one_and_undo_takes_it_back() throws {
        _ = try start("logger")
        try see(text("0 of "))
        try tap(app.buttons["+1 Cigarette"])
        try see(text("1 of "))
        try tap(app.buttons["Undo"])
        try see(text("0 of "))
        try gone(app.buttons["Undo"])

        try tap(app.buttons["Something else"])
        try tap(app.buttons["Vape"])
        try see(text("1 of "))
        try see(app.buttons["+1 Vape"])

        // The server has it: the same count after a restart.
        app.terminate()
        launch(fresh: false)
        try see(text("1 of "))
    }

    func test_FR_LOG_06_over_the_limit_nothing_shames() throws {
        _ = try start("overlimit")
        let log = app.buttons["+1 Cigarette"]
        try see(log)
        for count in 1...13 {
            try tap(log)
            try see(text("\(count) of "))
        }
        try see(text("Over your limit today. It happens: tomorrow is a new day."))
    }

    func test_FR_LOG_04_a_check_in_celebrates_and_is_done_for_today() throws {
        _ = try start("checker")
        try tap(app.buttons["Done for today"])
        try see(text("Checked in for today."))
        try see(text("Checked in"))
        try gone(app.buttons["Done for today"])
        // One day: the singular.
        try see(app.staticTexts.matching(NSPredicate(format: "label == '1 day' OR label ENDSWITH ', 1 day'")).firstMatch)
    }

    func test_NFR_09_the_count_is_read_as_a_whole() throws {
        _ = try start("reader")
        try see(text("0 of "))
        let count = app.staticTexts.matching(NSPredicate(format: "label MATCHES '0 of [0-9]+.*(left|Smoke-free).*'")).firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 5), "the count and its words are not one element")
    }

    /// Found by hand: the model said it, no view showed it.
    func test_NFR_03_logs_that_were_lost_on_the_device_are_said_once() throws {
        _ = try start("lostlogs")
        try tap(app.buttons["+1 Cigarette"])
        try see(text("1 of "))
        app.terminate()
        let books = try Host.container().appendingPathComponent("Library/Application Support/Logbooks")
        let files = try FileManager.default.contentsOfDirectory(at: books, includingPropertiesForKeys: nil).filter { $0.pathExtension == "json" }
        XCTAssertFalse(files.isEmpty)
        for file in files {
            try Data("not a logbook".utf8).write(to: file)
        }

        launch(fresh: false)
        let notice = text("Logs that waited on this device could not be read and are lost.")
        try see(notice)
        try tap(app.buttons["OK"])
        try gone(notice)

        app.terminate()
        launch(fresh: false)
        try see(text("1 of "))
        XCTAssertFalse(notice.exists)
    }
}
