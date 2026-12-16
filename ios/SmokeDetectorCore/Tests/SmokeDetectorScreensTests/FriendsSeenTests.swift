import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What friends see of each other (SRS FR-FRND-03, FR-GAME-09), ported from `web/src/app/friends.seen.test.tsx` in the
// same order. The screen shows what the server sends and nothing more: never when a badge was earned, and no word
// about what a friend keeps to themself.
//
// Adapted: the lists of a card ("Bob’s badges", "Health milestones Bob reached") are `FriendCard.badges` and
// `FriendCard.milestones`, their words `BadgeKey.nameKey` and `HealthMilestoneKey.timeKey` in the catalog; "never when a
// badge was earned" (no `<time>`, no date in the card) → the model holds no time of anything at all (by reflection).
// New: the model holds nothing of a friend that the card does not show (when the friendship began, the longest
// streaks), so no view can show it by mistake.

final class FriendsSeenTests: XCTestCase {
    @MainActor
    private func open(_ friends: [JSONValue], language: Language = .en, file: StaticString = #filePath, line: UInt = #line) async throws -> FriendsModel {
        let (_, model, _) = try await openFriends(Phone(), overview(friends: friends), language: language, file: file, line: line)
        XCTAssertFalse(model.friends.isEmpty, "no card", file: file, line: line)
        return model
    }

    /// The English words of keys.
    private func words(_ keys: [TextKey], _ language: String = "en") throws -> [String?] {
        let catalog = try Catalog.load()
        return keys.map { catalog.text($0.rawValue, language) }
    }

