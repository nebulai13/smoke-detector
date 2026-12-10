import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Nudging a friend (SRS FR-SOC-03, FR-SOC-04; HLD §6.2 "The friends screen", "Nudging"), ported from the friends
// screen's part of `web/src/app/nudges.test.tsx` ("nudging a friend", 7 tests) in the same order; its dashboard part is
// `DashboardNudgesTests`. The app never says whether a nudge arrived: the server does not tell it, on purpose.
//
// Adapted: the button "Nudge <name>" is offered while the card's `nudgeNote` is `nil` and nothing is busy; the sentence
// in its place is `nudgeNote`; an alert is `message`.

final class FriendsNudgeTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)

    @MainActor
    private func open(_ phone: Phone, language: Language = .en, file: StaticString = #filePath, line: UInt = #line) async throws -> FriendsModel {
        let (_, model, _) = try await openFriends(phone, overview(friends: [plainFriend(BOB_FRIEND), plainFriend(CAROL_FRIEND)]), language: language, file: file, line: line)
        return model
    }

    @MainActor
    func test_FR_SOC_03_every_friend_can_be_nudged() async throws {
        let model = try await open(Phone())

        XCTAssertEqual(model.friends.map(\.name), ["Bob", "Carol"])
        XCTAssertEqual(model.friends.map(\.nudgeNote), [nil, nil])
        XCTAssertFalse(model.isBusy)
    }

    @MainActor
    func test_FR_SOC_03_a_nudge_is_sent_with_the_id_of_the_friend_and_the_app_says_it_was_sent_not_that_it_arrived() async throws {
        let phone = Phone()
        let model = try await open(phone)
        phone.givenDone("/friends/nudge")

        await model.nudge(userId: bob)

        XCTAssertEqual(try card(model, "Bob").nudgeNote, Phrase(.friendsNudged, .text("Bob"), .text("Bob")))
        XCTAssertEqual(phone.bodies("POST", "/friends/nudge"), [["userId": .string(bob)]])
        XCTAssertNil(try card(model, "Carol").nudgeNote)
        XCTAssertNil(model.message)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsNudged.rawValue, "en"), "Nudge sent to %@. %@ sees it only on a day without a check-in.")
    }

    @MainActor
    func test_FR_SOC_03_a_friend_who_was_nudged_today_already_the_app_says_so_and_offers_no_second_nudge() async throws {
        let phone = Phone()
        let model = try await open(phone)
        phone.transport.on("POST", "/friends/nudge") { _ in Reply.problem(409, "already_nudged") }

        await model.nudge(userId: bob)

        XCTAssertEqual(try card(model, "Bob").nudgeNote, Phrase(.friendsAlreadyNudged, .text("Bob")))
        XCTAssertNil(try card(model, "Carol").nudgeNote)
        XCTAssertFalse(model.isBusy)
    }

    @MainActor
    func test_FR_SOC_04_at_the_daily_limit_it_says_so_and_the_nudge_can_be_tried_another_day() async throws {
        let phone = Phone()
        let model = try await open(phone)
        phone.transport.on("POST", "/friends/nudge") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "3600"]) }

        await model.nudge(userId: bob)

        // The daily limit, not a wait in minutes.
        XCTAssertEqual(model.message, Phrase(.socialLimit))
        XCTAssertNil(try card(model, "Bob").nudgeNote)
        XCTAssertFalse(model.isBusy)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.socialLimit.rawValue, "en"), "That was the last reaction or nudge for today. Tomorrow there are new ones.")
    }

    @MainActor
    func test_FR_SOC_03_somebody_who_is_no_friend_any_more_the_app_says_so_and_loads_the_friends_again() async throws {
        let phone = Phone()
        let model = try await open(phone)
        phone.transport.on("POST", "/friends/nudge") { _ in
            phone.transport.on("GET", "/friends") { _ in Reply.json(overview(friends: [plainFriend(CAROL_FRIEND)])) }
            return Reply.problem(404, "friend_not_found")
        }

        await model.nudge(userId: bob)

        XCTAssertEqual(model.message, Phrase(.friendsProblemFriendGone, .text("Bob")))
        XCTAssertEqual(model.friends.map(\.name), ["Carol"])
    }

    @MainActor
    func test_FR_SOC_03_a_nudge_that_cannot_be_sent_says_so_and_can_be_tried_again() async throws {
        let phone = Phone()
        let model = try await open(phone)
        phone.transport.on("POST", "/friends/nudge") { _ in throw ConnectionLost() }

        await model.nudge(userId: bob)

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        XCTAssertNil(try card(model, "Bob").nudgeNote)
        XCTAssertFalse(model.isBusy)
    }

    @MainActor
    func test_FR_SOC_03_in_German() async throws {
        let phone = Phone()
        let model = try await open(phone, language: .de)
        phone.givenDone("/friends/nudge")

        await model.nudge(userId: bob)

        XCTAssertEqual(try card(model, "Bob").nudgeNote, Phrase(.friendsNudged, .text("Bob"), .text("Bob")))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsNudged.rawValue, "de"), "%@ wurde angestupst. %@ sieht das nur an einem Tag ohne Check-in.")
        XCTAssertEqual(catalog.text(TextKey.friendsNudgeName.rawValue, "de"), "%@ anstupsen")
    }
}
