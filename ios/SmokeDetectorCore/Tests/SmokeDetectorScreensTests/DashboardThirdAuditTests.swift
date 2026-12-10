import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What the audit of the dashboard round found (slice 4 work; findings B1, B2, B3, B5, B7, A5), and three more the audit
// of the Android port of the same web code found (B8, B9, B10). Failing until `DashboardModel` is changed (see its
// block "slice 4"); B8 is a guard where noted.

/// The dashboard of an app made with `phone.app(knobs:accountData:)`.
@MainActor
private func openKnobbedDashboard(_ phone: Phone, knobs: StoreKnobs, file: StaticString = #filePath, line: UInt = #line) async throws -> (AppModel, DashboardModel) {
    let app = phone.app(knobs: knobs, accountData: phone.accountData)
    await app.start()
    XCTAssertEqual(app.route, .home, file: file, line: line)
    let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()), file: file, line: line)
    await model.open()
    _ = try XCTUnwrap(model.count, "the dashboard shows no count of today", file: file, line: line)
    return (app, model)
}

final class DashboardThirdAuditTests: XCTestCase {
    // MARK: B1

    @MainActor
    func test_FR_LOG_04_earlier_days_that_could_not_be_loaded_are_asked_again_when_the_app_comes_back() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let failing = Locked(true)
        phone.transport.on("GET", "/days") { _ in
            failing.value ? Reply.problem(503, "service_unavailable") : Reply.json(["days": [day(date: YESTERDAY, count: 2)]])
        }
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(phone.daysAsked.count, 1)
        XCTAssertEqual(model.openDays, [])

        failing.value = false
        await model.handle(.becameActive)

