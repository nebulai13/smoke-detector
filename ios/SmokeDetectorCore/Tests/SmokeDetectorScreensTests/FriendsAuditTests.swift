import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What an audit of the friends screen found (HLD §6.2 "Changed after the audits"), ported from
// `web/src/app/friends.audit.test.tsx` in the same order.
//
// Adapted: "after a new code the focus is on the button that got it" keeps its model part (nothing is busy any more,
// the new code is there); the focus is the view's (hand check). The invite link is `AppModel.openLink(_:)`.
// Dropped: "a question holds the keyboard also when the focus was clicked away, and the page behind cannot be used"
// (`inert`, Tab and Escape of a web dialog: on iOS the question is a system alert, which is modal by itself, and
// dismissing it is `keep()`, tested in `FriendsTests`).

final class FriendsAuditTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)
    private let carol = idOf(CAROL_FRIEND)
    private let erin = idOf(ERIN_FRIEND)

    @MainActor
    func test_FR_FRND_01_the_code_of_an_invite_link_that_could_not_be_sent_is_in_the_field_to_be_sent_again() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        phone.transport.on("POST", "/friends/requests") { _ in throw ConnectionLost() }
        let app = phone.app()
        app.openLink(try XCTUnwrap(URL(string: INVITE_URL)))
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        // Changed in slice 4 (the audit of slice 3, I3): a request from a link is sent only after `confirm()`.
        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        await model.confirm()

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        // Nothing else holds it now: the field is where it survives.
        XCTAssertEqual(model.code, INVITE_CODE)

        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        await model.send()

        XCTAssertEqual(model.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": "K7M2QX9RTB"], ["code": "K7M2QX9RTB"]])
        XCTAssertEqual(model.code, "")
    }

    @MainActor
    func test_FR_FRND_01_the_spaces_and_dashes_a_chat_program_or_a_careful_friend_puts_into_a_code_are_left_out() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone)
        phone.givenRequestAnswers("pending", ERIN_FRIEND)

        model.code = " k7m2 qx9-rtb "
        await model.send()

        XCTAssertEqual(model.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": "K7M2QX9RTB"]])
    }

    @MainActor
    func test_NFR_09_after_a_new_code_nothing_is_busy_any_more_and_the_new_code_is_there() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone)
        phone.transport.on("POST", "/me/invite") { _ in Reply.json(["code": "Z9Y8X7W6V5", "url": "https://app.example.org/invite#Z9Y8X7W6V5"]) }

        model.askForNewCode()
        await model.confirm()

        XCTAssertEqual(model.invite?.code, "Z9Y8X7W6V5")
        XCTAssertEqual(model.status, Phrase(.friendsRenewed))
        // "Get a new code" can be used again (the view puts the focus back on it).
        XCTAssertFalse(model.isBusy)
        XCTAssertNil(model.working)
    }

    @MainActor
    func test_NFR_09_while_one_answer_is_on_its_way_no_other_action_can_be_started_and_dropped() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(
            phone,
            overview(friends: [friend(BOB_FRIEND)], incoming: [friendRequest(CAROL_FRIEND)], outgoing: [friendRequest(ERIN_FRIEND, at: "2026-12-01T10:00:00Z")])
        )
        let gate = Gate()
        phone.transport.on("POST", "/friends/requests/decline") { _ in
            await gate.wait()
            return Reply.noContent()
        }

        let carol = carol
        let declining = await whileOnItsWay({ await model.decline(userId: carol) }, until: { phone.count("POST", "/friends/requests/decline") == 1 })

        XCTAssertTrue(model.isBusy)
        XCTAssertEqual(model.working, .decline(userId: carol))
        // A question that is answered while something else runs would close and do nothing: so it cannot be asked.
        model.askToRemove(userId: bob)
        model.askToBlock(userId: bob)
        model.askForNewCode()
        XCTAssertNil(model.question)
        // Nothing else is sent (an unexpected request would fail the test).
        await model.withdraw(userId: erin)
        model.code = INVITE_CODE
        await model.send()
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
        XCTAssertEqual(phone.count("POST", "/friends/requests/withdraw"), 0)

        await gate.open()
        await declining.value

        XCTAssertFalse(model.isBusy)
        model.askToRemove(userId: bob)
        XCTAssertEqual(model.question, .remove(userId: bob, name: "Bob"))
    }

    @MainActor
    func test_FR_FRND_02_the_question_before_removing_promises_only_what_is_true() async throws {
        let (_, model, _) = try await openFriends(Phone(), overview(friends: [friend(BOB_FRIEND)]))

        model.askToRemove(userId: bob)

        // A running duel of the two ends, which Bob sees: "is not told" would be too much.
        XCTAssertEqual(model.questionWords?.text, Phrase(.friendsRemoveText, .text("Bob")))
        let catalog = try Catalog.load()
        let english = try XCTUnwrap(catalog.text(TextKey.friendsRemoveText.rawValue, "en"))
        XCTAssertEqual(english, "You will not see each other any more. Running duels between you two end. %@ gets no message about it.")
        XCTAssertFalse(english.contains("is not told"))
    }
}
