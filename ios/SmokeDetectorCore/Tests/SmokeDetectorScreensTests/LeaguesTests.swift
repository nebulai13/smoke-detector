import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Leagues (HLD §6.2, slice 3c; SRS FR-COMP-06 to FR-COMP-08), ported from `web/src/app/leagues.test.tsx` in the same
// order (each case of an `it.each` a test of its own). While a period runs, of a friend only "ahead, level or behind"
// is shown: the app shows what the server gives and works nothing out about anybody.
//
// Adapted: the toggles (`aria-pressed`) are `kinds` and `kind`; "The one before" and "The current one" are `before()`
// and `current()` with `canGoBefore` and `canGoCurrent`; the dates are `announcement`; the rows' text is
// `StandingRow` (rank, name, facts, result: "2. You … 50 % less"); `aria-current` is `StandingRow.you`. A click whose
// answer is held is a `choose(_:)` that has not returned yet.

final class LeaguesTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)

    /// The dates of a period as the screen says them.
    private func dates(_ from: String, _ to: String) -> Phrase {
        Phrase(.leaguesDates, .text(from), .text(to))
    }

    @MainActor
    func test_the_main_menu_leads_to_the_leagues_and_the_week_is_shown_first() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenLeagues(["current": Reply.json(RUNNING_LEAGUE)])
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        app.show(.leagues)

        XCTAssertEqual(app.route, .leagues)
        XCTAssertEqual(app.route.menuEntry, .leagues)
        let model = try XCTUnwrap(LeaguesModel(app: app))
        await model.open()
        XCTAssertEqual(phone.leaguesAsked, ["?type=week&period=current"])
        XCTAssertFalse(model.rows.isEmpty)
        XCTAssertEqual(model.kinds, [.week, .month, .quarter, .halfYear, .xp])
        XCTAssertEqual(model.kinds.map(\.labelKey), [.leaguesWeek, .leaguesMonth, .leaguesQuarter, .leaguesHalfYear, .leaguesXpOfWeek])
        XCTAssertEqual(model.kind, .week)
    }

    @MainActor
    func test_FR_COMP_06_nobody_who_is_signed_out_sees_the_leagues() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()

        app.show(.leagues)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(LeaguesModel(app: app), "a leagues screen without an account")
        XCTAssertEqual(phone.transport.calls, [])
    }

    @MainActor
    func test_FR_COMP_08_a_running_league_shows_the_own_rank_and_percentage_and_of_friends_only_ahead_or_behind() async throws {
        let (_, model) = try await openLeagues(Phone())

        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))
        XCTAssertEqual(model.rows.count, 4)
        let counted = [Phrase(.leaguesSmokeFree, .number(1)), Phrase(.leaguesCheckIns, .number(2)), Phrase(.leaguesCounted, .number(2))]
        XCTAssertEqual(model.rows[0], StandingRow(userId: bob, name: "Bob", you: false, rank: nil, facts: counted, result: Phrase(.leaguesAhead)))
        XCTAssertEqual(model.rows[1], StandingRow(userId: idOf(KIM_IN_LEAGUE), name: nil, you: true, rank: Phrase(.leaguesRank, .number(2)), facts: counted, result: Phrase(.leaguesLess, .number(50))))
        XCTAssertEqual(model.rows[2].name, "Carol")
        XCTAssertEqual(model.rows[2].result, Phrase(.leaguesBehind))
        XCTAssertEqual(model.rows[3].name, "Dave")
        XCTAssertEqual(model.rows[3].facts, [])
        XCTAssertEqual(model.rows[3].result, Phrase(.leaguesNoDayYet))
        // Of a friend no rank and no percentage while it runs.
        XCTAssertEqual(model.rows.filter { !$0.you }.compactMap(\.rank), [])
        XCTAssertEqual(model.note, Phrase(.leaguesRunning))
        let catalog = try Catalog.load()
        XCTAssertEqual(
            catalog.text(TextKey.leaguesRunning.rawValue, "en"),
            "This league is still running. Of your friends you see who is ahead, over the days that are final for both of you."
        )
        XCTAssertEqual(catalog.text(TextKey.leaguesAhead.rawValue, "en"), "ahead of you")
        XCTAssertEqual(catalog.text(TextKey.leaguesLess.rawValue, "en"), "%lld %% less")
    }

    @MainActor
    func test_FR_COMP_08_a_friend_who_is_level_is_said_to_be_level_and_an_own_entry_without_a_day_says_so() async throws {
        let current = league(["entries": [entry(KIM_IN_LEAGUE, ["you": true, "rank": 1, "reductionPercent": 0]), entry(BOB_FRIEND, ["standing": "level"])]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.count, 2)
        XCTAssertEqual(model.rows[1].name, "Bob")
        XCTAssertEqual(model.rows[1].result, Phrase(.leaguesLevel))
        XCTAssertEqual(model.rows[0].result, Phrase(.leaguesLess, .number(0)))
    }

    @MainActor
    func test_FR_COMP_06_more_smoked_than_the_baseline_is_said_without_a_minus_sign() async throws {
        let current = league(["entries": [entry(KIM_IN_LEAGUE, ["you": true, "rank": 1, "reductionPercent": -8])]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.first?.result, Phrase(.leaguesMore, .number(8)))
    }

    @MainActor
    func test_FR_COMP_08_a_final_league_shows_the_ranks_the_percentages_that_are_there_and_what_the_user_won() async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone, ["current": Reply.json(RUNNING_LEAGUE), "2026-W46": Reply.json(FINAL_LEAGUE)])

        await model.before()

        XCTAssertEqual(model.announcement, dates("9 November", "15 November 2026"))
        XCTAssertEqual(phone.leaguesAsked, ["?type=week&period=current", "?type=week&period=2026-W46"])
        XCTAssertEqual(model.rows.map(\.rank), [Phrase(.leaguesRank, .number(1)), Phrase(.leaguesRank, .number(2)), Phrase(.leaguesRank, .number(3)), nil])
        XCTAssertEqual(model.rows.map(\.name), ["Bob", nil, "Carol", "Dave"])
        XCTAssertEqual(model.rows.map(\.result), [
            Phrase(.leaguesLess, .number(62)),
            Phrase(.leaguesLess, .number(50)),
            Phrase(.leaguesTooFewDays),
            Phrase(.leaguesNoDayCounted),
        ])
        XCTAssertEqual(model.award, Phrase(.leaguesAward, .text("2nd"), .number(3), .number(100)))
        XCTAssertNil(model.note)
        XCTAssertTrue(model.canGoCurrent)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.leaguesAward.rawValue, "en"), "You finished %@ of %lld and earned %lld XP.")

        // And back to the running one.
        await model.current()
        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))
    }

    // The award is said in words.

    @MainActor
    private func checkAward(rank: Int, participants: Int, xp: Int, _ words: Phrase, file: StaticString = #filePath, line: UInt = #line) async throws {
        let current = FINAL_LEAGUE.merging(["award": ["rank": .number(Double(rank)), "participants": .number(Double(participants)), "xp": .number(Double(xp))]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)], file: file, line: line)

        XCTAssertEqual(model.award, words, file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_08_the_award_1st_of_4_with_150_XP_is_said_as_you_finished_1st_of_4_and_earned_150_XP() async throws {
        try await checkAward(rank: 1, participants: 4, xp: 150, Phrase(.leaguesAward, .text("1st"), .number(4), .number(150)))
    }

    @MainActor
    func test_FR_COMP_08_the_award_3rd_of_5_with_50_XP_is_said_as_you_finished_3rd_of_5_and_earned_50_XP() async throws {
        try await checkAward(rank: 3, participants: 5, xp: 50, Phrase(.leaguesAward, .text("3rd"), .number(5), .number(50)))
    }

    @MainActor
    func test_FR_COMP_08_the_award_4th_of_5_without_XP_is_said_as_you_finished_4th_of_5() async throws {
        try await checkAward(rank: 4, participants: 5, xp: 0, Phrase(.leaguesAwardNoXp, .text("4th"), .number(5)))
    }

    @MainActor
    func test_FR_COMP_08_the_award_1st_of_2_without_XP_is_said_as_you_finished_1st_of_2() async throws {
        try await checkAward(rank: 1, participants: 2, xp: 0, Phrase(.leaguesAwardNoXp, .text("1st"), .number(2)))
    }

    @MainActor
    func test_FR_COMP_08_the_award_11th_of_12_without_XP_is_said_as_you_finished_11th_of_12() async throws {
        try await checkAward(rank: 11, participants: 12, xp: 0, Phrase(.leaguesAwardNoXp, .text("11th"), .number(12)))
    }

    @MainActor
    func test_FR_COMP_08_the_award_22nd_of_30_without_XP_is_said_as_you_finished_22nd_of_30() async throws {
        try await checkAward(rank: 22, participants: 30, xp: 0, Phrase(.leaguesAwardNoXp, .text("22nd"), .number(30)))
    }

    // A league of another type is asked for by its type, and the one before by its key.

    @MainActor
    private func checkType(_ kind: LeagueKind, _ type: String, startsOn: String, endsOn: String, period: String, before: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone, file: file, line: line)
        phone.transport.on("GET", "/leagues") { request in
            let asked = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "type" }?.value ?? ""
            return Reply.json(RUNNING_LEAGUE.merging(["type": .string(asked), "startsOn": .string(startsOn), "endsOn": .string(endsOn), "period": .string(period)]))
        }

        await model.choose(kind)

        XCTAssertTrue(phone.leaguesAsked.contains("?type=\(type)&period=current"), "asked: \(phone.leaguesAsked)", file: file, line: line)
        XCTAssertEqual(model.kind, kind, file: file, line: line)
        XCTAssertTrue(model.canGoBefore, file: file, line: line)

        await model.before()

        XCTAssertEqual(phone.leaguesAsked.last, "?type=\(type)&period=\(before)", file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_06_the_Month_league_is_asked_for_by_its_type_and_the_one_before_by_its_key() async throws {
        try await checkType(.month, "month", startsOn: "2026-11-01", endsOn: "2026-11-30", period: "2026-11", before: "2026-10")
    }

    @MainActor
    func test_FR_COMP_06_the_Quarter_league_is_asked_for_by_its_type_and_the_one_before_by_its_key() async throws {
        try await checkType(.quarter, "quarter", startsOn: "2026-10-01", endsOn: "2026-12-31", period: "2026-Q4", before: "2026-Q3")
    }

    @MainActor
    func test_FR_COMP_06_the_Half_year_league_is_asked_for_by_its_type_and_the_one_before_by_its_key() async throws {
        try await checkType(.halfYear, "half_year", startsOn: "2026-07-01", endsOn: "2026-12-31", period: "2026-H2", before: "2026-H1")
    }

    // The week before the one that starts on a day.

    @MainActor
    private func checkWeekBefore(_ startsOn: String, _ before: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("GET", "/leagues") { _ in Reply.json(RUNNING_LEAGUE.merging(["startsOn": .string(startsOn)])) }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(LeaguesModel(app: app), file: file, line: line)
        await model.open()

        await model.before()

        XCTAssertEqual(phone.leaguesAsked, ["?type=week&period=current", "?type=week&period=\(before)"], file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_06_the_week_before_the_one_that_starts_on_2026_11_16_is_2026_W46() async throws {
        try await checkWeekBefore("2026-11-16", "2026-W46")
    }

    @MainActor
    func test_FR_COMP_06_the_week_before_the_one_that_starts_on_2027_01_04_is_2026_W53() async throws {
        // The first ISO week of 2027 begins on 4 January: the week before is the 53rd of 2026.
        try await checkWeekBefore("2027-01-04", "2026-W53")
    }

    @MainActor
    func test_FR_COMP_06_the_week_before_the_one_that_starts_on_2025_12_29_is_2025_W52() async throws {
        // The first ISO week of 2026 begins on 29 December 2025: the week before is the 52nd of 2025.
        try await checkWeekBefore("2025-12-29", "2025-W52")
    }

    @MainActor
    func test_FR_COMP_06_the_week_before_the_one_that_starts_on_2026_01_05_is_2026_W01() async throws {
        try await checkWeekBefore("2026-01-05", "2026-W01")
    }

    @MainActor
    func test_FR_COMP_06_a_period_that_has_not_begun_for_the_user_says_so_and_the_way_back_stays() async throws {
        let (_, model) = try await openLeagues(Phone())
        XCTAssertFalse(model.rows.isEmpty)

        // No league before this one: the server answers `league_not_found`.
        await model.before()

        XCTAssertEqual(model.announcement, Phrase(.leaguesNotFound))
        XCTAssertNil(model.loadProblem)
        XCTAssertEqual(model.rows, [])
        XCTAssertTrue(model.canGoCurrent)
        XCTAssertFalse(model.canGoBefore)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.leaguesNotFound.rawValue, "en"), "There is no league for you in this period.")

        await model.current()
        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))
    }

    @MainActor
    func test_FR_COMP_07_the_XP_of_the_week_are_a_ranking_of_their_own() async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone)
        XCTAssertFalse(model.rows.isEmpty)
        phone.transport.on("GET", "/leagues/xp") { _ in
            Reply.json([
                "period": "2026-W47",
                "startsOn": "2026-11-16",
                "endsOn": "2026-11-22",
                "entries": [
                    ["rank": 1, "user": BOB_FRIEND, "you": false, "xp": 1320],
                    ["rank": 2, "user": KIM_IN_LEAGUE, "you": true, "xp": 140],
                    ["rank": 2, "user": CAROL_FRIEND, "you": false, "xp": 140],
                ],
            ])
        }

        await model.choose(.xp)

        XCTAssertEqual(model.rows.map(\.rank), [Phrase(.leaguesRank, .number(1)), Phrase(.leaguesRank, .number(2)), Phrase(.leaguesRank, .number(2))])
        XCTAssertEqual(model.rows.map(\.name), ["Bob", nil, "Carol"])
        XCTAssertEqual(model.rows.map(\.result), [Phrase(.leaguesXp, .number(1320)), Phrase(.leaguesXp, .number(140)), Phrase(.leaguesXp, .number(140))])
        XCTAssertEqual(model.kind, .xp)
        // The XP are those of the running week: there is no "one before".
        XCTAssertFalse(model.canGoBefore)
        XCTAssertEqual(model.note, Phrase(.leaguesXpNote))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.leaguesXpNote.rawValue, "en"), "XP say how active somebody was, not how much they smoked.")
    }

    @MainActor
    func test_the_league_cannot_be_loaded_it_says_so_and_tries_again_when_asked() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("GET", "/leagues") { _ in throw ConnectionLost() }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(LeaguesModel(app: app))

        await model.open()

        XCTAssertEqual(model.loadProblem, Phrase(.problemNoConnection))
        XCTAssertEqual(model.rows, [])

        phone.givenLeagues(["current": Reply.json(RUNNING_LEAGUE)])
        await model.tryAgain()

        XCTAssertFalse(model.rows.isEmpty)
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_FR_COMP_06_the_answer_to_an_earlier_click_does_not_replace_the_league_that_was_asked_for_last() async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone)
        let gate = Gate()
        phone.transport.on("GET", "/leagues") { request in
            let type = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "type" }?.value
            if type == "month" {
                await gate.wait()
                return Reply.json(RUNNING_LEAGUE.merging(["type": "month", "period": "2026-11", "startsOn": "2026-11-01", "endsOn": "2026-11-30"]))
            }
            return Reply.json(type == "quarter" ? RUNNING_LEAGUE.merging(["type": "quarter", "period": "2026-Q4", "startsOn": "2026-10-01", "endsOn": "2026-12-31"]) : RUNNING_LEAGUE)
        }

        let month = await whileOnItsWay({ await model.choose(.month) }, until: { phone.leaguesAsked.contains("?type=month&period=current") })
        await model.choose(.quarter)
        XCTAssertEqual(model.announcement, dates("1 October", "31 December 2026"))
        await gate.open()
        await month.value

        XCTAssertEqual(model.announcement, dates("1 October", "31 December 2026"))
        XCTAssertEqual(model.kind, .quarter)
    }

    @MainActor
    func test_FR_I18N_01_the_leagues_in_German() async throws {
        let (app, model) = try await openLeagues(Phone(), language: .de)

        XCTAssertEqual(app.language, .de)
        XCTAssertEqual(model.rows.map(\.result).prefix(3), [Phrase(.leaguesAhead), Phrase(.leaguesLess, .number(50)), Phrase(.leaguesBehind)])
        XCTAssertEqual(model.rows[1].rank, Phrase(.leaguesRank, .number(2)))
        XCTAssertEqual(model.announcement, dates("16. November", "22. November 2026"))
        XCTAssertEqual(model.kind, .week)
        let catalog = try Catalog.load()
        let german = { (key: TextKey) in catalog.text(key.rawValue, "de") }
        XCTAssertEqual(german(.leaguesTitle), "Ligen")
        XCTAssertEqual(german(.leaguesStandings), "Stand")
        XCTAssertEqual(german(.leaguesAhead), "vor dir")
        XCTAssertEqual(german(.leaguesBehind), "hinter dir")
        XCTAssertEqual(german(.leaguesYou), "Du")
        XCTAssertEqual(german(.leaguesLess), "%lld %% weniger")
        XCTAssertEqual(german(.leaguesDates), "%@ bis %@")
        XCTAssertEqual(german(.leaguesWeek), "Woche")
    }
}
