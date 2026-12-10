import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The dashboard (HLD §6.2, slice 2; SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06), ported from `web/src/app/dashboard.test.tsx`,
// one test per web test in the same order (each case of an `it.each` a test of its own): today's count against the
// limit, one tap to log, the check-in, and streaks, XP and level.
//
// Adapted: a region or a text on the page is a value of `DashboardModel` (a `Phrase`); a click is a call; the browser's
// `online` event is `handle(.connectionRestored)`, `visibilitychange` is `handle(.becameActive)`; "the app opened the
// next time" is a new `AppModel` and a new `DashboardModel` on the same phone; an `alertdialog` is
// `logoutQuestion`; `role="alert"` is `message` (or `loadProblem`); the heading "Today" and `document.title` are the
// view's (`TextKey.dashboardTitle`; the title is dropped: an app has no document title); `aria-expanded` is
// `productListOpen`. German numbers and dates: `NumberWords`, `LocalDate`.

final class DashboardTests: XCTestCase {
    @MainActor
    func test_FR_LOG_05_shows_todays_count_against_the_limit_and_what_is_left() async throws {
        let phone = Phone()
        phone.givenADashboard()

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.count, countOf(3, 5))
        XCTAssertEqual(model.countWords, Phrase(.dashboardLeft, .number(2)))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.dashboardTitle.rawValue, "en"), "Today")
    }

    @MainActor
    func test_FR_LOG_05_with_nothing_left_it_says_so_without_blame() async throws {
        let phone = Phone()
        phone.givenADashboard(today: day(count: 5, remaining: 0))

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.count, countOf(5, 5))
        XCTAssertEqual(model.countWords, Phrase(.dashboardAtLimit))
        XCTAssertNil(model.message)
    }

    @MainActor
    func test_FR_LOG_06_over_the_limit_it_stays_neutral_and_encouraging_and_is_no_alarm() async throws {
        let phone = Phone()
        phone.givenADashboard(today: day(count: 7, remaining: 0))

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.count, countOf(7, 5))
        XCTAssertEqual(model.countWords, Phrase(.dashboardOver))
        XCTAssertNil(model.message)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.dashboardOver.rawValue, "en"), "Over your limit today. It happens: tomorrow is a new day.")
    }

    @MainActor
    func test_FR_LOG_05_a_limit_of_0_a_day_without_is_said_as_such() async throws {
        let phone = Phone()
        phone.givenADashboard(today: day(count: 0, limit: 0, remaining: 0))

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.count, countOf(0, 0))
        XCTAssertEqual(model.countWords, Phrase(.dashboardSmokeFree))
    }

    @MainActor
    func test_FR_LOG_01_one_tap_logs_one_of_the_product_of_the_plan_and_the_count_follows() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreCounted(by: server)
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productCigarette)))

        await model.log()

        XCTAssertEqual(server.items.count, 1)
        XCTAssertTrue(isLog(server.items.first, product: "cigarette"), "sent: \(server.items)")
        XCTAssertNil(model.waiting)
        XCTAssertEqual(model.count, countOf(4, 5))
        XCTAssertEqual(model.countWords, Phrase(.dashboardLeft, .number(1)))
    }

    @MainActor
    func test_FR_LOG_01_the_count_shown_after_a_log_is_the_one_the_server_answers_with() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        // Two more were logged on another device meanwhile.
        phone.transport.on("POST", "/logs/sync") { request in
            var results: [JSONValue] = []
            if case let .array(items)? = body(of: request)?["items"] {
                results = items.map { ["id": $0["id"] ?? .null, "status": "accepted"] }
            }
            return Reply.json(["results": .array(results), "days": [day(count: 6, remaining: 0)]])
        }

        await model.log()

        await waitForCount(model, 6, 5)
    }

    @MainActor
    func test_FR_LOG_01_two_quick_taps_are_two_logs_with_ids_of_their_own() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreCounted(by: server)

        let first = Task { @MainActor in await model.log() }
        let second = Task { @MainActor in await model.log() }
        await first.value
        await second.value

        let both = await eventually { server.items.count == 2 }
        XCTAssertTrue(both, "sent: \(server.items)")
        XCTAssertEqual(Set(server.items.compactMap { string($0["id"]) }).count, 2)
        await waitForCount(model, 5, 5)
    }

    @MainActor
    func test_FR_LOG_01_another_product_is_two_taps_away_and_is_the_one_of_the_big_button_from_then_on() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let products = FakeLastProducts()
        let (_, model) = try await openDashboard(phone, products: products)
        phone.givenLogsAreCounted(by: server)

        model.toggleProducts()
        await model.log(.vape)

        XCTAssertEqual(server.items.count, 1)
        XCTAssertTrue(isLog(server.items.first, product: "vape"), "sent: \(server.items)")
        // The list closes, and the big button is the vape now.
        XCTAssertFalse(model.productListOpen)
        XCTAssertEqual(model.productChoices, [])
        XCTAssertEqual(model.product, .vape)
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productVape)))

        // Also when the app is opened the next time, for this account.
        phone.givenADashboard(me: server.me)
        let (_, again) = try await openDashboard(phone, products: products)
        XCTAssertEqual(again.logButton, Phrase(.dashboardLog, .key(.productVape)))
    }

    @MainActor
    func test_FR_LOG_01_the_list_of_products_offers_every_other_product_of_the_contract_and_can_be_closed() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        XCTAssertFalse(model.productListOpen)

        model.toggleProducts()

        XCTAssertTrue(model.productListOpen)
        XCTAssertEqual(model.productChoices, [.rolled, .cigar, .pipe, .shisha, .vape, .heatedTobacco, .other])
        model.toggleProducts()
        XCTAssertFalse(model.productListOpen)
        XCTAssertEqual(model.productChoices, [])
    }

    @MainActor
    func test_FR_LOG_01_the_product_of_one_account_is_not_the_product_of_the_next_one_on_this_device() async throws {
        let phone = Phone()
        let products = FakeLastProducts()
        let first = phone.givenADashboard()
        let (_, annas) = try await openDashboard(phone, products: products)
        phone.givenLogsAreCounted(by: first)
        annas.toggleProducts()
        await annas.log(.pipe)
        XCTAssertEqual(annas.logButton, Phrase(.dashboardLog, .key(.productPipe)))

        phone.givenADashboard(me: member(id: bob, displayName: "Bob"))
        let (_, bobs) = try await openDashboard(phone, products: products)

        XCTAssertEqual(bobs.logButton, Phrase(.dashboardLog, .key(.productCigarette)))
    }

    @MainActor
    func test_FR_LOG_02_without_a_connection_the_log_counts_at_once_and_waits_to_be_sent() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()

        await model.log()
        await model.log()

        XCTAssertEqual(model.count, countOf(5, 5))
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(2)))
        // Waiting is nothing the user did wrong.
        XCTAssertNil(model.message)

        // The connection comes back: the phone says so, and the logs go out without a tap.
        phone.givenLogsAreCounted(by: server)
        await model.handle(.connectionRestored)

        let sent = await eventually { server.items.count == 2 }
        XCTAssertTrue(sent, "sent: \(server.items)")
        let settled = await eventually { await model.waiting == nil }
        XCTAssertTrue(settled)
        XCTAssertEqual(model.count, countOf(5, 5))
    }

    @MainActor
    func test_FR_LOG_02_one_waiting_log_is_said_in_the_singular() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()

        await model.log()

        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.entries[TextKey.dashboardWaiting.rawValue]?.texts["en"]?["one"], "%lld log waiting to be sent")
    }

    @MainActor
    func test_NFR_03_a_log_that_could_not_be_sent_goes_out_when_the_app_is_opened_the_next_time() async throws {
        let phone = Phone()
        let first = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        model.close()

        // The next visit: the server knows three, the log of the last visit makes four.
        let server = phone.givenADashboard(me: first.me)
        phone.givenLogsAreCounted(by: server)
        let (_, again) = try await openDashboard(phone)

        let sent = await eventually { server.items.count == 1 }
        XCTAssertTrue(sent, "sent: \(server.items)")
        XCTAssertTrue(isLog(server.items.first, product: "cigarette"))
        await waitForCount(again, 4, 5)
        XCTAssertNil(again.waiting)
    }

    @MainActor
    func test_FR_LOG_02_a_server_that_fails_keeps_the_log_waiting_and_says_nothing_alarming() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.transport.on("POST", "/logs/sync") { _ in Reply.problem(503, "service_unavailable") }

        await model.log()

        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        XCTAssertEqual(model.count, countOf(4, 5))
        XCTAssertNil(model.message)
    }

    @MainActor
    func test_FR_LOG_03_the_log_just_made_can_be_taken_back() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreCounted(by: server)
        XCTAssertFalse(model.canUndo)

        await model.log()
        XCTAssertEqual(server.items.count, 1)
        XCTAssertTrue(model.canUndo)
        await model.undo()

        let both = await eventually { server.items.count == 2 }
        XCTAssertTrue(both, "sent: \(server.items)")
        XCTAssertEqual(server.items.last, ["id": server.items.first?["id"] ?? .null, "deleted": true])
        await waitForCount(model, 3, 5)
        // One log, one undo.
        XCTAssertFalse(model.canUndo)
    }

    @MainActor
    func test_FR_LOG_03_a_log_whose_sending_failed_is_taken_back_with_a_deletion_because_the_request_may_have_arrived() async throws {
        // HLD §6.1: a log counts as sent from the moment its batch leaves. The tap tried to send it, so the server may
        // have it: taking it back must tell the server.
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))

        await model.undo()

        await waitForCount(model, 3, 5)
        XCTAssertFalse(model.canUndo)
        phone.givenLogsAreCounted(by: server)
        await model.handle(.connectionRestored)
        let sent = await eventually { server.items.count == 1 }
        XCTAssertTrue(sent, "sent: \(server.items)")
        // The deletion alone: the log it replaces in the outbox is never sent again.
        if case let .object(members)? = server.items.first {
            XCTAssertEqual(Set(members.keys), ["id", "deleted"])
            XCTAssertEqual(members["deleted"], .bool(true))
        } else {
            XCTFail("no deletion arrived")
        }
        let settled = await eventually { await model.waiting == nil }
        XCTAssertTrue(settled)
        XCTAssertEqual(model.count, countOf(3, 5))
    }

    // FR-LOG-07: a log the server refuses is explained, and the count is the server's (the web's `it.each`).
    @MainActor
    private func refusedLog(_ reason: String, said key: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone, file: file, line: line)
        phone.givenLogsAreRefused(reason)
        let before = server.dashboardRequests

        await model.log()

        XCTAssertEqual(model.notes.map(\.text), [Phrase(key)], file: file, line: line)
        // Nothing came back about today: the dashboard is asked again.
        let askedAgain = await eventually { server.dashboardRequests > before }
        XCTAssertTrue(askedAgain, "the dashboard was not asked again", file: file, line: line)
        await waitForCount(model, 3, 5, file: file, line: line)
        XCTAssertNil(model.waiting, file: file, line: line)
        // A refused log cannot be taken back.
        XCTAssertFalse(model.canUndo, file: file, line: line)
    }

    @MainActor
    func test_FR_LOG_07_a_log_the_server_refuses_day_finalized_is_explained_and_the_count_is_the_servers() async throws {
        try await refusedLog("day_finalized", said: .rejectionDayFinalized)
    }

    @MainActor
    func test_FR_LOG_07_a_log_the_server_refuses_in_future_is_explained_and_the_count_is_the_servers() async throws {
        try await refusedLog("in_future", said: .rejectionInFuture)
    }

    @MainActor
    func test_FR_LOG_07_a_log_the_server_refuses_before_start_is_explained_and_the_count_is_the_servers() async throws {
        try await refusedLog("before_start", said: .rejectionBeforeStart)
    }

    @MainActor
    func test_FR_LOG_07_a_log_the_server_refuses_day_full_is_explained_and_the_count_is_the_servers() async throws {
        try await refusedLog("day_full", said: .rejectionDayFull)
    }

    @MainActor
    func test_FR_LOG_07_a_log_the_server_refuses_not_yours_is_explained_and_the_count_is_the_servers() async throws {
        try await refusedLog("not_yours", said: .rejectionNotYours)
    }

    @MainActor
    func test_FR_LOG_07_the_explanation_stays_until_it_is_dismissed_also_over_a_restart() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreRefused("day_finalized")
        await model.log()
        XCTAssertEqual(model.notes.map(\.text), [Phrase(.rejectionDayFinalized)])
        model.close()

        phone.givenADashboard(me: server.me)
        let (_, again) = try await openDashboard(phone)
        let note = try XCTUnwrap(again.notes.first, "the explanation is gone after a restart")
        XCTAssertEqual(note.text, Phrase(.rejectionDayFinalized))

        await again.dismiss(id: note.id)

        XCTAssertEqual(again.notes, [])
        again.close()
        phone.givenADashboard(me: server.me)
        let (_, third) = try await openDashboard(phone)
        XCTAssertEqual(third.notes, [])
    }

    @MainActor
    func test_FR_GAME_06_shows_streaks_freezes_XP_and_level() async throws {
        let phone = Phone()
        phone.givenADashboard()

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.checkInStreak, Phrase(.progressDays, .number(3)))
        XCTAssertEqual(model.underLimitStreak, Phrase(.progressDays, .number(2)))
        let progress = try XCTUnwrap(model.progress)
        XCTAssertEqual(progress.freezes, 1)
        XCTAssertEqual(progress.level.number, 2)
        XCTAssertEqual(progress.xp, 140)
        // The bar "XP to the next level": 40 of 150.
        XCTAssertEqual(progress.level.xpIntoLevel, 40)
        XCTAssertEqual(progress.level.xpForNextLevel, 150)
        XCTAssertFalse(progress.provisional)
    }

    @MainActor
    func test_FR_GAME_06_a_streak_of_one_day_is_a_day_and_numbers_that_are_not_final_say_so() async throws {
        let phone = Phone()
        phone.givenADashboard(progress: progress(checkIn: 1, checkInLongest: 1, provisional: true))

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.checkInStreak, Phrase(.progressDays, .number(1)))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.entries[TextKey.progressDays.rawValue]?.texts["en"]?["one"], "%lld day")
        XCTAssertEqual(model.progress?.provisional, true)
        XCTAssertEqual(catalog.text(TextKey.progressProvisional.rawValue, "en"), "These numbers can still change until your last days are final.")
    }

    @MainActor
    func test_FR_LOG_04_done_for_today_checks_the_day_in_and_shows_what_it_gives() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        let checkedIn = phone.givenCheckInAnswers(
            events: [event("checked_in"), event("under_limit_day", 3), event("streak_extended", 4), event("level_up", 3)],
            progress: progress(checkIn: 4, underLimit: 3, provisional: true)
        )
        XCTAssertTrue(model.canCheckIn)

        await model.checkIn()

        XCTAssertEqual(checkedIn.value, [TODAY])
        let celebration = try XCTUnwrap(model.celebration, "nothing celebrated")
        XCTAssertEqual(celebration.lines, [
            Phrase(.eventCheckedIn),
            Phrase(.eventUnderLimitDay, .number(3)),
            Phrase(.eventStreakExtended, .number(4)),
            Phrase(.eventLevelUp, .number(3)),
        ])
        // In order, for the sounds and the haptics of the view (BRAND.md).
        XCTAssertEqual(celebration.events, [.checkedIn, .underLimitDay, .streakExtended, .levelUp])
        XCTAssertFalse(model.canCheckIn)
        XCTAssertTrue(model.isCheckedIn)
        XCTAssertEqual(model.checkInStreak, Phrase(.progressDays, .number(4)))
        XCTAssertEqual(model.progress?.provisional, true)
    }

    // FR-LOG-04: the check-in says each event in words (the web's `it.each`).
    @MainActor
    private func checkInSays(_ answered: JSONValue, _ wanted: Phrase, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone, file: file, line: line)
        phone.givenCheckInAnswers(events: [answered])

        await model.checkIn()

        XCTAssertEqual(model.celebration?.lines, [wanted], file: file, line: line)
    }

    @MainActor
    func test_FR_LOG_04_the_check_in_says_smoke_free_day() async throws {
        try await checkInSays(event("smoke_free_day"), Phrase(.eventSmokeFreeDay))
    }

    @MainActor
    func test_FR_LOG_04_the_check_in_says_streak_milestone() async throws {
        try await checkInSays(event("streak_milestone", 30), Phrase(.eventStreakMilestone, .number(30)))
    }

    @MainActor
    func test_FR_LOG_04_the_check_in_says_freeze_earned() async throws {
        try await checkInSays(event("freeze_earned"), Phrase(.eventFreezeEarned))
    }

    @MainActor
    func test_FR_LOG_04_the_check_in_says_freeze_used() async throws {
        try await checkInSays(event("freeze_used"), Phrase(.eventFreezeUsed))
    }

    @MainActor
    func test_FR_LOG_04_the_check_in_says_streak_broken() async throws {
        try await checkInSays(event("streak_broken"), Phrase(.eventStreakBroken))
    }

    @MainActor
    func test_FR_LOG_04_an_event_this_version_does_not_know_is_left_out_not_shown_raw() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenCheckInAnswers(events: [event("checked_in"), event("something_new", 1)])

        await model.checkIn()

        XCTAssertEqual(model.celebration?.lines, [Phrase(.eventCheckedIn)])
        XCTAssertEqual(model.celebration?.events, [.checkedIn])
    }

    @MainActor
    func test_FR_LOG_04_a_day_that_is_checked_in_says_so_and_offers_no_second_check_in_but_logging_stays_possible() async throws {
        let phone = Phone()
        phone.givenADashboard(today: day(checkedIn: true))

        let (_, model) = try await openDashboard(phone)

        XCTAssertFalse(model.canCheckIn)
        XCTAssertTrue(model.isCheckedIn)
        XCTAssertTrue(model.canLog)
    }

    @MainActor
    func test_FR_LOG_04_logs_that_wait_are_sent_before_the_day_is_checked_in() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))

        phone.givenLogsAreCounted(by: server)
        phone.givenCheckInAnswers(day: day(count: 4, remaining: 1, checkedIn: true))
        let before = phone.transport.calls.count
        await model.checkIn()

        XCTAssertNotNil(model.celebration)
        let order = phone.transport.calls.dropFirst(before).filter { $0.hasPrefix("POST /logs/sync") || $0.hasPrefix("POST /days/") }
        XCTAssertEqual(order, ["POST /logs/sync", "POST /days/\(TODAY)/check-in"])
        XCTAssertEqual(server.items.count, 1)
        XCTAssertEqual(model.count, countOf(4, 5))
    }

    @MainActor
    func test_FR_LOG_04_without_a_connection_the_day_is_not_checked_in_and_it_says_so() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.transport.on("POST", "/days/:date/check-in") { _ in throw ConnectionLost() }

        await model.checkIn()

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        XCTAssertTrue(model.canCheckIn)
        XCTAssertFalse(model.checkingIn)
        XCTAssertNil(model.celebration)
    }

    @MainActor
    func test_FR_LOG_04_with_logs_that_cannot_be_sent_the_day_is_not_checked_in() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))

        // No answer for the check-in: asking for it would fail the test.
        await model.checkIn()

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        XCTAssertTrue(model.canCheckIn)
    }

    @MainActor
    func test_FR_LOG_04_a_day_that_became_final_meanwhile_says_so_and_loads_the_dashboard_again() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.transport.on("POST", "/days/:date/check-in") { _ in Reply.problem(409, "day_finalized") }
        let before = server.dashboardRequests

        await model.checkIn()

        XCTAssertEqual(model.message, Phrase(.dashboardDayClosed))
        let askedAgain = await eventually { server.dashboardRequests > before }
        XCTAssertTrue(askedAgain)
    }

    @MainActor
    func test_FR_LOG_04_yesterday_can_be_checked_in_while_it_is_open() async throws {
        let phone = Phone()
        phone.givenADashboard(earlierDays: [day(date: YESTERDAY, count: 6, limit: 5, remaining: 0)])
        let (_, model) = try await openDashboard(phone)
        let checkedIn = phone.givenCheckInAnswers(day: day(date: YESTERDAY, count: 6, remaining: 0, checkedIn: true), progress: progress(checkIn: 4))
        XCTAssertEqual(model.openDayRows, [
            OpenDayRow(date: YESTERDAY, label: Phrase(.dashboardOpenYesterday, .number(6), .number(5)), button: Phrase(.dashboardCheckInYesterday)),
        ])

        await model.checkIn(date: YESTERDAY)

        XCTAssertEqual(checkedIn.value, [YESTERDAY])
        XCTAssertEqual(model.openDayRows, [])
        // Today is still to do, and the progress is the one of the answer.
        XCTAssertTrue(model.canCheckIn)
        XCTAssertEqual(model.checkInStreak, Phrase(.progressDays, .number(4)))
    }

    @MainActor
    func test_FR_LOG_04_asks_for_the_two_days_before_today_in_the_dates_of_the_users_today() async throws {
        let phone = Phone()
        phone.givenADashboard()

        let (_, model) = try await openDashboard(phone)

        let asked = await eventually { phone.daysAsked.count == 1 }
        XCTAssertTrue(asked)
        XCTAssertEqual(phone.daysAsked, ["?from=\(TWO_DAYS_AGO)&to=\(YESTERDAY)"])
        XCTAssertEqual(model.openDayRows, [])
    }

    @MainActor
    func test_FR_LOG_04_only_days_that_are_open_and_not_checked_in_are_offered_the_day_before_yesterday_by_its_date() async throws {
        let phone = Phone()
        phone.givenADashboard(earlierDays: [day(date: TWO_DAYS_AGO, count: 2, remaining: 3), day(date: YESTERDAY, checkedIn: true)])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.openDayRows, [
            OpenDayRow(
                date: TWO_DAYS_AGO,
                label: Phrase(.dashboardOpenDay, .text("30 November"), .number(2), .number(5)),
                button: Phrase(.dashboardCheckInDay, .text("30 November"))
            ),
        ])
    }

    @MainActor
    func test_FR_LOG_04_a_final_day_is_not_offered() async throws {
        let phone = Phone()
        phone.givenADashboard(earlierDays: [day(date: TWO_DAYS_AGO, status: "final")])

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(phone.daysAsked.count, 1, "the earlier days were asked for")
        XCTAssertEqual(model.openDays, [])
        XCTAssertEqual(model.openDayRows, [])
    }

    @MainActor
    func test_FR_LOG_04_the_earlier_days_failing_to_load_does_not_take_the_dashboard_away() async throws {
        let phone = Phone()
        phone.givenADashboard()
        phone.transport.on("GET", "/days") { _ in Reply.problem(503, "service_unavailable") }

        let (_, model) = try await openDashboard(phone)

        XCTAssertEqual(model.count, countOf(3, 5))
        XCTAssertNil(model.message)
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_the_dashboard_cannot_be_loaded_it_says_so_logging_still_works_and_it_tries_again_when_asked() async throws {
        let phone = Phone()
        let first = phone.givenADashboard()
        phone.transport.on("GET", "/me/dashboard") { _ in throw ConnectionLost() }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await model.open()

        XCTAssertEqual(model.loadProblem, Phrase(.problemNoConnection))
        XCTAssertNil(model.count)
        // FR-LOG-02: the one thing that must work without a connection.
        phone.givenNoConnectionForLogs()
        XCTAssertTrue(model.canLog)
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        XCTAssertFalse(model.canCheckIn)

        // The server that answers again is one server: the dashboard it gives counts the logs it accepted, whether the
        // outbox is sent before "Try again" (by itself) or after it.
        let back = phone.givenADashboard(me: first.me)
        phone.givenLogsAreCounted(by: back)
        await model.tryAgain()

        await waitForCount(model, 4, 5)
        XCTAssertEqual(back.items.count, 1)
        XCTAssertNil(model.loadProblem)
        XCTAssertNil(model.message)
    }

    @MainActor
    func test_FR_LOG_02_coming_back_to_the_app_loads_the_day_again_another_device_may_have_logged() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (_, model) = try await openDashboard(phone)
        phone.givenLogsAreCounted(by: server)
        server.setDashboard(today: day(count: 5, remaining: 0))

        await model.handle(.becameActive)

        await waitForCount(model, 5, 5)
    }

    @MainActor
    func test_FR_ACC_04_logging_out_with_nothing_waiting_ends_the_session() async throws {
        let phone = Phone()
        phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await model.logOut()

        await waitForRoute(app, .login)
        XCTAssertNil(model.logoutQuestion)
    }

    @MainActor
    func test_NFR_03_logging_out_sends_what_waits_first() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        phone.givenLogsAreCounted(by: server)
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await model.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(server.items.count, 1)
    }

    @MainActor
    func test_NFR_03_logging_out_with_logs_that_cannot_be_sent_asks_first_and_staying_keeps_them() async throws {
        let phone = Phone()
        let server = phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))

        await model.logOut()

        XCTAssertEqual(model.logoutQuestion, Phrase(.logoutLost, .number(1)))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.entries[TextKey.logoutLost.rawValue]?.texts["en"]?["one"], "%lld log could not be sent yet. If you log out now, it is lost.")
        model.stayLoggedIn()

        XCTAssertNil(model.logoutQuestion)
        XCTAssertEqual(app.services.session.status, .signedIn)
        XCTAssertEqual(app.route, .home)
        phone.givenLogsAreCounted(by: server)
        await model.handle(.connectionRestored)
        let sent = await eventually { server.items.count == 1 }
        XCTAssertTrue(sent)
    }

    @MainActor
    func test_NFR_03_log_out_anyway_ends_the_session_and_leaves_nothing_of_the_logs_on_the_device() async throws {
        let phone = Phone()
        let first = phone.givenADashboard()
        let (app, model) = try await openDashboard(phone)
        phone.givenNoConnectionForLogs()
        await model.log()
        XCTAssertEqual(model.waiting, Phrase(.dashboardWaiting, .number(1)))
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await model.logOut()
        XCTAssertNotNil(model.logoutQuestion)
        await model.logOutAnyway()

        await waitForRoute(app, .login)
        XCTAssertTrue(phone.accountData.forgotten.contains(anna))

        // The same account logs in again on this device: nothing is sent, nothing waits.
        let server = phone.givenADashboard(me: first.me)
        phone.givenLogsAreCounted(by: server)
        let (_, again) = try await openDashboard(phone)
        _ = await eventually(timeout: .milliseconds(100)) { !server.items.isEmpty }
        XCTAssertEqual(server.items, [])
        XCTAssertNil(again.waiting)
        XCTAssertEqual(again.count, countOf(3, 5))
    }

    @MainActor
    func test_FR_I18N_01_the_dashboard_in_German_with_German_numbers_and_dates() async throws {
        let phone = Phone()
        phone.givenADashboard(me: member(locale: "de"), progress: progress(xp: 12500), earlierDays: [day(date: TWO_DAYS_AGO, count: 2, remaining: 3)])

        let (app, model) = try await openDashboard(phone)

        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(model.count, countOf(3, 5))
        XCTAssertEqual(model.countWords, Phrase(.dashboardLeft, .number(2)))
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productCigarette)))
        XCTAssertEqual(model.checkInStreak, Phrase(.progressDays, .number(3)))
        XCTAssertEqual(model.progress?.xp, 12500)
        XCTAssertEqual(NumberWords.format(12500, language: .de), "12.500")
        XCTAssertEqual(model.openDayRows.first?.button, Phrase(.dashboardCheckInDay, .text("30. November")))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.dashboardTitle.rawValue, "de"), "Heute")
        XCTAssertEqual(catalog.text(TextKey.dashboardCountTitle.rawValue, "de"), "Heutiger Stand")
        XCTAssertEqual(catalog.text(TextKey.dashboardCount.rawValue, "de"), "%lld von %lld")
        XCTAssertEqual(catalog.entries[TextKey.dashboardLeft.rawValue]?.texts["de"]?["other"], "Noch %lld für heute")
        XCTAssertEqual(catalog.text(TextKey.dashboardCheckIn.rawValue, "de"), "Fertig für heute")
        XCTAssertEqual(catalog.text(TextKey.progressTitle.rawValue, "de"), "Dein Fortschritt")
        XCTAssertEqual(catalog.entries[TextKey.progressDays.rawValue]?.texts["de"]?["other"], "%lld Tage")
        XCTAssertEqual(catalog.text(TextKey.dashboardCheckInDay.rawValue, "de"), "Check-in für %@")
    }
}
