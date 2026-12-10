import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Duels (HLD §6.2, slice 3b; SRS FR-COMP-01 to FR-COMP-05, FR-COMP-09), ported from `web/src/app/duels.test.tsx` in
// the same order (each case of an `it.each` a test of its own). Of the other side the app shows what the server gives
// and nothing it could work out: never a count, and while a duel runs never a percentage.
//
// Adapted: the main menu is `Route` (`AppModel.show(_:)`, `menuEntry`); the form's options and radios are
// `opponents` and `periods`; the link "To your friends" is `app.show(.friends)`; "the button is disabled" is `isBusy`;
// the table of the days is `days[duelId]` (its headers and the focus are the view's: hand checks); "what is written on
// a button is part of its name" (German) → the catalog's words of the button and of its name.
// New: the model holds no percentage, smoke-free days or check-ins of the friend in a running duel, so no view can
// show them by mistake.

final class DuelsTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)
    private let carol = idOf(CAROL_FRIEND)

    @MainActor
    func test_the_main_menu_leads_to_the_duels() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenDuels()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        app.show(.duels)

        XCTAssertEqual(app.route, .duels)
        XCTAssertEqual(app.route.menuEntry, .duels)
        let model = try XCTUnwrap(DuelsModel(app: app))
        await model.open()
        XCTAssertTrue(model.isLoaded)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsTitle.rawValue, "en"), "Duels")
        XCTAssertEqual(catalog.text(TextKey.navDuels.rawValue, "en"), "Duels")
    }

    @MainActor
    func test_FR_COMP_01_nobody_who_is_signed_out_sees_the_duels() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()

        app.show(.duels)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(DuelsModel(app: app), "a duels screen without an account")
        XCTAssertEqual(phone.transport.calls, [])
    }

    @MainActor
    func test_FR_COMP_01_without_a_duel_it_says_so_and_only_the_form_to_start_one_is_there() async throws {
        let (_, model, _) = try await openDuels(Phone())

        XCTAssertTrue(model.isEmpty)
        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(model.outgoing, [])
        XCTAssertEqual(model.running, [])
        XCTAssertEqual(model.finished, [])
        XCTAssertEqual(model.opponents.map(\.name), ["Bob", "Carol"])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsNone.rawValue, "en"), "No duel yet. Challenge a friend: who reduces more wins.")
    }

    @MainActor
    func test_FR_COMP_01_a_friend_is_challenged_for_one_of_the_four_periods() async throws {
        let phone = Phone()
        let (_, model, server) = try await openDuels(phone)
        phone.transport.on("POST", "/duels") { _ in
            let proposed = duel(1, ["challenger": true, "opponent": CAROL_FRIEND, "periodDays": 30])
            server.set([proposed])
            return Reply.json(proposed, status: 201)
        }
        XCTAssertEqual(model.opponents, [PersonRow(userId: bob, name: "Bob", line: nil), PersonRow(userId: carol, name: "Carol", line: nil)])
        XCTAssertEqual(model.periods, [.week, .month, .quarter, .halfYear])
        XCTAssertEqual(model.periods.map(\.nameKey), [.duelsPeriod7, .duelsPeriod30, .duelsPeriod90, .duelsPeriod180])
        XCTAssertEqual(model.period, .week)

        model.opponentId = carol
        model.period = .month
        await model.challenge()

        XCTAssertEqual(model.status, Phrase(.duelsChallenged, .text("Carol")))
        XCTAssertEqual(phone.bodies("POST", "/duels"), [["opponentId": .string(carol), "periodDays": 30]])
        XCTAssertEqual(model.outgoing.map(\.title), [Phrase(.duelsOutgoing, .text("Carol"))])
        XCTAssertEqual(model.outgoing.map(\.detail), [Phrase(.duelsPeriod30)])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsChallenged.rawValue, "en"), "%@ is challenged and has 72 hours to answer.")
        XCTAssertEqual(catalog.text(TextKey.duelsPeriod30.rawValue, "en"), "1 month")
    }

    @MainActor
    func test_FR_COMP_01_without_friends_there_is_nobody_to_challenge_and_the_way_to_the_friends() async throws {
        let (app, model, _) = try await openDuels(Phone(), [], friends: [])

        XCTAssertEqual(model.opponents, [])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsNoFriends.rawValue, "en"), "You need a friend to duel with.")
        XCTAssertEqual(catalog.text(TextKey.duelsToFriends.rawValue, "en"), "To your friends")

        app.show(.friends)
        XCTAssertEqual(app.route, .friends)
    }

    // A refusal of a challenge is said in the words of the app.

    @MainActor
    private func checkChallengeRefused(_ status: Int, _ type: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, file: file, line: line)
        phone.transport.on("POST", "/duels") { _ in Reply.problem(status, type) }

        await model.challenge()

        XCTAssertEqual(model.message, Phrase(words), file: file, line: line)
        XCTAssertEqual(phone.bodies("POST", "/duels").count, 1, file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_05_409_duel_exists_is_said_in_the_words_of_the_app() async throws {
        try await checkChallengeRefused(409, "duel_exists", .duelsProblemExists)
    }

    @MainActor
    func test_FR_COMP_05_409_duel_limit_reached_is_said_in_the_words_of_the_app() async throws {
        try await checkChallengeRefused(409, "duel_limit_reached", .duelsProblemLimit)
    }

    @MainActor
    func test_FR_COMP_05_404_friend_not_found_is_said_in_the_words_of_the_app() async throws {
        try await checkChallengeRefused(404, "friend_not_found", .duelsProblemNotFriends)
    }

    @MainActor
    func test_FR_COMP_02_a_challenge_is_accepted_and_the_duel_starts_tomorrow() async throws {
        let phone = Phone()
        let (_, model, server) = try await openDuels(phone, [duel(1, ["periodDays": 7])])
        phone.transport.on("POST", "/duels/accept") { _ in
            let active = duel(1, ["status": "active", "startsOn": "2026-12-03", "endsOn": "2026-12-09", "provisional": true])
            server.set([active])
            return Reply.json(active)
        }
        let challenge = try XCTUnwrap(model.incoming.first)
        XCTAssertEqual(challenge.title, Phrase(.duelsIncoming, .text("Bob"), .key(.duelsPeriod7)))
        // The day of `expiresAt` in the account's time zone (Europe/Vienna), not the device's.
        XCTAssertEqual(challenge.detail, Phrase(.duelsAnswerUntil, .text("4 December")))

        await model.accept(duelId: duelId(1))

        XCTAssertEqual(model.status, Phrase(.duelsAccepted, .text("Bob"), .text("3 December")))
        XCTAssertEqual(phone.bodies("POST", "/duels/accept"), [["duelId": .string(duelId(1))]])
        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(model.running.map(\.title), [Phrase(.duelsAgainst, .text("Bob"))])
    }

    @MainActor
    func test_FR_COMP_01_a_challenge_is_declined() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [duel(1)])
        phone.givenDone("/duels/decline")
        XCTAssertEqual(model.incoming.count, 1)

        await model.decline(duelId: duelId(1))

        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(phone.bodies("POST", "/duels/decline"), [["duelId": .string(duelId(1))]])
    }

    @MainActor
    func test_FR_COMP_01_an_own_challenge_is_taken_back() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [duel(1, ["challenger": true])])
        phone.givenDone("/duels/cancel")
        XCTAssertEqual(model.outgoing.map(\.title), [Phrase(.duelsOutgoing, .text("Bob"))])

        await model.withdraw(duelId: duelId(1))

        XCTAssertEqual(model.outgoing, [])
        XCTAssertEqual(phone.bodies("POST", "/duels/cancel"), [["duelId": .string(duelId(1))]])
    }

    // Accepting that is refused says why and loads the duels again.

    @MainActor
    private func checkAcceptRefused(_ type: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let (_, model, server) = try await openDuels(phone, [duel(1)], file: file, line: line)
        phone.transport.on("POST", "/duels/accept") { _ in Reply.problem(409, type) }
        server.set([])

        await model.accept(duelId: duelId(1))

        XCTAssertEqual(model.message, Phrase(words), file: file, line: line)
        XCTAssertEqual(model.incoming, [], file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_05_accepting_that_is_refused_with_duel_not_open_says_why_and_loads_the_duels_again() async throws {
        try await checkAcceptRefused("duel_not_open", .duelsProblemNotOpen)
    }

    @MainActor
    func test_FR_COMP_05_accepting_that_is_refused_with_duel_limit_reached_says_why_and_loads_the_duels_again() async throws {
        try await checkAcceptRefused("duel_limit_reached", .duelsProblemLimit)
    }

    @MainActor
    func test_FR_COMP_09_a_running_duel_shows_the_own_reduction_who_is_ahead_and_of_the_friend_no_percentage() async throws {
        let (_, model, _) = try await openDuels(Phone(), [
            running(1),
            running(2, ["opponent": CAROL_FRIEND, "standing": "behind"]),
            running(3, ["opponent": DAVE_FRIEND, "standing": "level"]),
            running(4, ["opponent": ERIN_FRIEND, "standing": .null, "mine": .null, "theirs": .null]),
        ])

        XCTAssertEqual(model.running.count, 4)
        let first = model.running[0]
        XCTAssertEqual(first.title, Phrase(.duelsAgainst, .text("Bob")))
        XCTAssertEqual(first.detail, Phrase(.duelsDates, .key(.duelsPeriod7), .text("30 November"), .text("6 December 2026")))
        XCTAssertEqual(first.mine, Phrase(.duelsYouLess, .number(40)))
        XCTAssertEqual(first.standing, Phrase(.duelsAhead))
        // Of Bob: days, never a percentage.
        XCTAssertEqual(first.theirs, Phrase(.duelsCounted, .text("Bob"), .number(1)))
        XCTAssertNil(first.xp)
        XCTAssertEqual(model.running[1].standing, Phrase(.duelsBehind, .text("Carol")))
        XCTAssertEqual(model.running[2].standing, Phrase(.duelsLevel))
        XCTAssertEqual(model.running[3].standing, Phrase(.duelsNoDayYet))
        XCTAssertNil(model.running[3].mine)
        XCTAssertNil(model.running[3].theirs)
        // What moves is said to move.
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsRunningNote.rawValue, "en"), "Open days can still change. Of your friend only final days count.")
        XCTAssertEqual(catalog.text(TextKey.duelsYouLess.rawValue, "en"), "You: %lld\u{00A0}%% less")
        XCTAssertEqual(catalog.entries[TextKey.duelsCounted.rawValue]?.texts["en"]?["one"], "%@: %lld day counted")
    }

    @MainActor
    func test_FR_COMP_09_more_smoked_than_the_baseline_is_said_without_a_minus_sign_and_without_blame() async throws {
        let (_, model, _) = try await openDuels(Phone(), [running(1, ["mine": side(-12, smokeFreeDays: 0, checkIns: 2, countedDays: 2)])])

        let item = try XCTUnwrap(model.running.first)
        XCTAssertEqual(item.mine, Phrase(.duelsYouMore, .number(12)))
    }

    @MainActor
    func test_FR_COMP_09_the_days_of_a_duel_are_shown_as_levels_on_request() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [running(1)])
        phone.transport.on("POST", "/duels/show") { _ in
            Reply.json([
                "duel": running(1),
                "days": [
                    ["day": 1, "mine": "smoke_free", "theirs": "under"],
                    ["day": 2, "mine": "well_under", "theirs": .null],
                    ["day": 3, "mine": .null, "theirs": .null],
                ],
            ])
        }
        XCTAssertEqual(model.running.first?.showsDays, true)
        XCTAssertNil(model.days[duelId(1)])

        await model.toggleDays(duelId: duelId(1))

        XCTAssertEqual(phone.bodies("POST", "/duels/show"), [["duelId": .string(duelId(1))]])
        let table = try XCTUnwrap(model.days[duelId(1)])
        XCTAssertEqual(table.name, .text("Bob"))
        XCTAssertEqual(table.rows, [
            DuelDayRow(day: 1, mine: Phrase(.duelsDayLevelSmokeFree), theirs: Phrase(.duelsDayLevelUnder)),
            DuelDayRow(day: 2, mine: Phrase(.duelsDayLevelWellUnder), theirs: Phrase(.duelsNotFinal)),
            DuelDayRow(day: 3, mine: Phrase(.duelsStillOpen), theirs: Phrase(.duelsNotFinal)),
        ])
        XCTAssertNil(model.loadingDays)
        let catalog = try Catalog.load()
        XCTAssertEqual(
            [TextKey.duelsDayLevelSmokeFree, .duelsDayLevelWellUnder, .duelsStillOpen, .duelsNotFinal].map { catalog.text($0.rawValue, "en") },
            ["Smoke-free", "Well under", "Still open", "Not final yet"]
        )

        await model.toggleDays(duelId: duelId(1))

        XCTAssertNil(model.days[duelId(1)])
    }

    @MainActor
    func test_FR_COMP_09_a_day_at_or_over_the_baseline_has_a_neutral_name() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [running(1)])
        phone.transport.on("POST", "/duels/show") { _ in
            Reply.json(["duel": running(1), "days": [["day": 1, "mine": "not_under", "theirs": "not_under"]]])
        }

        await model.toggleDays(duelId: duelId(1))

        XCTAssertEqual(model.days[duelId(1)]?.rows, [DuelDayRow(day: 1, mine: Phrase(.duelsDayLevelNotUnder), theirs: Phrase(.duelsDayLevelNotUnder))])
        XCTAssertEqual(DuelDayLevel.notUnder.nameKey, .duelsDayLevelNotUnder)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.duelsDayLevelNotUnder.rawValue, "en"), "Not under")
    }

    // A decided duel shows both results and the XP.

    @MainActor
    private func checkDecided(_ outcome: String, xp: Int, mine: Int, theirs: Int, title: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let (_, model, _) = try await openDuels(Phone(), [
            duel(1, [
                "status": "completed",
                "challenger": true,
                "startsOn": "2026-11-16",
                "endsOn": "2026-11-22",
                "mine": side(mine, smokeFreeDays: 2, checkIns: 7, countedDays: 7),
                "theirs": side(theirs, smokeFreeDays: 1, checkIns: 6, countedDays: 7),
                "outcome": .string(outcome),
                "xp": .number(Double(xp)),
            ]),
        ], file: file, line: line)

        let item = try XCTUnwrap(model.finished.first, file: file, line: line)
        XCTAssertEqual(item.title, Phrase(title, .text("Bob")), file: file, line: line)
        XCTAssertEqual(item.mine, Phrase(.duelsYouLess, .number(mine)), file: file, line: line)
        XCTAssertEqual(item.theirs, Phrase(.duelsTheyLess, .text("Bob"), .number(theirs)), file: file, line: line)
        XCTAssertEqual(item.xp, Phrase(.duelsXp, .number(xp)), file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_04_a_decided_duel_that_was_won_shows_both_results_and_the_XP() async throws {
        try await checkDecided("won", xp: 100, mine: 55, theirs: 30, title: .duelsWon)
    }

    @MainActor
    func test_FR_COMP_04_a_decided_duel_that_was_lost_shows_both_results_and_the_XP() async throws {
        try await checkDecided("lost", xp: 20, mine: 30, theirs: 55, title: .duelsLost)
    }

    @MainActor
    func test_FR_COMP_04_a_decided_duel_that_was_a_draw_shows_both_results_and_the_XP() async throws {
        try await checkDecided("draw", xp: 20, mine: 30, theirs: 30, title: .duelsDraw)
    }

    @MainActor
    func test_FR_COMP_03_a_duel_that_was_won_without_a_reduction_shows_no_reward_to_celebrate() async throws {
        let (_, model, _) = try await openDuels(Phone(), [
            duel(1, [
                "status": "completed",
                "mine": side(0, smokeFreeDays: 0, checkIns: 7, countedDays: 7),
                "theirs": side(-5, smokeFreeDays: 0, checkIns: 7, countedDays: 7),
                "outcome": "won",
                "xp": 0,
            ]),
        ])

        let item = try XCTUnwrap(model.finished.first)
        XCTAssertNil(item.xp)
        XCTAssertEqual(item.theirs, Phrase(.duelsTheyMore, .text("Bob"), .number(5)))
    }

    // A duel that ended without a result is listed as finished with what happened.

    @MainActor
    private func checkEnded(_ status: String, challenger: Bool, _ title: Phrase?, file: StaticString = #filePath, line: UInt = #line) async throws {
        let opponent: JSONValue = status == "cancelled" || status == "forfeited" ? .null : BOB_FRIEND
        let (_, model, _) = try await openDuels(Phone(), [duel(1, ["status": .string(status), "challenger": .bool(challenger), "opponent": opponent])], file: file, line: line)

        XCTAssertEqual(model.finished.map(\.title), title.map { [$0] } ?? [], file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_01_a_duel_that_is_declined_by_the_user_is_nothing_to_list() async throws {
        // What the user declined themself is nothing to list.
        try await checkEnded("declined", challenger: false, nil)
    }

    @MainActor
    func test_FR_COMP_01_an_own_challenge_that_was_declined_is_listed_as_finished_with_what_happened() async throws {
        try await checkEnded("declined", challenger: true, Phrase(.duelsDeclinedByThem, .text("Bob")))
    }

    @MainActor
    func test_FR_COMP_01_an_own_challenge_that_expired_is_listed_as_finished_with_what_happened() async throws {
        try await checkEnded("expired", challenger: true, Phrase(.duelsExpiredMine, .text("Bob")))
    }

    @MainActor
    func test_FR_COMP_01_a_challenge_to_the_user_that_expired_is_listed_as_finished_with_what_happened() async throws {
        try await checkEnded("expired", challenger: false, Phrase(.duelsExpiredTheirs, .text("Bob")))
    }

    @MainActor
    func test_FR_COMP_01_a_duel_that_was_cancelled_is_listed_as_finished_with_what_happened() async throws {
        try await checkEnded("cancelled", challenger: true, Phrase(.duelsCancelled))
    }

    @MainActor
    func test_FR_COMP_01_a_duel_that_was_forfeited_is_listed_as_finished_with_what_happened() async throws {
        try await checkEnded("forfeited", challenger: true, Phrase(.duelsForfeited))
    }

    @MainActor
    func test_the_duels_cannot_be_loaded_it_says_so_and_tries_again_when_asked() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("GET", "/duels") { _ in throw ConnectionLost() }
        phone.transport.on("GET", "/friends") { _ in throw ConnectionLost() }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(DuelsModel(app: app))

        await model.open()

        XCTAssertEqual(model.loadProblem, Phrase(.problemNoConnection))
        XCTAssertFalse(model.isLoaded)

        phone.givenDuels([running(1)])
        await model.tryAgain()

        XCTAssertEqual(model.running.map(\.title), [Phrase(.duelsAgainst, .text("Bob"))])
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_FR_I18N_01_the_duels_in_German() async throws {
        let (app, model, _) = try await openDuels(Phone(), [running(1), duel(2, ["opponent": CAROL_FRIEND])], language: .de)

        XCTAssertEqual(app.language, .de)
        let item = try XCTUnwrap(model.running.first)
        XCTAssertEqual(item.title, Phrase(.duelsAgainst, .text("Bob")))
        XCTAssertEqual(item.detail, Phrase(.duelsDates, .key(.duelsPeriod7), .text("30. November"), .text("6. Dezember 2026")))
        XCTAssertEqual(item.mine, Phrase(.duelsYouLess, .number(40)))
        XCTAssertEqual(item.standing, Phrase(.duelsAhead))
        XCTAssertEqual(model.incoming.map(\.name), [.text("Carol")])
        let catalog = try Catalog.load()
        let german = { (key: TextKey) in catalog.text(key.rawValue, "de") }
        XCTAssertEqual(german(.duelsTitle), "Duelle")
        XCTAssertEqual(german(.duelsRunningTitle), "Laufend")
        XCTAssertEqual(german(.duelsAgainst), "Gegen %@")
        XCTAssertEqual(german(.duelsDates), "%@, %@ bis %@")
        XCTAssertEqual(german(.duelsPeriod7), "1 Woche")
        XCTAssertEqual(german(.duelsYouLess), "Du: %lld\u{00A0}%% weniger")
        XCTAssertEqual(german(.duelsAhead), "Du liegst vorn.")
        XCTAssertEqual(german(.duelsAcceptName), "Duell mit %@ annehmen")
        // What is written on a button is part of its name (for somebody who speaks to the device).
        XCTAssertEqual(german(.duelsShowDays), "Tage zeigen")
        XCTAssertEqual(german(.duelsShowDaysName), "Tage zeigen: Duell mit %@")
    }

    @MainActor
    func test_NFR_09_while_one_answer_is_on_its_way_no_other_action_can_be_started_and_dropped() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [duel(1), duel(2, ["opponent": CAROL_FRIEND]), duel(3, ["challenger": true, "opponent": DAVE_FRIEND])])
        let gate = Gate()
        phone.transport.on("POST", "/duels/decline") { _ in
            await gate.wait()
            return Reply.noContent()
        }

        let declining = await whileOnItsWay({ await model.decline(duelId: duelId(1)) }, until: { phone.count("POST", "/duels/decline") == 1 })

        XCTAssertTrue(model.isBusy)
        XCTAssertEqual(model.working, .decline(duelId: duelId(1)))
        // Nothing else is sent (an unexpected request would fail the test).
        await model.accept(duelId: duelId(2))
        await model.decline(duelId: duelId(2))
        await model.withdraw(duelId: duelId(3))
        await model.challenge()
        XCTAssertEqual(phone.count("POST", "/duels/decline"), 1)
        XCTAssertEqual(phone.count("POST", "/duels/accept") + phone.count("POST", "/duels/cancel") + phone.count("POST", "/duels"), 0)

        await gate.open()
        await declining.value

        XCTAssertFalse(model.isBusy)
        XCTAssertEqual(model.incoming.map(\.duelId), [duelId(2)])
    }

    @MainActor
    func test_FR_COMP_01_a_duel_over_the_turn_of_the_year_says_both_years_and_a_finished_one_says_its_year() async throws {
        let (_, model, _) = try await openDuels(Phone(), [
            running(1, ["periodDays": 180, "startsOn": "2026-12-01", "endsOn": "2027-05-29"]),
            duel(2, ["status": "completed", "opponent": CAROL_FRIEND, "periodDays": 7, "startsOn": "2025-11-03", "endsOn": "2025-11-09", "outcome": "won", "xp": 100]),
        ])

        XCTAssertEqual(model.running.first?.detail, Phrase(.duelsDates, .key(.duelsPeriod180), .text("1 December 2026"), .text("29 May 2027")))
        XCTAssertEqual(model.finished.first?.detail, Phrase(.duelsDates, .key(.duelsPeriod7), .text("3 November"), .text("9 November 2025")))
    }

    // New.

    @MainActor
    func test_FR_COMP_08_the_model_holds_no_percentage_smoke_free_days_or_check_ins_of_the_friend_while_a_duel_runs() async throws {
        // A server that sends more than the contract allows, or the figures the screen leaves out on purpose.
        let (_, model, _) = try await openDuels(Phone(), [running(1, ["theirs": side(33, smokeFreeDays: 13, checkIns: 17, countedDays: 3)])])

        XCTAssertEqual(model.running.first?.theirs, Phrase(.duelsCounted, .text("Bob"), .number(3)))
        let numbers = held(by: model).numbers
        XCTAssertFalse(numbers.contains(33), "the friend's percentage is held")
        XCTAssertFalse(numbers.contains(13), "the friend's smoke-free days are held")
        XCTAssertFalse(numbers.contains(17), "the friend's check-ins are held")
    }
}