    @MainActor
    func test_FR_FRND_03_the_badges_a_friend_holds_are_named() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_check_in", "check_in_streak_7", "first_duel_won"])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.badges, [.firstCheckIn, .checkInStreak7, .firstDuelWon])
        XCTAssertEqual(try words(bob.badges.map(\.nameKey)), ["First check-in", "7-day check-in streak", "First duel won"])
        XCTAssertEqual(bob.badgeCount, Phrase(.friendsBadges, .number(3)))
        XCTAssertEqual(try words([.friendsBadgesOf]), ["%@’s badges"])
    }

    @MainActor
    func test_FR_FRND_03_the_badges_stand_in_the_apps_own_order_whatever_order_they_arrive_in() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_duel_won", "check_in_streak_7", "first_check_in"])])

        XCTAssertEqual(try card(model, "Bob").badges, [.firstCheckIn, .checkInStreak7, .firstDuelWon])
    }

    @MainActor
    func test_FR_FRND_03_a_badge_or_a_milestone_sent_twice_is_shown_and_counted_once() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_check_in", "first_check_in"], milestones: ["breathing", "circulation", "breathing"])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.badges, [.firstCheckIn])
        XCTAssertEqual(bob.badgeCount, Phrase(.friendsBadges, .number(1)))
        XCTAssertEqual(bob.milestones, [.circulation, .breathing])
        XCTAssertEqual(try words(bob.milestones.map(\.timeKey)), ["2 weeks", "30 days"])
    }

    @MainActor
    func test_FR_FRND_03_never_when_a_badge_was_earned_the_model_holds_no_time_of_anything() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_check_in"])])

        XCTAssertEqual(try card(model, "Bob").badges, [.firstCheckIn])
        let times = held(by: model).texts.filter { $0.range(of: #"\d{4}-\d{2}-\d{2}T"#, options: .regularExpression) != nil }
        XCTAssertEqual(times, [], "the friends screen holds a time")
    }

    @MainActor
    func test_FR_FRND_03_a_friend_without_a_badge_has_no_list_of_badges() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: [])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.badges, [])
        XCTAssertEqual(bob.badgeCount, Phrase(.friendsBadges, .number(0)))
    }

    @MainActor
    func test_FR_FRND_03_a_badge_this_version_does_not_know_is_left_out_of_the_names_and_the_number_counts_what_is_named() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_check_in", "moon_landing"])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.badges, [.firstCheckIn])
        XCTAssertEqual(bob.badgeCount, Phrase(.friendsBadges, .number(1)))
    }

    @MainActor
    func test_FR_GAME_09_the_health_milestones_a_friend_lets_friends_see_are_named_by_their_time() async throws {
        let model = try await open([friend(BOB_FRIEND, milestones: ["circulation", "breathing"])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.milestones, [.circulation, .breathing])
        XCTAssertEqual(try words(bob.milestones.map(\.timeKey)), ["2 weeks", "30 days"])
        XCTAssertEqual(try words([.friendsMilestonesOf]), ["Health milestones %@ reached"])
    }

    @MainActor
    func test_FR_GAME_09_without_one_there_is_nothing_about_health_milestones_none_reached_and_kept_private_look_alike() async throws {
        let model = try await open([friend(BOB_FRIEND, milestones: [])])

        // The screen cannot tell "none reached" from "kept private", and says neither: no list, no sentence.
        XCTAssertEqual(try card(model, "Bob").milestones, [])
    }

    @MainActor
    func test_FR_GAME_09_a_milestone_this_version_does_not_know_is_left_out() async throws {
        let model = try await open([friend(BOB_FRIEND, milestones: ["circulation", "new_lungs"])])

        XCTAssertEqual(try card(model, "Bob").milestones, [.circulation])
    }

    @MainActor
    func test_FR_GAME_09_nothing_medical_is_said_about_a_friend_only_the_time_no_effect_and_no_date() async throws {
        let model = try await open([friend(BOB_FRIEND, milestones: ["heart_rate", "carbon_monoxide", "heart_disease_halved"])])

        let bob = try card(model, "Bob")
        XCTAssertEqual(bob.milestones, [.heartRate, .carbonMonoxide, .heartDiseaseHalved])
        XCTAssertEqual(try words(bob.milestones.map(\.timeKey)), ["20 minutes", "12 hours", "1 year"])
        // Every time word of every milestone, in both languages.
        for language in ["en", "de"] {
            for text in try words(HealthMilestoneKey.allCases.map(\.timeKey), language) {
                let text = try XCTUnwrap(text)
                XCTAssertNil(text.range(of: "heart|blood|risk|lung|carbon|herz|blut|lunge|kohlen", options: [.regularExpression, .caseInsensitive]), text)
            }
        }
    }

    @MainActor
    func test_each_friend_has_their_own_lists() async throws {
        let model = try await open([
            friend(BOB_FRIEND, badges: ["first_check_in"]),
            friend(CAROL_FRIEND, badges: ["cheerleader"], milestones: ["circulation"]),
        ])

        XCTAssertEqual(try card(model, "Bob").badges, [.firstCheckIn])
        XCTAssertEqual(try card(model, "Carol").badges, [.cheerleader])
        XCTAssertEqual(try card(model, "Bob").milestones, [])
        XCTAssertEqual(try card(model, "Carol").milestones, [.circulation])
    }

    @MainActor
    func test_FR_I18N_01_in_German() async throws {
        let model = try await open([friend(BOB_FRIEND, badges: ["first_check_in"], milestones: ["circulation"])], language: .de)

        let bob = try card(model, "Bob")
        XCTAssertEqual(try words(bob.badges.map(\.nameKey), "de"), ["Erster Check-in"])
        XCTAssertEqual(try words(bob.milestones.map(\.timeKey), "de"), ["2 Wochen"])
        XCTAssertEqual(try words([.friendsBadgesOf, .friendsMilestonesOf], "de"), ["Abzeichen von %@", "Gesundheits-Meilensteine, die %@ erreicht hat"])
    }

    // New.

    @MainActor
    func test_FR_FRND_03_the_model_holds_nothing_of_a_friend_that_the_card_does_not_show() async throws {
        let model = try await open([friend(BOB_FRIEND, checkInLongest: 97, underLimitLongest: 98, since: "2026-11-20T10:00:00Z")])

        let found = held(by: model)
        XCTAssertEqual(try card(model, "Bob").checkInStreak, Phrase(.friendsCheckInStreak, .number(6)))
        // The longest streaks and the day the friendship began are not shown (HLD §6.2 "Not built yet"): not kept.
        XCTAssertFalse(found.numbers.contains(97), "the longest check-in streak is held")
        XCTAssertFalse(found.numbers.contains(98), "the longest under-limit streak is held")
        XCTAssertFalse(found.texts.contains { $0.contains("2026-11-20") }, "the start of the friendship is held")
        // Every badge and milestone key of the contract has its words (a key without words would be shown as a key).
        let catalog = try Catalog.load()
        for key in BadgeKey.allCases {
            XCTAssertEqual(key.nameKey.rawValue, "badges.name.\(key.rawValue)")
            XCTAssertNotNil(catalog.text(key.nameKey.rawValue, "en"))
        }
        for key in HealthMilestoneKey.allCases {
            XCTAssertEqual(key.timeKey.rawValue, "milestones.time.\(key.rawValue)")
            XCTAssertNotNil(catalog.text(key.timeKey.rawValue, "de"))
        }
    }
}
