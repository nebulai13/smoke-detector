import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What the audit of slice 3 found (friends, duels, leagues; findings I1 to I6), written in slice 4. Fail until slice 3
// is built and these rules with it:
// - I1: an invite held by the app is dropped when the session ends or changes owner.
// - I2: a link that arrives while the friends screen is shown is answered then (`FriendsModel.inviteArrived()`).
// - I3: a friend request from a LINK is never sent without the user confirming it (`question` `.sendInvite`); a code
//   the user typed is not asked. (Four slice-3 tests were changed with it: see `ios/README.md`.)
// - I4: the same link delivered twice is one question and one request.
// - I5: the statuses of the friends and duels screens are a notice the view shows (it stays until the next action).
// - I6: privacy by reflection with sentinels: a model that kept raw answers would be caught.

private let inviteURL = URL(string: INVITE_URL)!

final class InviteLinkAuditTests: XCTestCase {
    // MARK: I1

    @MainActor
    func test_FR_FRND_01_an_invite_opened_in_the_onboarding_is_dropped_by_the_logout_and_the_next_account_sends_nothing() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(newcomer())
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .onboarding)
        app.openLink(inviteURL)
        XCTAssertNotNil(app.heldInvite, "the link was not held for after the onboarding")
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await app.logOut()

        XCTAssertNil(app.heldInvite, "the invite outlived the session it was opened in")
        // Bob logs in on the same phone.
        phone.givenAnAccount(member(id: bob))
        phone.givenFriends()
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(bob))) }
        let login = LoginModel(app: app)
        login.email = "bob@example.org"
        login.password = "correct horse battery"
        await login.logIn()
        await waitForRoute(app, .home)
        XCTAssertNil(app.takeInvite())
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()

        XCTAssertNil(model.question)
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    @MainActor
    func test_FR_FRND_01_an_invite_is_dropped_by_a_logout_before_the_friends_screen_took_it() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let app = phone.app()
        await app.start()
        app.openLink(inviteURL)
        XCTAssertNotNil(app.heldInvite)
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await app.logOut()

        XCTAssertNil(app.heldInvite)
        XCTAssertNil(app.takeInvite())
    }

    @MainActor
    func test_FR_FRND_01_an_invite_is_dropped_when_the_session_ends_by_itself() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let app = phone.app()
        await app.start()
        app.openLink(inviteURL)
        XCTAssertNotNil(app.heldInvite)

        // A renewal the server refused ends the session the same way.
        app.services.session.end()
        await waitForRoute(app, .login)

        XCTAssertNil(app.heldInvite)
        XCTAssertNil(app.loginNotice)
    }

    @MainActor
    func test_FR_FRND_01_a_link_opened_while_signed_out_is_asked_about_after_the_login_and_never_sent_without_a_yes() async throws {
        let phone = Phone()
        let app = phone.app()
        await app.start()
        app.openLink(inviteURL)
        phone.givenAnAccount(member(id: bob))
        phone.givenFriends()
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(bob))) }
        let login = LoginModel(app: app)
        login.email = "bob@example.org"
        login.password = "correct horse battery"
        await login.logIn()
        await waitForRoute(app, .friends)
        let model = try XCTUnwrap(FriendsModel(app: app))

        await model.open()

        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    // MARK: I2

    @MainActor
    func test_FR_FRND_01_a_link_that_arrives_while_the_friends_screen_is_shown_is_answered_then() async throws {
        let phone = Phone()
        let (app, model, _) = try await openFriends(phone)
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        XCTAssertNil(model.question)

        app.openLink(inviteURL)
        XCTAssertEqual(app.route, .friends)
        await model.inviteArrived()

        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        await model.confirm()
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": .string(INVITE_CODE)]])
        XCTAssertNil(app.heldInvite)
    }

    // MARK: I3

    @MainActor
    func test_FR_FRND_01_the_question_before_a_request_from_a_link_shows_the_code_in_the_apps_own_words() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        let app = phone.app()
        app.openLink(inviteURL)
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))

        await model.open()

        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(
            model.questionWords,
            QuestionWords(
                title: Phrase(.friendsLinkQuestion),
                text: Phrase(.friendsLinkQuestionText, .text(INVITE_CODE)),
                keep: Phrase(.friendsLinkKeep),
                act: Phrase(.friendsSend)
            )
        )
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsLinkQuestion.rawValue, "en"), "Send a friend request with this invite code?")
        XCTAssertEqual(catalog.text(TextKey.friendsLinkQuestion.rawValue, "de"), "Mit diesem Einladungscode eine Freundschaftsanfrage senden?")
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    @MainActor
    func test_FR_FRND_01_not_sending_drops_the_invite_and_sends_nothing() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        let app = phone.app()
        app.openLink(inviteURL)
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))

        model.keep()

        XCTAssertNil(model.question)
        XCTAssertEqual(model.code, "", "the code of a link the user did not want was put into the field")
        XCTAssertNil(app.heldInvite)
        let again = try XCTUnwrap(FriendsModel(app: app))
        await again.open()
        XCTAssertNil(again.question)
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
    }

    @MainActor
    func test_FR_FRND_01_a_code_the_user_typed_is_sent_without_a_question() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone)
        phone.givenRequestAnswers("pending", ERIN_FRIEND)

        model.code = INVITE_CODE
        await model.send()

        XCTAssertNil(model.question)
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": .string(INVITE_CODE)]])
    }

    // MARK: I4

    @MainActor
    func test_FR_FRND_01_a_link_delivered_twice_is_one_question_and_one_request() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        let app = phone.app()
        // `onOpenURL` and the universal link's `NSUserActivity` both deliver it.
        app.openLink(inviteURL)
        app.openLink(inviteURL)
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        app.openLink(inviteURL)
        await model.inviteArrived()

        await model.confirm()
        await model.inviteArrived()

        XCTAssertNil(model.question, "asked a second time")
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 1)
        XCTAssertNil(app.heldInvite)
    }

    // MARK: I5

    @MainActor
    func test_FR_FRND_01_what_the_friends_screen_did_is_a_notice_that_stays_until_the_next_action() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(outgoing: [friendRequest(CAROL_FRIEND)]))
        phone.givenDone("/friends/requests/withdraw")

        await model.withdraw(userId: idOf(CAROL_FRIEND))

        XCTAssertEqual(model.status, Phrase(.friendsWithdrawn, .text("Carol")))
        // Shown, not only announced: nothing takes it away by itself.
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertEqual(model.status, Phrase(.friendsWithdrawn, .text("Carol")))
    }

    @MainActor
    func test_FR_COMP_01_what_the_duels_screen_did_is_a_notice_that_stays_until_the_next_action() async throws {
        let phone = Phone()
        let (_, model, _) = try await openDuels(phone, [duel(1, ["challenger": true])])
        phone.givenDone("/duels/cancel")

        await model.withdraw(duelId: duelId(1))

        XCTAssertEqual(model.status, Phrase(.duelsWithdrawn, .text("Bob")))
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertEqual(model.status, Phrase(.duelsWithdrawn, .text("Bob")))
    }

    // MARK: I6

    /// Every text a model holds that contains `sentinel`.
    private func holding(_ subject: Any, _ sentinel: String) -> [String] {
        held(by: subject).texts.filter { $0.contains(sentinel) }
    }

    @MainActor
    func test_FR_FRND_03_no_time_of_a_request_or_a_block_is_held_also_after_an_accept_and_a_block_with_its_reload() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(
            phone,
            overview(friends: [friend(BOB_FRIEND, since: "2031-01-11T11:11:11Z")], incoming: [friendRequest(CAROL_FRIEND, at: "2031-02-12T12:12:12Z")], outgoing: [friendRequest(DAVE_FRIEND, at: "2031-03-13T13:13:13Z")]),
            blocked: [block(ERIN_FRIEND, at: "2031-04-14T14:14:14Z")]
        )
        let sentinels = ["2031-01-11", "2031-02-12", "2031-03-13", "2031-04-14", "2031-05-15"]
        for sentinel in sentinels {
            XCTAssertEqual(holding(model, sentinel), [], "held at opening: \(sentinel)")
        }

        phone.transport.on("POST", "/friends/requests/accept") { _ in Reply.json(friend(CAROL_FRIEND, since: "2031-05-15T15:15:15Z")) }
        await model.accept(userId: idOf(CAROL_FRIEND))
        XCTAssertEqual(model.friends.map(\.name).sorted(), ["Bob", "Carol"])
        for sentinel in sentinels {
            XCTAssertEqual(holding(model, sentinel), [], "held after the accept: \(sentinel)")
        }

        phone.transport.on("POST", "/friends/block") { _ in
            server.set(overview(friends: [friend(CAROL_FRIEND, since: "2031-05-15T15:15:15Z")], outgoing: [friendRequest(DAVE_FRIEND, at: "2031-03-13T13:13:13Z")]))
            server.setBlocked([block(ERIN_FRIEND, at: "2031-04-14T14:14:14Z"), block(BOB_FRIEND, at: "2031-06-16T16:16:16Z")])
            return Reply.noContent()
        }
        model.askToBlock(userId: idOf(BOB_FRIEND))
        await model.confirm()
        XCTAssertEqual(model.blocked.map(\.name).sorted(), ["Bob", "Erin"])
        for sentinel in sentinels + ["2031-06-16"] {
            XCTAssertEqual(holding(model, sentinel), [], "held after the block and its reload: \(sentinel)")
        }
    }

    @MainActor
    func test_FR_FRND_03_no_raw_time_of_a_duel_is_held_also_after_its_days_were_opened() async throws {
        let phone = Phone()
        let shown = running(1, ["createdAt": "2032-07-17T17:17:17Z", "expiresAt": "2032-08-18T18:18:18Z"])
        let (_, model, _) = try await openDuels(phone, [shown, duel(2, ["createdAt": "2032-07-17T17:17:17Z", "expiresAt": "2032-08-18T18:18:18Z"])])
        XCTAssertEqual(model.incoming.count, 1)
        for sentinel in ["2032-07-17", "2032-08-18T"] {
            XCTAssertEqual(holding(model, sentinel), [], "held at opening: \(sentinel)")
        }
        phone.transport.on("POST", "/duels/show") { _ in
            Reply.json(["duel": shown, "days": [["day": 1, "mine": "smoke_free", "theirs": "under"]]])
        }

        await model.toggleDays(duelId: duelId(1))

        XCTAssertNotNil(model.days[duelId(1)])
        for sentinel in ["2032-07-17", "2032-08-18T"] {
            XCTAssertEqual(holding(model, sentinel), [], "held after the days were opened: \(sentinel)")
        }
    }

    @MainActor
    func test_FR_COMP_08_the_rank_of_a_friend_in_a_running_league_is_not_held() async throws {
        let current = league(["entries": [
            entry(KIM_IN_LEAGUE, ["you": true, "rank": 2, "reductionPercent": 50]),
            entry(BOB_FRIEND, ["standing": "ahead", "rank": 41]),
        ]])
        let (_, model) = try await openLeagues(Phone(), ["current": Reply.json(current)])

        XCTAssertEqual(model.rows.count, 2)
        XCTAssertFalse(held(by: model).numbers.contains(41), "the friend's rank is held")
    }

    @MainActor
    func test_FR_FRND_01_the_app_holds_the_code_of_an_invite_link_and_nothing_else_of_it() async throws {
        let phone = Phone()
        let app = phone.app()
        await app.start()

        app.openLink(inviteURL)

        XCTAssertEqual(app.heldInvite, HeldInvite(code: INVITE_CODE))
        // What the shell holds of the link, outside the services (the session, the API): the code only.
        var texts: [String] = []
        for child in Mirror(reflecting: app).children where !["services", "_services"].contains(child.label ?? "") {
            texts += held(by: child.value).texts
        }
        XCTAssertTrue(texts.contains(INVITE_CODE))
        XCTAssertEqual(texts.filter { $0.contains("app.example.org") || $0.contains("/invite") }, [])
    }
}