        let shown = await eventually { await model.openDayRows.map(\.date) == [YESTERDAY] }
        XCTAssertTrue(shown, "asked: \(phone.daysAsked)")
    }

    @MainActor
    func test_FR_LOG_04_earlier_days_that_could_not_be_loaded_are_asked_again_by_try_again() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let failing = Locked(true)
        phone.transport.on("GET", "/days") { _ in
            if failing.value {
                throw ConnectionLost()
            }
            return Reply.json(["days": [day(date: YESTERDAY, count: 2)]])
        }
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.openDays, [])

        failing.value = false
        await model.tryAgain()

        XCTAssertEqual(model.openDayRows.map(\.date), [YESTERDAY])
        XCTAssertEqual(phone.daysAsked.count, 2)
    }

    @MainActor
    func test_FR_LOG_04_when_the_servers_date_changes_the_earlier_days_of_the_old_date_go_at_once() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(earlierDays: [day(date: YESTERDAY, count: 2)])
        let (_, model) = try await openDashboard(phone)
        XCTAssertEqual(model.openDayRows.map(\.date), [YESTERDAY])
        let gate = Gate()
        phone.transport.on("GET", "/days") { _ in
            await gate.wait()
            return Reply.json(["days": [day(date: TODAY, count: 3)]])
        }

        server.setDashboard(today: day(date: "2026-12-03", count: 0, remaining: 5))
        let changing = await whileOnItsWay({ await model.dayMayHaveChanged() }, until: { phone.daysAsked.count == 2 })

        // The days of the new today are still being asked for: the old ones are gone already.
        XCTAssertEqual(model.today?.date, "2026-12-03")
        XCTAssertEqual(model.openDays, [], "the earlier days of the old date are still offered")
        await gate.open()
        await changing.value
        XCTAssertEqual(model.openDayRows.map(\.date), [TODAY])
    }

    @MainActor
    func test_FR_LOG_04_only_the_two_days_before_the_servers_today_can_be_shown_as_open() async throws {
        let phone = Phone()
        phone.givenADashboard(earlierDays: [
            day(date: "2026-11-27", count: 1),
            day(date: TWO_DAYS_AGO, count: 2),
            day(date: YESTERDAY, count: 2),
            day(date: "2026-12-05", count: 1),
        ])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.openDays.map(\.date).sorted(), [TWO_DAYS_AGO, YESTERDAY])
    }

    // MARK: B2

    @MainActor
    func test_FR_GAME_06_an_older_dashboard_answer_never_replaces_the_progress_of_a_newer_check_in() async throws {
        let phone = Phone()
        let older = progress(xp: 140)
        let newer = progress(xp: 310).merging(["level": ["number": 3, "xpIntoLevel": 10, "xpForNextLevel": 200]])
        phone.givenADashboard(progress: older)
        let (_, model) = try await openDashboard(phone)
        phone.givenCheckInAnswers(day: day(checkedIn: true), events: [event("checked_in")], progress: newer)
        let gate = Gate()
        let asked = Locked(0)
        phone.transport.on("GET", "/me/dashboard") { _ in
            asked.withLock { $0 += 1 }
            await gate.wait()
            return Reply.json(["today": day(), "progress": older])
        }

        // A reload is asked; the check-in is answered before it.
        let reload = await whileOnItsWay({ await model.dayMayHaveChanged() }, until: { asked.value == 1 })
        await model.checkIn()
        XCTAssertEqual(model.progress?.xp, 310)
        await gate.open()
        await reload.value

        XCTAssertEqual(model.progress?.xp, 310, "the older answer replaced the newer progress")
        XCTAssertEqual(model.progress?.level.number, 3)
        XCTAssertTrue(model.isCheckedIn)
    }

    // MARK: B3

    @MainActor
    func test_FR_LOG_04_a_closed_dashboard_does_not_reload_after_a_check_in_that_failed() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        let gate = Gate()
        phone.transport.on("POST", "/days/:date/check-in") { _ in
            await gate.wait()
            return Reply.problem(409, "day_finalized")
        }
        let before = server.dashboardRequests

        let checking = await whileOnItsWay({ await model.checkIn() }, until: { phone.count("POST", "/days/\(TODAY)/check-in") == 1 })
        model.close()
        await gate.open()
        await checking.value
        try await Task.sleep(for: .milliseconds(100))

        XCTAssertEqual(server.dashboardRequests, before, "a closed dashboard asked for the dashboard again")
        XCTAssertEqual(phone.count("GET", "/nudges"), 1)
    }

    // MARK: B5

    @MainActor
    func test_FR_LOG_04_the_celebration_of_a_day_is_gone_once_the_servers_date_has_changed() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenCheckInAnswers()
        await model.checkIn()
        XCTAssertNotNil(model.celebration)

        server.setDashboard(today: day(date: "2026-12-03", count: 0, remaining: 5))
        await model.dayMayHaveChanged()

        XCTAssertEqual(model.today?.date, "2026-12-03")
        XCTAssertNil(model.celebration, "yesterday's celebration is shown on a new day")
    }

    // MARK: B7

    @MainActor
    func test_FR_LOG_03_an_undo_that_failed_can_be_tried_again() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let knobs = StoreKnobs()
        let (_, model) = try await openKnobbedDashboard(phone, knobs: knobs)
        phone.givenLogsAreCounted(by: server)
        await model.log()
        await waitForCount(model, 4, 5)

        knobs.failingRemovals.value = 1
        await model.undo()

        XCTAssertEqual(model.message, Phrase(.problemUnexpected))
        XCTAssertTrue(model.canUndo, "an undo that failed cannot be tried again")
        XCTAssertEqual(model.count, countOf(4, 5))

        await model.undo()

        await waitForCount(model, 3, 5)
        XCTAssertFalse(model.canUndo)
        let deleted = await eventually { server.items.last?["deleted"] == .bool(true) }
        XCTAssertTrue(deleted, "sent: \(server.items)")
    }

    // MARK: A5

    @MainActor
    func test_NFR_03_logs_lost_on_this_device_are_said_once() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let knobs = StoreKnobs()
        knobs.lossNotice.value = true

        let (app, model) = try await openKnobbedDashboard(phone, knobs: knobs)

        XCTAssertEqual(model.storageNotice, Phrase(.dashboardLogsLost))
        XCTAssertEqual(try words([.dashboardLogsLost], "en"), ["Logs that waited on this device could not be read and are lost. What the server has counted is safe."])
        model.dismissStorageNotice()
        XCTAssertNil(model.storageNotice)
        // The next visit does not say it again.
        model.close()
        let again = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await again.open()
        XCTAssertNil(again.storageNotice)
    }

    // MARK: B8 (the Android audit)

    @MainActor
    func test_FR_LOG_05_the_first_sync_never_takes_another_days_answer_for_today() async throws {
        // Logs of yesterday (made at 23:50 without a connection) go out after midnight; the sync answers with
        // yesterday's day. Until a dashboard answer has said which date the server's today is, that day is not today.
        let phone = Phone()
        phone.givenADashboard()
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        phone.transport.on("POST", "/logs/sync") { request in
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                results = items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }
            }
            return Reply.json(["results": .array(results), "days": [day(date: YESTERDAY, count: 7, limit: 5)]])
        }
        let gate = Gate()
        phone.transport.on("GET", "/me/dashboard") { _ in
            await gate.wait()
            return Reply.json(["today": day(), "progress": progress()])
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))

        let opening = await whileOnItsWay({ await model.open() }, until: { phone.count("GET", "/me/dashboard") == 1 })
        let sent = await eventually { (try? await phone.pending(of: anna)) == 0 }
        XCTAssertTrue(sent)
        try await Task.sleep(for: .milliseconds(100))

        XCTAssertNotEqual(model.today?.date, YESTERDAY, "yesterday's day is shown as today")
        await gate.open()
        await opening.value
        XCTAssertEqual(model.today?.date, TODAY)
        // Added by the final audit (G7c): the count is the server's today, without the log of yesterday on top.
        XCTAssertEqual(model.count, countOf(3, 5))
    }

    // MARK: B9 (the Android audit)

    @MainActor
    func test_FR_LOG_05_a_sync_cut_off_after_its_first_batch_and_a_reload_count_no_log_twice() async throws {
        let phone = Phone()
        let server = phone.givenADashboard(today: day(count: 3, limit: 500))
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        let logs = Logbook.syncBatchSize + 1
        for _ in 0..<logs {
            await model.log()
        }
        await waitForCount(model, 3 + logs, 500)

        // The connection is back for one request: the first batch is counted, the rest gets no answer.
        let answered = Locked(0)
        phone.transport.on("POST", "/logs/sync") { request in
            guard answered.withLock({ count -> Bool in count += 1; return count == 1 }) else {
                throw ConnectionLost()
            }
            guard case let .array(items)? = body(of: request)?["items"] else {
                return Reply.problem(422, "validation_failed")
            }
            let today = server.today.merging(["count": .number(Double(3 + items.count))])
            server.setDashboard(today: today)
            return Reply.json(["results": .array(items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }), "days": [today]])
        }
        await model.handle(.connectionRestored)
        await model.handle(.becameActive)

        await waitForCount(model, 3 + logs, 500)
        try await Task.sleep(for: .milliseconds(100))
        XCTAssertEqual(model.count, countOf(3 + logs, 500), "a log was counted twice")
    }

    // MARK: B10 (the Android audit)

    @MainActor
    func test_FR_LOG_03_after_the_servers_date_changed_undo_is_gone_and_the_old_days_logs_are_not_on_the_new_count() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.count, countOf(4, 5))
        XCTAssertTrue(model.canUndo)

        server.setDashboard(today: day(date: "2026-12-03", count: 0, remaining: 5))
        await model.dayMayHaveChanged()

        XCTAssertEqual(model.today?.date, "2026-12-03")
        XCTAssertFalse(model.canUndo, "the log of yesterday can be taken back on a new day")
        XCTAssertEqual(model.count, countOf(0, 5), "yesterday's log is counted on the new day")
    }
}
