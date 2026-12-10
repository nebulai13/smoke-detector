import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Badges and health milestones (HLD §6.2, slice 4; SRS FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04, NFR-03), ported from
// `web/src/app/progress.test.tsx`, one test per web test in the same order. The device's clock is `PROGRESS_NOW` (the
// web's `vi.setSystemTime`), given to the model; the account's zone is Vienna.
//
// Adapted:
// - A region is a part of the model (`badges…`, `health…`), an alert is its problem, a heading the card's key.
// - "the next visit" is a new `ProgressModel` over the same device memory (`FakeDeviceDefaults`); "the user left the
//   screen" is `close()`; `cleanup()` and a new `renderApp` are a new `AppModel` on the same phone.
// - NFR-09 "Try again that fails again does not drop the keyboard": the focus is the view's (hand check); what the
//   model must do is kept: the problem is said again and "Try again" stays.
// - The order on the page (the disclaimer before the milestones) is the view's: what the model can say is checked
//   (no word of the milestones speaks of "your" body).

final class ProgressTests: XCTestCase {
    private let allBadgeNames = [
        "First check-in", "First smoke-free day", "7-day check-in streak", "30-day check-in streak", "100-day check-in streak",
        "365-day check-in streak", "7 days under the limit", "30 days under the limit", "Limit halved", "Target reached",
        "First duel won", "Five duels won", "League champion of the week", "League champion of the month",
        "League champion of the quarter", "League champion of the half-year", "Cheerleader",
    ]

    @MainActor
    func test_the_main_menu_leads_to_the_progress_screen() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenProgress()
        let app = phone.app()
        await app.start()

        app.show(.more)
        XCTAssertEqual(MoreModel.entries.map(\.route).dropFirst().first, .progress)
        app.show(.progress)

