import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The feed (HLD §6.2, slice 4; SRS FR-SOC-01, FR-SOC-02, FR-SOC-04, FR-FRND-03), ported from
// `web/src/app/feed.test.tsx`, one test per web test in the same order.
//
// Adapted:
// - The main menu and the page "More" are `Route` and `MoreModel` (`AppModel.show(_:)`, `menuEntry`).
// - A sentence of the page is the card's `Phrase`, compared with the web's English through the catalog (`words`).
// - `aria-pressed` is `chosen`, a disabled button is `isBusy`, an alert is `message`, the status of an entry is its
//   `earned`; "the clicked button has the focus" is the view's (hand check): here nothing is busy any more.
// - "no `<time>` on the page" → the model holds no time of anything (by reflection, `held(by:)`).

final class FeedTests: XCTestCase {
    @MainActor
    func test_the_main_menu_leads_to_the_feed() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFeed()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        app.show(.more)
        XCTAssertEqual(MoreModel.entries.first?.route, .feed)
        app.show(.feed)

        XCTAssertEqual(app.route, .feed)
        XCTAssertEqual(app.route.menuEntry, .more)
        let model = try XCTUnwrap(FeedModel(app: app))
        await model.open()
        XCTAssertTrue(model.isLoaded)
        XCTAssertEqual(try words([.feedTitle]), ["Feed"])
    }

    @MainActor
    func test_FR_SOC_01_nobody_who_is_signed_out_sees_the_feed() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()

        app.show(.feed)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(FeedModel(app: app))
    }

    @MainActor
    func test_FR_SOC_01_an_empty_feed_says_so() async throws {
        let (_, model, _) = try await openFeed(Phone())

        XCTAssertEqual(model.entries, [])
        XCTAssertEqual(model.loadProblem, [])
        XCTAssertEqual(try words([.feedEmpty]), ["Nothing here yet. What you and your friends reach shows up here."])
    }

    @MainActor
    func test_FR_SOC_01_every_kind_of_entry_is_told_in_words_in_the_order_of_the_server() async throws {
        let (_, model, _) = try await openFeed(Phone(), [
            feedEntry(1, ["type": "level_up", "level": 5]),
            feedEntry(2, ["type": "badge_earned", "level": .null, "badge": "check_in_streak_7"]),
            feedEntry(3, ["type": "duel_won", "level": .null, "opponent": CAROL_FRIEND]),
            feedEntry(4, ["type": "duel_won", "level": .null, "opponent": .null]),
            feedEntry(5, ["type": "duel_draw", "level": .null, "opponent": CAROL_FRIEND]),
            feedEntry(6, ["type": "duel_draw", "level": .null, "opponent": .null]),
            feedEntry(7, ["type": "health_milestone", "level": .null, "milestone": "carbon_monoxide"]),
        ])

        XCTAssertEqual(model.entries.map(\.sentence), [
            Phrase(.feedLevelUp, .text("Bob"), .number(5)),
            Phrase(.feedBadge, .text("Bob"), .key(.badgeCheckInStreak7)),
            Phrase(.feedDuelWon, .text("Bob"), .text("Carol")),
            Phrase(.feedDuelWonAnonymous, .text("Bob")),
            Phrase(.feedDuelDraw, .text("Bob"), .text("Carol")),
            Phrase(.feedDuelDrawAnonymous, .text("Bob")),
            Phrase(.feedMilestone, .text("Bob"), .key(.milestoneNameCarbonMonoxide)),
        ])
        XCTAssertEqual(try model.entries.map { try words($0.sentence) }, [
            "Bob reached level 5.",
            "Bob earned the badge “7-day check-in streak”.",
            "Bob won a duel against Carol.",
            "Bob won a duel.",
            "Bob and Carol drew a duel.",
            "Bob drew a duel.",
            "Bob reached a health milestone: 12 hours since the last session.",
        ])
    }

    @MainActor
    func test_FR_SOC_01_the_users_own_entries_speak_to_the_user() async throws {
        let (_, model, _) = try await openFeed(Phone(), [
            mineEntry(1, ["type": "level_up", "level": 3]),
            mineEntry(2, ["type": "badge_earned", "level": .null, "badge": "first_duel_won"]),
            mineEntry(3, ["type": "duel_won", "level": .null, "opponent": BOB_FRIEND]),
            mineEntry(4, ["type": "duel_draw", "level": .null, "opponent": BOB_FRIEND]),
            mineEntry(5, ["type": "health_milestone", "level": .null, "milestone": "heart_rate"]),
        ])

        XCTAssertEqual(try model.entries.map { try words($0.sentence) }, [
            "You reached level 3.",
            "You earned the badge “First duel won”.",
            "You won a duel against Bob.",
            "You and Bob drew a duel.",
            "You reached a health milestone: 20 minutes since the last session.",
        ])
        XCTAssertEqual(model.entries.map(\.mine), [true, true, true, true, true])
    }

    @MainActor
    func test_FR_SOC_01_an_entry_of_a_kind_this_version_does_not_know_is_left_out_and_so_is_one_whose_badge_it_does_not_know() async throws {
        let (_, model, _) = try await openFeed(Phone(), [
            feedEntry(1, ["type": "league_won", "level": .null]),
            feedEntry(2, ["type": "badge_earned", "level": .null, "badge": "moon_landing"]),
            feedEntry(3, ["type": "health_milestone", "level": .null, "milestone": "new_lungs"]),
            feedEntry(4, ["type": "level_up", "level": .null]),
            feedEntry(5),
        ])

        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(5))])
    }

    @MainActor
    func test_FR_SOC_01_a_feed_with_nothing_this_version_can_tell_is_an_empty_feed() async throws {
        let (_, model, _) = try await openFeed(Phone(), [feedEntry(1, ["type": "league_won", "level": .null])])

        XCTAssertTrue(model.isLoaded)
        XCTAssertEqual(model.entries, [])
        XCTAssertEqual(model.loadProblem, [])
    }

    @MainActor
    func test_FR_FRND_03_no_entry_has_a_time() async throws {
        // Adapted: the page has no `<time>` → the model holds no time of anything (sentinels where a newer server
        // might put one).
        let (_, model, _) = try await openFeed(Phone(), [
            feedEntry(1, ["createdAt": "2031-07-07T07:07:07Z"]),
            mineEntry(2, ["reactions": [["user": BOB_FRIEND, "reaction": "cheer", "reactedAt": "2031-08-08T08:08:08Z"]]]),
        ])

        XCTAssertEqual(model.entries.count, 2)
        let times = held(by: model).texts.filter { $0.range(of: #"\d{4}-\d{2}-\d{2}T|\d{2}:\d{2}"#, options: .regularExpression) != nil }
        XCTAssertEqual(times, [])
    }

    @MainActor
    func test_FR_SOC_01_in_German() async throws {
        let (_, model, _) = try await openFeed(Phone(), [
            feedEntry(1),
            feedEntry(2, ["type": "badge_earned", "level": .null, "badge": "check_in_streak_7"]),
            feedEntry(3, ["type": "duel_won", "level": .null, "opponent": CAROL_FRIEND]),
            mineEntry(4, ["type": "duel_draw", "level": .null, "opponent": BOB_FRIEND]),
        ], language: .de)

        XCTAssertEqual(try model.entries.map { try words($0.sentence, "de") }, [
            "Bob hat Level 5 erreicht.",
            "Bob hat das Abzeichen „7 Tage Check-in in Folge“ bekommen.",
            "Bob hat ein Duell gegen Carol gewonnen.",
            "Du und Bob habt ein Duell unentschieden beendet.",
        ])
        XCTAssertEqual(try words([.feedList], "de"), ["Was du und deine Freunde erreicht habt"])
        XCTAssertEqual(try words(Phrase(ReactionKey.cheer.nameKey), "de"), "Applaus")
    }

    @MainActor
    func test_FR_SOC_01_a_feed_that_does_not_load_says_so_and_can_be_asked_for_again() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let fail = Locked(true)
        phone.transport.on("GET", "/feed") { _ in
            fail.value ? Reply.problem(503, "service_unavailable") : Reply.json(["entries": [feedEntry(1)]])
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(FeedModel(app: app))
        await model.open()

        XCTAssertEqual(model.loadProblem, [Phrase(.feedLoadFailed), Phrase(.problemServer)])
        XCTAssertFalse(model.isLoaded)
        XCTAssertEqual(model.entries, [])

        fail.value = false
        await model.tryAgain()

        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(5))])
        XCTAssertEqual(model.loadProblem, [])
    }

    // MARK: reactions

    @MainActor
    func test_FR_SOC_02_an_entry_of_a_friend_offers_the_three_reactions_none_chosen() async throws {
        let (_, model, _) = try await openFeed(Phone(), [feedEntry(1)])

        let entry = try XCTUnwrap(model.entries.first)
        XCTAssertEqual(entry.offers, [.cheer, .strong, .keepGoing])
        XCTAssertEqual(try words(entry.offers.map(\.nameKey)), ["Cheer", "Strong", "Keep going"])
        XCTAssertEqual(ReactionKey.allCases.map(\.emoji), ["👏", "💪", "🔥"])
        XCTAssertNil(entry.chosen)
        XCTAssertEqual(entry.reactedBy, [])
    }

    @MainActor
    func test_FR_SOC_02_the_reaction_the_user_gave_earlier_is_marked() async throws {
        let (_, model, _) = try await openFeed(Phone(), [feedEntry(1, ["myReaction": "strong"])])

        XCTAssertEqual(model.entries.first?.chosen, .strong)
    }

    @MainActor
    func test_FR_SOC_02_a_reaction_is_sent_with_the_id_of_the_entry_marked_and_what_it_earned_is_said() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1), feedEntry(2, ["level": 6])])
        phone.transport.on("POST", "/feed/reactions") { _ in Reply.json(["reaction": "cheer", "xp": 2]) }

        await model.react(entryId: entryId(2), .cheer)

        let second = try card(model, Phrase(.feedLevelUp, .text("Bob"), .number(6)))
        XCTAssertEqual(second.chosen, .cheer)
        XCTAssertEqual(phone.bodies("POST", "/feed/reactions"), [["entryId": .string(entryId(2)), "reaction": "cheer"]])
        XCTAssertEqual(second.earned, Phrase(.feedEarned, .number(2)))
        XCTAssertEqual(try words(Phrase(.feedEarned, .number(2))), "+2 XP for your reaction.")
        let first = try card(model, Phrase(.feedLevelUp, .text("Bob"), .number(5)))
        XCTAssertNil(first.chosen)
        XCTAssertNil(first.earned)
        XCTAssertFalse(model.isBusy)
    }

    @MainActor
    func test_FR_SOC_02_a_changed_reaction_is_marked_as_the_server_stored_it_and_earns_nothing_to_tell() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1, ["myReaction": "cheer"])])
        phone.transport.on("POST", "/feed/reactions") { _ in Reply.json(["reaction": "keep_going", "xp": 0]) }

        await model.react(entryId: entryId(1), .keepGoing)

        XCTAssertEqual(model.entries.first?.chosen, .keepGoing)
        XCTAssertEqual(phone.bodies("POST", "/feed/reactions"), [["entryId": .string(entryId(1)), "reaction": "keep_going"]])
        XCTAssertNil(model.entries.first?.earned)
    }

    @MainActor
    func test_FR_SOC_02_the_reaction_that_is_chosen_already_is_not_sent_again() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1, ["myReaction": "cheer"])])
        // No answer for the reaction: asking would fail the test.

        await model.react(entryId: entryId(1), .cheer)

        XCTAssertEqual(model.entries.first?.chosen, .cheer)
        XCTAssertNil(model.message)
        XCTAssertEqual(phone.count("POST", "/feed/reactions"), 0)
    }

    @MainActor
    func test_FR_SOC_02_an_own_entry_offers_no_reaction_and_says_who_reacted() async throws {
        let (_, model, _) = try await openFeed(Phone(), [
            mineEntry(1, ["reactions": [reacted(BOB_FRIEND, "cheer"), reacted(CAROL_FRIEND, "keep_going")]]),
        ])

        let own = try XCTUnwrap(model.entries.first)
        XCTAssertEqual(own.offers, [])
        XCTAssertEqual(own.reactedBy, [
            ReactionLine(reaction: .cheer, words: Phrase(.feedReactedCheer, .text("Bob"))),
            ReactionLine(reaction: .keepGoing, words: Phrase(.feedReactedKeepGoing, .text("Carol"))),
        ])
        XCTAssertEqual(try own.reactedBy.map { "\($0.reaction.emoji) \(try words($0.words))" }, ["👏 Bob cheers", "🔥 Carol says keep going"])
    }

    @MainActor
    func test_FR_SOC_02_an_own_entry_nobody_reacted_to_has_no_list_of_reactions() async throws {
        let (_, model, _) = try await openFeed(Phone(), [mineEntry(1)])

        XCTAssertEqual(model.entries.first?.reactedBy, [])
        XCTAssertEqual(model.entries.first?.mine, true)
    }

    @MainActor
    func test_FR_SOC_02_an_entry_that_is_gone_is_said_to_be_gone_and_the_feed_is_loaded_again() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFeed(phone, [feedEntry(1), feedEntry(2, ["level": 6])])
        phone.transport.on("POST", "/feed/reactions") { _ in
            server.set([feedEntry(2, ["level": 6])])
            return Reply.problem(404, "feed_entry_not_found")
        }

        await model.react(entryId: entryId(1), .strong)

        XCTAssertEqual(model.message, Phrase(.feedProblemEntryGone))
        XCTAssertEqual(try words([.feedProblemEntryGone]), ["This entry is not in your feed any more."])
        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(6))])
        XCTAssertEqual(server.requests, 2)
    }

    @MainActor
    func test_FR_SOC_04_at_the_daily_limit_it_says_so_and_nothing_is_marked() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1)])
        phone.transport.on("POST", "/feed/reactions") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "3600"]) }

        await model.react(entryId: entryId(1), .cheer)

        XCTAssertEqual(model.message, Phrase(.socialLimit))
        XCTAssertNil(model.entries.first?.chosen)
    }

    @MainActor
    func test_FR_SOC_02_a_reaction_that_cannot_be_sent_says_so_nothing_is_marked_and_it_can_be_tried_again() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1)])
        let fail = Locked(true)
        phone.transport.on("POST", "/feed/reactions") { _ in
            if fail.value {
                throw ConnectionLost()
            }
            return Reply.json(["reaction": "cheer", "xp": 0])
        }

        await model.react(entryId: entryId(1), .cheer)

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        XCTAssertNil(model.entries.first?.chosen)

        fail.value = false
        await model.react(entryId: entryId(1), .cheer)

        XCTAssertEqual(model.entries.first?.chosen, .cheer)
        XCTAssertNil(model.message)
    }

    @MainActor
    func test_FR_SOC_02_while_a_reaction_is_on_its_way_no_other_one_starts() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1), feedEntry(2, ["level": 6])])
        let gate = Gate()
        phone.transport.on("POST", "/feed/reactions") { _ in
            await gate.wait()
            return Reply.json(["reaction": "cheer", "xp": 0])
        }

        let first = await whileOnItsWay({ await model.react(entryId: entryId(1), .cheer) }, until: { phone.count("POST", "/feed/reactions") == 1 })
        XCTAssertTrue(model.isBusy)
        XCTAssertEqual(model.working, .react(entryId: entryId(1), reaction: .cheer))
        await model.react(entryId: entryId(2), .strong)
        await gate.open()
        await first.value

        XCTAssertEqual(try card(model, Phrase(.feedLevelUp, .text("Bob"), .number(5))).chosen, .cheer)
        XCTAssertEqual(phone.count("POST", "/feed/reactions"), 1)
        XCTAssertNil(try card(model, Phrase(.feedLevelUp, .text("Bob"), .number(6))).chosen)
        XCTAssertFalse(model.isBusy)
    }
}

