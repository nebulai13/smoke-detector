import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What the audit of the leagues screen found (3 December 2026), ported from `web/src/app/leagues.audit.test.tsx` in
// the same order: a past period without its year, results that are not announced, a friend's rank that only the
// server kept away, and cases without a test.
//
// Adapted: the two tests of the live region (NFR-09) keep their model part: what the region says is ONE property,
// `announcement` (nothing while the league is on its way, then the dates; or that there is no league), so the view can
// show it in one place that is there from the start; that the view announces it is a hand check. The link "Add friends"
// is `app.show(.friends)`.
// New: the model holds no rank or percentage of a friend while the league runs, even when the server sent one.

final class LeaguesAuditTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)

    private func dates(_ from: String, _ to: String) -> Phrase {
        Phrase(.leaguesDates, .text(from), .text(to))
    }

    @MainActor
    func test_FR_COMP_06_a_period_says_its_year_and_both_years_when_it_crosses_one() async throws {
        let (_, model) = try await openLeagues(Phone(), [
            "current": Reply.json(league(["period": "2027-W01", "startsOn": "2027-01-04", "endsOn": "2027-01-10"])),
            "2026-W53": Reply.json(league(["period": "2026-W53", "startsOn": "2026-12-28", "endsOn": "2027-01-03", "final": true])),
        ])
        XCTAssertEqual(model.announcement, dates("4 January", "10 January 2027"))

        await model.before()

        XCTAssertEqual(model.announcement, dates("28 December 2026", "3 January 2027"))
    }

    @MainActor
    func test_FR_COMP_08_a_period_that_is_over_and_has_no_final_result_is_not_called_running() async throws {
        // The server calls a league final only when a result is stored for the user: a week before the user's first
        // day, or one whose result is still being worked out, stays "not final" although it is over.
        let (_, model) = try await openLeagues(Phone(), [
            "current": Reply.json(league()),
            "2026-W46": Reply.json(league(["period": "2026-W46", "startsOn": "2026-11-09", "endsOn": "2026-11-15", "final": false])),
        ])
        XCTAssertEqual(model.note, Phrase(.leaguesRunning))

        await model.before()

        XCTAssertEqual(model.announcement, dates("9 November", "15 November 2026"))
        XCTAssertEqual(model.note, Phrase(.leaguesOverNotFinal))
        let catalog = try Catalog.load()
        XCTAssertEqual(
            catalog.text(TextKey.leaguesOverNotFinal.rawValue, "en"),
            "This period is over. There is no final result for you: it is still being worked out, or you were not in it."
        )
    }

    @MainActor
    func test_FR_I18N_01_the_years_in_German() async throws {
        let (_, model) = try await openLeagues(
            Phone(),
            ["current": Reply.json(league(["period": "2026-W53", "startsOn": "2026-12-28", "endsOn": "2027-01-03"]))],
            language: .de
        )

        XCTAssertEqual(model.announcement, dates("28. Dezember 2026", "3. Januar 2027"))
    }

    @MainActor
    func test_NFR_09_which_period_is_shown_is_one_property_that_says_nothing_while_the_league_is_on_its_way() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let gate = Gate()
        phone.transport.on("GET", "/leagues") { _ in
            await gate.wait()
            return Reply.json(league())
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(LeaguesModel(app: app))

        let opening = await whileOnItsWay({ await model.open() }, until: { !phone.leaguesAsked.isEmpty })

        XCTAssertTrue(model.loading)
        XCTAssertNil(model.announcement)
        XCTAssertEqual(model.rows, [])
        await gate.open()
        await opening.value

        XCTAssertFalse(model.loading)
        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))
    }

    @MainActor
    func test_NFR_09_a_period_without_a_league_is_said_by_the_same_property() async throws {
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(league())])
        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))

        await model.before()

        XCTAssertEqual(model.announcement, Phrase(.leaguesNotFound))
    }

    @MainActor
    func test_FR_COMP_08_a_rank_or_a_percentage_of_a_friend_in_a_running_league_is_not_shown_even_if_the_server_sent_one() async throws {
        let current = league(["entries": [
            entry(KIM_IN_LEAGUE, ["you": true, "rank": 2, "reductionPercent": 50]),
            entry(BOB_FRIEND, ["standing": "ahead", "rank": 1, "reductionPercent": 77]),
        ]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.count, 2)
        XCTAssertEqual(model.rows[1].name, "Bob")
        XCTAssertEqual(model.rows[1].result, Phrase(.leaguesAhead))
        XCTAssertNil(model.rows[1].rank)
    }

    @MainActor
    func test_FR_COMP_08_an_own_entry_without_a_day_says_so_running_and_final() async throws {
        var ownFields: [String: JSONValue] = ["you": true]
        ownFields.merge(NO_DAY) { $1 }
        let own = entry(KIM_IN_LEAGUE, ownFields)
        let (_, model) = try await openLeagues(Phone(), [
            "current": Reply.json(league(["entries": [own, entry(BOB_FRIEND)]])),
            "2026-W46": Reply.json(league([
                "period": "2026-W46", "startsOn": "2026-11-09", "endsOn": "2026-11-15", "final": true,
                "entries": [entry(BOB_FRIEND, ["rank": 1, "reductionPercent": 10]), own],
            ])),
        ])
        XCTAssertEqual(model.rows.count, 2)
        XCTAssertTrue(model.rows[0].you)
        XCTAssertEqual(model.rows[0].result, Phrase(.leaguesNoDayYet))
        XCTAssertEqual(model.rows[1].result, Phrase(.leaguesNotCompared))

        await model.before()

        XCTAssertEqual(model.announcement, dates("9 November", "15 November 2026"))
        XCTAssertTrue(model.rows[1].you)
        XCTAssertEqual(model.rows[1].result, Phrase(.leaguesNoDayCounted))
    }

    @MainActor
    func test_FR_COMP_06_alone_in_a_league_the_way_to_the_friends_is_offered() async throws {
        let current = league(["entries": [entry(KIM_IN_LEAGUE, ["you": true, "rank": 1, "reductionPercent": 50])]])
        let (app, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.count, 1)
        XCTAssertTrue(model.alone)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.leaguesAlone.rawValue, "en"), "Nobody to compare with yet.")
        XCTAssertEqual(catalog.text(TextKey.leaguesAddFriends.rawValue, "en"), "Add friends")

        app.show(.friends)
        XCTAssertEqual(app.route, .friends)
    }

    @MainActor
    func test_FR_COMP_06_with_a_friend_in_the_league_nothing_is_said_about_adding_friends() async throws {
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(league())])

        XCTAssertEqual(model.rows.count, 2)
        XCTAssertFalse(model.alone)
    }

    @MainActor
    private func checkPlanRequired(_ language: Language, _ words: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.problem(409, "plan_required")], language: language, file: file, line: line)

        XCTAssertEqual(model.loadProblem, Phrase(.leaguesProblemPlanRequired), file: file, line: line)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.leaguesProblemPlanRequired.rawValue, language.rawValue), words, file: file, line: line)
    }

    @MainActor
    func test_FR_COMP_06_without_a_plan_the_league_says_what_is_missing_en() async throws {
        try await checkPlanRequired(.en, "Set up your plan first: a league needs it.")
    }

    @MainActor
    func test_FR_COMP_06_without_a_plan_the_league_says_what_is_missing_de() async throws {
        try await checkPlanRequired(.de, "Richte zuerst deinen Plan ein: Eine Liga braucht ihn.")
    }

    @MainActor
    func test_FR_COMP_07_the_XP_of_the_week_cannot_be_loaded_it_says_so_and_tries_the_XP_again_when_asked() async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone, ["current": Reply.json(league())])
        XCTAssertFalse(model.rows.isEmpty)
        let fail = Locked(true)
        phone.transport.on("GET", "/leagues/xp") { _ in
            fail.value
                ? Reply.problem(503, "service_unavailable")
                : Reply.json(["period": "2026-W47", "startsOn": "2026-11-16", "endsOn": "2026-11-22", "entries": [["rank": 1, "user": KIM_IN_LEAGUE, "you": true, "xp": 140]]])
        }

        await model.choose(.xp)

        XCTAssertEqual(model.loadProblem, Phrase(.problemServer))
        XCTAssertEqual(model.rows, [])

        fail.value = false
        await model.tryAgain()

        XCTAssertEqual(model.rows.map(\.rank), [Phrase(.leaguesRank, .number(1))])
        XCTAssertEqual(model.rows.map(\.you), [true])
        XCTAssertEqual(model.rows.map(\.result), [Phrase(.leaguesXp, .number(140))])
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_FR_COMP_06_a_late_failure_of_an_earlier_click_does_not_replace_the_league_that_was_asked_for_last() async throws {
        let phone = Phone()
        let (_, model) = try await openLeagues(phone, ["current": Reply.json(league())])
        XCTAssertEqual(model.announcement, dates("16 November", "22 November 2026"))
        let gate = Gate()
        phone.transport.on("GET", "/leagues") { request in
            let type = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "type" }?.value
            if type == "month" {
                await gate.wait()
                return Reply.problem(503, "service_unavailable")
            }
            return Reply.json(type == "quarter" ? league(["type": "quarter", "period": "2026-Q4", "startsOn": "2026-10-01", "endsOn": "2026-12-31"]) : league())
        }

        let month = await whileOnItsWay({ await model.choose(.month) }, until: { phone.leaguesAsked.contains("?type=month&period=current") })
        await model.choose(.quarter)
        XCTAssertEqual(model.announcement, dates("1 October", "31 December 2026"))
        await gate.open()
        await month.value

        XCTAssertNil(model.loadProblem)
        XCTAssertEqual(model.announcement, dates("1 October", "31 December 2026"))
    }

    // New.

    @MainActor
    func test_FR_COMP_08_the_model_holds_no_rank_or_percentage_of_a_friend_while_the_league_runs() async throws {
        let current = league(["entries": [
            entry(KIM_IN_LEAGUE, ["you": true, "rank": 2, "reductionPercent": 50]),
            entry(BOB_FRIEND, ["standing": "ahead", "rank": 1, "reductionPercent": 77]),
        ]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.map(\.result), [Phrase(.leaguesLess, .number(50)), Phrase(.leaguesAhead)])
        XCTAssertFalse(held(by: model).numbers.contains(77), "the friend's percentage is held")
    }
}