        XCTAssertEqual(app.route, .progress)
        XCTAssertEqual(app.route.menuEntry, .more)
        XCTAssertEqual(try words([.progressScreenTitle]), ["Progress"])
    }

    @MainActor
    func test_FR_GAME_08_nobody_who_is_signed_out_sees_the_badges() async {
        let phone = Phone()
        let app = phone.app()
        await app.start()

        app.show(.progress)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(ProgressModel(app: app, shownBadges: FakeDeviceDefaults()))
    }

    // MARK: badges

    @MainActor
    func test_FR_GAME_08_all_seventeen_badges_are_there_by_name_and_before_the_first_one_none_is_earned() async throws {
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertEqual(model.badges.map(\.key), BadgeKey.allCases)
        XCTAssertEqual(try words(model.badges.map(\.name)), allBadgeNames)
        XCTAssertEqual(model.earnedCount, Phrase(.progressScreenEarnedCount, .number(0), .number(17)))
        XCTAssertEqual(try words(Phrase(.progressScreenEarnedCount, .number(0), .number(17))), "0 of 17 earned")
        XCTAssertEqual(Set(model.badges.map(\.state)), [Phrase(.progressScreenNotYet)])
    }

    @MainActor
    func test_FR_GAME_08_a_badge_the_user_holds_says_when_it_was_earned_in_the_time_zone_of_the_account() async throws {
        // 23:30 UTC on 30 November is 1 December in Vienna.
        let (_, model, _) = try await openProgress(Phone(), badges: [
            earned("first_check_in", "2026-11-22T10:00:00Z"),
            earned("check_in_streak_7", "2026-11-30T23:30:00Z"),
        ])

        XCTAssertEqual(model.earnedCount, Phrase(.progressScreenEarnedCount, .number(2), .number(17)))
        XCTAssertEqual(model.badges[0].state, Phrase(.progressScreenEarnedOn, .text("22 November 2026")))
        XCTAssertEqual(model.badges[2].state, Phrase(.progressScreenEarnedOn, .text("1 December 2026")))
        XCTAssertEqual(model.badges[1].state, Phrase(.progressScreenNotYet))
        XCTAssertEqual(try words(model.badges[0].state), "Earned on 22 November 2026")
    }

    @MainActor
    func test_FR_GAME_08_it_says_when_a_badge_is_awarded_so_that_nobody_waits_for_one_right_after_a_check_in() async throws {
        _ = try await openProgress(Phone())

        XCTAssertEqual(try words([.progressScreenWhenAwarded]), ["A badge is awarded when what earns it is final: a day 48 hours after it ended, a duel when it is decided, a league when its ranks are stored."])
    }

    @MainActor
    func test_FR_GAME_08_every_badge_says_what_it_is_for() async throws {
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertEqual(model.badges.map(\.about), BadgeKey.allCases.map(\.aboutKey))
        XCTAssertEqual(model.badges.map(\.about.rawValue), BadgeKey.allCases.map { "badges.about.\($0.rawValue)" })
        XCTAssertEqual(try words([model.badges[0].about, model.badges[8].about, model.badges[16].about]), [
            "Your first day checked in.",
            "A checked-in day kept at half of your first limit, or less.",
            "50 reactions sent to friends.",
        ])
    }

    @MainActor
    func test_FR_GAME_08_a_badge_this_version_does_not_know_is_left_out_and_not_counted() async throws {
        let (_, model, _) = try await openProgress(Phone(), badges: [
            earned("first_check_in", "2026-11-22T10:00:00Z"),
            earned("moon_landing", "2026-11-23T10:00:00Z"),
        ])

        XCTAssertEqual(model.badges.count, 17)
        XCTAssertEqual(model.earnedCount, Phrase(.progressScreenEarnedCount, .number(1), .number(17)))
    }

    @MainActor
    func test_FR_GAME_06_a_badge_that_was_not_shown_before_is_celebrated_and_marked_as_new() async throws {
        let (_, model, _) = try await openProgress(Phone(), badges: [earned("first_check_in", "2026-11-22T10:00:00Z")])

        XCTAssertEqual(model.celebration, [Phrase(.progressScreenNewBadge, .key(.badgeFirstCheckIn))])
        XCTAssertEqual(try words(model.celebration[0]), "New badge: First check-in")
        XCTAssertEqual(try words([.progressScreenNewBadgeLabel]), ["New badge"])
        XCTAssertTrue(model.badges[0].isNew)
        XCTAssertFalse(model.badges[1].isNew)
    }

    @MainActor
    func test_FR_GAME_06_on_the_next_visit_a_badge_that_was_shown_is_not_celebrated_again_and_a_new_one_is() async throws {
        let phone = Phone()
        let memory = FakeDeviceDefaults()
        let first = try await openProgress(phone, badges: [earned("first_check_in", "2026-11-22T10:00:00Z")], shown: memory).1
        XCTAssertEqual(first.celebration.count, 1)
        first.close()

        let second = try await openProgress(phone, badges: [earned("first_check_in", "2026-11-22T10:00:00Z")], shown: memory).1
        XCTAssertEqual(second.celebration, [])
        second.close()

        let third = try await openProgress(phone, badges: [
            earned("first_check_in", "2026-11-22T10:00:00Z"),
            earned("first_duel_won", "2026-12-01T10:00:00Z"),
        ], shown: memory).1
        XCTAssertEqual(third.celebration, [Phrase(.progressScreenNewBadge, .key(.badgeFirstDuelWon))])
    }

    @MainActor
    func test_FR_GAME_06_on_a_device_that_has_shown_nothing_yet_only_the_badges_of_the_last_14_days_are_new() async throws {
        let (_, model, _) = try await openProgress(Phone(), badges: [
            earned("first_check_in", "2026-10-01T10:00:00Z"),
            earned("check_in_streak_7", "2026-11-18T11:59:00Z"),
            earned("first_duel_won", "2026-11-18T12:01:00Z"),
        ])

        XCTAssertEqual(model.celebration, [Phrase(.progressScreenNewBadge, .key(.badgeFirstDuelWon))])
        XCTAssertFalse(model.badges[0].isNew)
        XCTAssertTrue(model.badges[10].isNew)
    }

    @MainActor
    func test_FR_GAME_06_a_badge_whose_answer_arrived_after_the_user_left_the_screen_was_not_shown_and_is_celebrated_at_the_next_visit() async throws {
        let phone = Phone()
        let memory = FakeDeviceDefaults()
        phone.givenSomebodyIsSignedIn()
        phone.givenProgress()
        let gate = Gate()
        phone.transport.on("GET", "/me/badges") { _ in
            await gate.wait()
            return Reply.json(["badges": [earned("first_check_in", "2026-11-22T10:00:00Z")]])
        }
        let app = phone.app()
        await app.start()
        let leaving = try XCTUnwrap(ProgressModel(app: app, shownBadges: memory, now: { PROGRESS_NOW }))
        let opening = await whileOnItsWay({ await leaving.open() }, until: { phone.count("GET", "/me/badges") == 1 })
        leaving.close()
        await gate.open()
        await opening.value
        XCTAssertEqual(memory.shown(of: anna), [])

        let (_, again, _) = try await openProgress(phone, badges: [earned("first_check_in", "2026-11-22T10:00:00Z")], shown: memory)

        XCTAssertEqual(again.celebration, [Phrase(.progressScreenNewBadge, .key(.badgeFirstCheckIn))])
    }

    @MainActor
    func test_NFR_03_logging_out_leaves_nothing_about_the_accounts_badges_on_the_device() async throws {
        let phone = Phone()
        let memory = FakeDeviceDefaults()
        phone.givenADashboard()
        phone.givenProgress(badges: [earned("first_check_in", "2026-11-22T10:00:00Z")])
        let app = AppModel(services: phone.services(), lastAccount: phone.lastAccount, accountData: memory, language: .en, timeZone: "Europe/Vienna")
        await app.start()
        let progress = try XCTUnwrap(ProgressModel(app: app, shownBadges: memory, now: { PROGRESS_NOW }))
        await progress.open()
        XCTAssertEqual(progress.celebration.count, 1)
        XCTAssertEqual(memory.accounts, [anna])
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        app.show(.home)
        let dashboard = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await dashboard.open()
        await dashboard.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(memory.accounts, [], "the badges shown to the account are left on the device")
    }

    @MainActor
    func test_NFR_09_try_again_that_fails_again_says_so_again_and_stays_offered() async throws {
        let (_, model, _) = try await openProgress(Phone(), badgeAnswer: Reply.problem(503, "service_unavailable"))
        XCTAssertEqual(model.badgesProblem, [Phrase(.progressScreenBadgesFailed), Phrase(.problemServer)])

        await model.tryAgainBadges()

        XCTAssertEqual(model.badgesProblem, [Phrase(.progressScreenBadgesFailed), Phrase(.problemServer)])
        XCTAssertFalse(model.badgesLoaded)
    }

    @MainActor
    func test_FR_GAME_06_what_was_shown_is_remembered_for_each_account_by_itself() async throws {
        let memory = FakeDeviceDefaults()
        for id in [anna, bob] {
            let phone = Phone()
            phone.givenSomebodyIsSignedIn(member(id: id))
            phone.givenProgress(badges: [earned("first_check_in", "2026-11-22T10:00:00Z")])
            let app = phone.app()
            await app.start()
            let model = try XCTUnwrap(ProgressModel(app: app, shownBadges: memory, now: { PROGRESS_NOW }))
            await model.open()

            XCTAssertEqual(model.celebration.count, 1, "not celebrated for \(id)")
        }
        XCTAssertEqual(memory.accounts, [anna, bob].sorted())
    }

    @MainActor
    func test_FR_GAME_08_badges_that_cannot_be_loaded_say_so_and_the_health_milestones_are_there_all_the_same() async throws {
        let (_, model, server) = try await openProgress(Phone(), badgeAnswer: Reply.problem(503, "service_unavailable"))

        XCTAssertEqual(model.badgesProblem.first, Phrase(.progressScreenBadgesFailed))
        XCTAssertTrue(model.healthLoaded)
        XCTAssertEqual(model.milestones.count, 8)

        server.setBadges([])
        await model.tryAgainBadges()

        XCTAssertTrue(model.badgesLoaded)
        XCTAssertEqual(model.badgesProblem, [])
        XCTAssertEqual(model.badges.count, 17)
    }

    // MARK: health milestones

    @MainActor
    func test_FR_GAME_09_all_eight_are_there_the_reached_ones_as_reached_and_the_others_with_the_day_they_are_due() async throws {
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertEqual(try words(model.milestones.map(\.heading)), [
            "After 20 minutes", "After 12 hours", "After 2 weeks", "After 30 days", "After 1 year", "After 5 years",
            "After 10 years", "After 15 years",
        ])
        XCTAssertEqual(try words(Phrase(model.milestones[0].summary)), "Heart rate and blood pressure drop.")
        XCTAssertEqual(model.milestones[0].state, Phrase(.progressScreenReached))
        XCTAssertEqual(model.milestones[1].state, Phrase(.progressScreenReached))
        XCTAssertEqual(try words(Phrase(model.milestones[2].summary)), "Circulation improves and lung function increases. Time span: 2 weeks to 3 months.")
        XCTAssertEqual(try words(model.milestones[2].state), "This time is reached on 15 December 2026, if no session is logged before then.")
        XCTAssertEqual(model.milestones[7].state, Phrase(.progressScreenDue, .text("27 November 2041")))
    }

    @MainActor
    func test_FR_GAME_09_it_says_from_when_it_counts_in_the_time_zone_of_the_account() async throws {
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertEqual(model.since, Phrase(.progressScreenSince, .text("1 December 2026"), .text("08:00")))
        XCTAssertEqual(try model.since.map { try words($0) }, "Counted from 1 December 2026, 08:00.")
    }

    @MainActor
    func test_LEG_04_the_source_and_the_disclaimer_are_on_the_screen() async throws {
        _ = try await openProgress(Phone())

        XCTAssertEqual(try words([.progressScreenDisclaimer]), ["This is general information, not medical advice. It says nothing about your own health."])
        XCTAssertTrue(try words([.progressScreenSources])[0].hasPrefix("Sources: World Health Organization"))
    }

    @MainActor
    func test_LEG_04_the_milestones_are_told_as_what_studies_found_not_as_the_users_own_body() async throws {
        // The order on the screen (the disclaimer and the lead before the milestones) is the view's: hand check.
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertEqual(try words([.progressScreenLead]), ["What studies found for people who stopped smoking, by the time since the last cigarette:"])
        for language in ["en", "de"] {
            let told = try model.milestones.flatMap { [try words(Phrase($0.heading), language), try words(Phrase($0.summary), language), try words($0.state, language)] }
            XCTAssertEqual(told.count, 24)
            for line in told {
                XCTAssertNil(line.range(of: #"your (heart|blood|lung|circulation|risk)"#, options: [.regularExpression, .caseInsensitive]), line)
                XCTAssertNil(line.range(of: #"dein(e|en|em)? (Herz|Blut|Lunge|Kreislauf|Risiko)"#, options: [.regularExpression, .caseInsensitive]), line)
            }
        }
    }

    @MainActor
    func test_FR_GAME_09_for_somebody_who_only_vapes_it_says_that_the_evidence_differs() async throws {
        let (_, model, _) = try await openProgress(Phone(), health: Reply.json(HEALTH.merging(["vapingOnly": true])))

        XCTAssertEqual(model.vaping, Phrase(.progressScreenVaping))
        XCTAssertEqual(try words([.progressScreenVaping]), ["These milestones were worked out for smoking. For vaping the evidence base differs."])
    }

    @MainActor
    func test_FR_GAME_09_for_somebody_who_smokes_nothing_is_said_about_vaping() async throws {
        let (_, model, _) = try await openProgress(Phone())

        XCTAssertTrue(model.healthLoaded)
        XCTAssertNil(model.vaping)
    }

    @MainActor
    func test_FR_GAME_09_without_a_logged_session_there_is_nothing_to_count_from_and_no_milestone_is_shown() async throws {
        let (_, model, _) = try await openProgress(Phone(), health: Reply.json(["since": .null, "vapingOnly": false, "milestones": []]))

        XCTAssertTrue(model.healthLoaded)
        XCTAssertEqual(model.since, Phrase(.progressScreenNothingYet))
        XCTAssertEqual(model.milestones, [])
        XCTAssertEqual(try words([.progressScreenNothingYet]), ["Nothing to count from yet. The milestones start with your first logged session."])
    }

    @MainActor
    func test_FR_GAME_09_a_milestone_this_version_does_not_know_is_left_out() async throws {
        guard case let .array(known)? = HEALTH["milestones"] else {
            return XCTFail("no milestones in the fixture")
        }
        let health = HEALTH.merging(["milestones": .array(known + [healthMilestone("new_lungs", "2050-01-01T00:00:00Z", false)])])

        let (_, model, _) = try await openProgress(Phone(), health: Reply.json(health))

        XCTAssertEqual(model.milestones.map(\.key), HealthMilestoneKey.allCases)
    }

    @MainActor
    func test_FR_GAME_09_milestones_that_cannot_be_loaded_say_so_and_the_badges_are_there_all_the_same() async throws {
        let (_, model, _) = try await openProgress(Phone(), health: Reply.problem(503, "service_unavailable"))

        XCTAssertEqual(model.healthProblem, [Phrase(.progressScreenHealthFailed), Phrase(.problemServer)])
        XCTAssertTrue(model.badgesLoaded)
        XCTAssertEqual(model.badges.count, 17)
    }

    @MainActor
    func test_FR_GAME_09_no_health_milestone_is_celebrated_or_sent_anywhere_from_this_screen() async throws {
        let phone = Phone()
        let (_, model, _) = try await openProgress(phone)

        XCTAssertEqual(model.celebration, [])
        XCTAssertEqual(phone.transport.calls.filter { !$0.hasPrefix("GET ") && $0 != "POST /auth/refresh" }, [])
    }

    @MainActor
    func test_FR_I18N_01_in_German() async throws {
        let (_, model, _) = try await openProgress(Phone(), badges: [earned("first_check_in", "2026-11-22T10:00:00Z")], language: .de)

        XCTAssertEqual(try model.earnedCount.map { try words($0, "de") }, "1 von 17 erreicht")
        XCTAssertEqual(try words(Phrase(model.badges[0].name), "de"), "Erster Check-in")
        XCTAssertEqual(try words(model.badges[0].state, "de"), "Erreicht am 22. November 2026")
        XCTAssertEqual(try words(Phrase(model.badges[2].name), "de"), "7 Tage Check-in in Folge")
        XCTAssertEqual(try words(Phrase(model.milestones[0].heading), "de"), "Nach 20 Minuten")
        XCTAssertEqual(try words(model.milestones[2].state, "de"), "Diese Zeit ist am 15. Dezember 2026 erreicht, wenn bis dahin kein Eintrag dazukommt.")
        XCTAssertEqual(try words([.progressScreenDisclaimer], "de"), ["Das sind allgemeine Informationen, kein medizinischer Rat. Sie sagen nichts über deine eigene Gesundheit."])
    }
}