// The feed: what the audit found, ported from the feed part of `web/src/app/social.audit.test.tsx`.

final class FeedAuditTests: XCTestCase {
    @MainActor
    func test_NFR_09_the_reactions_of_an_entry_say_which_entry_they_are_for() async throws {
        // Adapted: the group's name "Your reaction: <sentence>" is the view's (a sentence inside a sentence, which a
        // `Phrase` cannot hold): each card offers its reactions together with its own sentence, which names the group.
        let (_, model, _) = try await openFeed(Phone(), [feedEntry(1), feedEntry(2, ["level": 6])])

        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(5)), Phrase(.feedLevelUp, .text("Bob"), .number(6))])
        XCTAssertEqual(model.entries.map(\.offers), [[.cheer, .strong, .keepGoing], [.cheer, .strong, .keepGoing]])
        XCTAssertEqual(Set(model.entries.map(\.id)).count, 2)
    }

    @MainActor
    func test_FR_SOC_02_a_reaction_of_the_user_that_this_version_does_not_know_marks_nothing_and_another_one_can_be_chosen() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1, ["myReaction": "high_five"])])
        phone.transport.on("POST", "/feed/reactions") { _ in Reply.json(["reaction": "cheer", "xp": 0]) }
        XCTAssertNil(model.entries.first?.chosen)

        await model.react(entryId: entryId(1), .cheer)

        XCTAssertEqual(model.entries.first?.chosen, .cheer)
    }

    @MainActor
    func test_FR_SOC_02_an_answer_with_a_reaction_this_version_does_not_know_marks_nothing_and_breaks_nothing() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFeed(phone, [feedEntry(1)])
        phone.transport.on("POST", "/feed/reactions") { _ in Reply.json(["reaction": "high_five", "xp": 0]) }

        await model.react(entryId: entryId(1), .cheer)

        XCTAssertFalse(model.isBusy)
        XCTAssertNil(model.entries.first?.chosen)
        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(5))])
    }

    @MainActor
    func test_FR_SOC_01_an_entry_whose_value_is_missing_altogether_is_left_out_like_one_whose_value_is_null() async throws {
        func without(_ entry: JSONValue, _ field: String) -> JSONValue {
            guard case var .object(members) = entry else {
                return entry
            }
            members[field] = nil
            return .object(members)
        }
        let (_, model, _) = try await openFeed(Phone(), [
            without(feedEntry(1), "level"),
            without(feedEntry(2, ["type": "badge_earned", "level": .null]), "badge"),
            feedEntry(3, ["level": 7]),
        ])

        XCTAssertEqual(model.entries.map(\.sentence), [Phrase(.feedLevelUp, .text("Bob"), .number(7))])
    }
}
