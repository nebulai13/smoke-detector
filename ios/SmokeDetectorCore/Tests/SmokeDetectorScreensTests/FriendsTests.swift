import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Friends (HLD §6.2, slice 3; SRS FR-FRND-01 to FR-FRND-04), ported from `web/src/app/friends.test.tsx`, one test per
// web test in the same order (each case of an `it.each` a test of its own).
//
// Adapted:
// - The main menu is `Route.mainMenu` with `Route.menuEntry` (the selected tab) and `AppModel.show(_:)`; the
//   document's title is the catalog's.
// - "copies the link" → the model gives the link (`invite.url`) for the share sheet, whose button is `friends.share`
//   (the sheet itself is the view's: hand check).
// - The questions (`alertdialog`) are `question` and `questionWords`; "Keep …" is `keep()`, the answer that acts is
//   `confirm()`.
// - The invite link: the app is opened with it (`AppModel.openLink(_:)`; the app target's `onOpenURL` and universal
//   links are hand checks); "the address no longer holds the code and the back button asks nobody again" → the invite
//   is taken once, and another visit of the screen sends nothing.
// - The field's attributes (`autocapitalize`, `autocomplete`) and its focus are the view's: hand checks.
// Dropped: "a browser that does not let the app copy shows the link to copy by hand" (no clipboard that refuses: the
// share sheet).

final class FriendsTests: XCTestCase {
    private let bob = idOf(BOB_FRIEND)
    private let carol = idOf(CAROL_FRIEND)
    private let dave = idOf(DAVE_FRIEND)
    private let erin = idOf(ERIN_FRIEND)

    @MainActor
    func test_the_dashboard_and_the_friends_screen_lead_to_each_other() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(Route.mainMenu, [.home, .friends, .duels, .leagues, .more])
        XCTAssertEqual(Route.mainMenu.map(\.menuLabel), [.navToday, .navFriends, .navDuels, .navLeagues, .navMore])
        XCTAssertEqual(app.route.menuEntry, .home)

        app.show(.friends)

        XCTAssertEqual(app.route, .friends)
        XCTAssertEqual(app.route.menuEntry, .friends)
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        XCTAssertTrue(model.isLoaded)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsTitle.rawValue, "en"), "Friends")
        XCTAssertEqual(catalog.text(TextKey.navFriends.rawValue, "en"), "Friends")

        app.show(.home)
        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(catalog.text(TextKey.navToday.rawValue, "en"), "Today")
    }

    @MainActor
    func test_FR_FRND_02_nobody_who_is_signed_out_sees_the_friends_screen() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()

        app.show(.friends)

        XCTAssertEqual(app.route, .login)
        XCTAssertNil(FriendsModel(app: app), "a friends screen without an account")
        XCTAssertEqual(phone.transport.calls, [])
    }

    @MainActor
    func test_FR_FRND_03_lists_the_friends_with_level_XP_streaks_and_how_many_badges() async throws {
        let carolCard = friend(CAROL_FRIEND, level: 0, xp: 0, checkIn: 1, checkInLongest: 1, badges: ["first_check_in"])
        let (_, model, _) = try await openFriends(Phone(), overview(friends: [friend(BOB_FRIEND), carolCard]))

        XCTAssertEqual(model.friends.count, 2)
        let first = try XCTUnwrap(model.friends.first)
        XCTAssertEqual(first.name, "Bob")
        XCTAssertEqual(first.level, Phrase(.friendsLevel, .number(4)))
        XCTAssertEqual(first.xp, Phrase(.friendsXp, .number(1250)))
        XCTAssertEqual(first.checkInStreak, Phrase(.friendsCheckInStreak, .number(6)))
        XCTAssertEqual(first.underLimitStreak, Phrase(.friendsUnderLimitStreak, .number(1)))
        XCTAssertEqual(first.badgeCount, Phrase(.friendsBadges, .number(2)))
        let second = model.friends[1]
        XCTAssertEqual(second.name, "Carol")
        XCTAssertEqual(second.level, Phrase(.friendsLevel, .number(0)))
        XCTAssertEqual(second.checkInStreak, Phrase(.friendsCheckInStreak, .number(1)))
        XCTAssertEqual(second.badgeCount, Phrase(.friendsBadges, .number(1)))
        // "1 day", "1 badge": the plurals of the catalog.
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.entries[TextKey.friendsCheckInStreak.rawValue]?.texts["en"]?["one"], "Check-in streak: %lld day")
        XCTAssertEqual(catalog.entries[TextKey.friendsUnderLimitStreak.rawValue]?.texts["en"]?["one"], "Under-limit streak: %lld day")
        XCTAssertEqual(catalog.entries[TextKey.friendsBadges.rawValue]?.texts["en"]?["one"], "%lld badge")
        XCTAssertEqual(catalog.entries[TextKey.friendsBadges.rawValue]?.texts["en"]?["other"], "%lld badges")
        XCTAssertEqual(catalog.text(TextKey.friendsXp.rawValue, "en"), "%lld XP")
    }

    @MainActor
    func test_FR_FRND_03_without_friends_it_says_how_to_get_one() async throws {
        let (_, model, _) = try await openFriends(Phone())

        XCTAssertEqual(model.friends, [])
        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(model.outgoing, [])
        XCTAssertEqual(model.blocked, [])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsNone.rawValue, "en"), "No friends yet. Send your invite link to somebody, or type in their code.")
    }

    @MainActor
    func test_FR_FRND_01_a_request_to_the_user_is_accepted_and_the_two_are_friends() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(incoming: [friendRequest(CAROL_FRIEND)]))
        phone.transport.on("POST", "/friends/requests/accept") { _ in Reply.json(friend(CAROL_FRIEND, level: 2)) }
        XCTAssertEqual(model.incoming, [PersonRow(userId: carol, name: "Carol", line: Phrase(.friendsIncoming, .text("Carol")))])

        await model.accept(userId: carol)

        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(phone.bodies("POST", "/friends/requests/accept"), [["userId": .string(carol)]])
        XCTAssertEqual(model.friends.map(\.name), ["Carol"])
        XCTAssertEqual(model.friends.first?.level, Phrase(.friendsLevel, .number(2)))
        XCTAssertEqual(model.status, Phrase(.friendsNowFriends, .text("Carol")))
    }

    @MainActor
    func test_FR_FRND_01_a_request_to_the_user_is_declined_and_leaves_no_trace() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(incoming: [friendRequest(CAROL_FRIEND)]))
        phone.givenDone("/friends/requests/decline")
        XCTAssertEqual(model.incoming.map(\.name), ["Carol"])

        await model.decline(userId: carol)

        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(phone.bodies("POST", "/friends/requests/decline"), [["userId": .string(carol)]])
        XCTAssertEqual(model.friends, [])
    }

    @MainActor
    func test_FR_FRND_04_accepting_with_50_friends_says_why_it_does_not_work_and_the_request_stays() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(incoming: [friendRequest(CAROL_FRIEND)]))
        phone.transport.on("POST", "/friends/requests/accept") { _ in Reply.problem(409, "friend_limit_reached") }

        await model.accept(userId: carol)

        XCTAssertEqual(model.message, Phrase(.friendsProblemLimit))
        XCTAssertEqual(model.incoming.map(\.name), ["Carol"])
        XCTAssertFalse(model.isBusy)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsProblemLimit.rawValue, "en"), "You have 50 friends and open requests of your own. Remove one, or take a request back.")
    }

    @MainActor
    func test_FR_FRND_01_a_request_that_is_gone_meanwhile_says_so_and_the_list_is_loaded_again() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(phone, overview(incoming: [friendRequest(CAROL_FRIEND)]))
        phone.transport.on("POST", "/friends/requests/accept") { _ in Reply.problem(404, "friend_request_not_found") }
        server.set(overview())

        await model.accept(userId: carol)

        XCTAssertEqual(model.message, Phrase(.friendsProblemRequestGone))
        XCTAssertEqual(model.incoming, [])
        XCTAssertEqual(phone.count("GET", "/friends"), 2, "the lists were loaded again")
    }

    @MainActor
    func test_FR_FRND_01_an_own_request_waits_and_can_be_taken_back() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(outgoing: [friendRequest(DAVE_FRIEND)]))
        phone.givenDone("/friends/requests/withdraw")
        XCTAssertEqual(model.outgoing, [PersonRow(userId: dave, name: "Dave", line: Phrase(.friendsOutgoing, .text("Dave")))])

        await model.withdraw(userId: dave)

        XCTAssertEqual(model.outgoing, [])
        XCTAssertEqual(phone.bodies("POST", "/friends/requests/withdraw"), [["userId": .string(dave)]])
    }

    @MainActor
    func test_FR_FRND_01_shows_the_invite_code_and_offers_the_link_to_share() async throws {
        let (_, model, _) = try await openFriends(Phone())

        XCTAssertEqual(model.invite?.code, INVITE_CODE)
        // What the share sheet gets: the link the server built, nothing the app made up.
        XCTAssertEqual(model.invite?.url, INVITE_URL)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsInviteText.rawValue, "en"), "Whoever has this code can ask to be your friend. You still decide.")
        XCTAssertEqual(catalog.text(TextKey.friendsShare.rawValue, "en"), "Share the link")
    }

    @MainActor
    func test_FR_FRND_01_a_new_code_replaces_the_old_one_after_a_question() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone)
        phone.transport.on("POST", "/me/invite") { _ in Reply.json(["code": "Z9Y8X7W6V5", "url": "https://app.example.org/invite#Z9Y8X7W6V5"]) }

        model.askForNewCode()
        XCTAssertEqual(model.question, .renewCode)
        XCTAssertEqual(
            model.questionWords,
            QuestionWords(title: Phrase(.friendsRenewQuestion), text: Phrase(.friendsRenewText), keep: Phrase(.friendsRenewKeep), act: Phrase(.friendsRenew))
        )
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsRenewText.rawValue, "en"), "The old code and its link stop working at once. Requests that were sent with it stay.")
        model.keep()
        XCTAssertNil(model.question)
        XCTAssertEqual(phone.count("POST", "/me/invite"), 0)
        XCTAssertEqual(model.invite?.code, INVITE_CODE)

        model.askForNewCode()
        await model.confirm()

        XCTAssertEqual(model.invite?.code, "Z9Y8X7W6V5")
        XCTAssertEqual(model.invite?.url, "https://app.example.org/invite#Z9Y8X7W6V5")
        XCTAssertEqual(phone.count("POST", "/me/invite"), 1)
    }

    @MainActor
    func test_FR_FRND_01_a_code_that_was_typed_in_sends_a_request_which_then_waits() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(phone)
        phone.transport.on("POST", "/friends/requests") { _ in
            server.set(overview(outgoing: [friendRequest(ERIN_FRIEND, at: "2026-12-02T12:00:00Z")]))
            return Reply.json(["status": "pending", "user": ERIN_FRIEND])
        }

        // Small letters and the spaces a chat program adds are fine.
        model.code = " k7m2qx9rtb "
        await model.send()

        XCTAssertEqual(model.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": "K7M2QX9RTB"]])
        XCTAssertEqual(model.outgoing.map(\.line), [Phrase(.friendsOutgoing, .text("Erin"))])
        XCTAssertEqual(model.code, "")
    }

    @MainActor
    func test_FR_FRND_01_when_the_other_one_had_asked_already_the_two_are_friends_at_once() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(phone, overview(incoming: [friendRequest(ERIN_FRIEND)]))
        phone.transport.on("POST", "/friends/requests") { _ in
            server.set(overview(friends: [friend(ERIN_FRIEND)]))
            return Reply.json(["status": "accepted", "user": ERIN_FRIEND])
        }

        model.code = INVITE_CODE
        await model.send()

        XCTAssertEqual(model.status, Phrase(.friendsNowFriends, .text("Erin")))
        XCTAssertEqual(model.friends.map(\.name), ["Erin"])
        XCTAssertEqual(model.incoming, [])
    }

    // The code is not sent (no handler for the request: sending it would fail the test).

    @MainActor
    private func checkNotSent(_ typed: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, file: file, line: line)

        model.code = typed
        await model.send()

        XCTAssertEqual(model.codeProblem, Phrase(words), file: file, line: line)
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0, file: file, line: line)
    }

    @MainActor
    func test_FR_FRND_01_the_code_empty_is_not_sent_please_type_in_a_code() async throws {
        try await checkNotSent("", .friendsCodeRequired)
    }

    @MainActor
    func test_FR_FRND_01_the_code_K7M2QX9RT_is_not_sent_a_code_has_10_letters_and_digits() async throws {
        try await checkNotSent("K7M2QX9RT", .friendsCodeFormat)
    }

    @MainActor
    func test_FR_FRND_01_the_code_K7M2QX9RTBB_is_not_sent_a_code_has_10_letters_and_digits() async throws {
        try await checkNotSent("K7M2QX9RTBB", .friendsCodeFormat)
    }

    @MainActor
    func test_FR_FRND_01_the_code_K7M2QX9RT0_is_not_sent_a_code_never_has_0_1_I_or_O() async throws {
        try await checkNotSent("K7M2QX9RT0", .friendsCodeAmbiguous)
    }

    @MainActor
    func test_FR_FRND_01_the_code_K7M2_dash_QX9RT_is_not_sent_a_code_has_10_letters_and_digits() async throws {
        // Nine characters once the dash is left out.
        try await checkNotSent("K7M2-QX9RT", .friendsCodeFormat)
    }

    // A refusal of the server is said in the words of the app, and the code stays to be corrected.

    @MainActor
    private func checkRefused(_ status: Int, _ type: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, file: file, line: line)
        phone.transport.on("POST", "/friends/requests") { _ in Reply.problem(status, type) }

        model.code = INVITE_CODE
        await model.send()

        XCTAssertEqual(model.message, Phrase(words), file: file, line: line)
        XCTAssertEqual(model.code, INVITE_CODE, file: file, line: line)
    }

    @MainActor
    func test_FR_FRND_01_404_invite_not_found_is_said_in_the_words_of_the_app_and_the_code_stays() async throws {
        try await checkRefused(404, "invite_not_found", .friendsProblemInviteNotFound)
    }

    @MainActor
    func test_FR_FRND_01_409_own_invite_is_said_in_the_words_of_the_app_and_the_code_stays() async throws {
        try await checkRefused(409, "own_invite", .friendsProblemOwnInvite)
    }

    @MainActor
    func test_FR_FRND_01_409_already_friends_is_said_in_the_words_of_the_app_and_the_code_stays() async throws {
        try await checkRefused(409, "already_friends", .friendsProblemAlreadyFriends)
    }

    @MainActor
    func test_FR_FRND_01_409_friend_limit_reached_is_said_in_the_words_of_the_app_and_the_code_stays() async throws {
        try await checkRefused(409, "friend_limit_reached", .friendsProblemLimit)
    }

    @MainActor
    func test_FR_FRND_02_a_friend_is_removed_after_a_question() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(friends: [friend(BOB_FRIEND), friend(CAROL_FRIEND)]))
        phone.givenDone("/friends/remove")

        model.askToRemove(userId: bob)
        XCTAssertEqual(model.question, .remove(userId: bob, name: "Bob"))
        XCTAssertEqual(
            model.questionWords,
            QuestionWords(
                title: Phrase(.friendsRemoveQuestion, .text("Bob")),
                text: Phrase(.friendsRemoveText, .text("Bob")),
                keep: Phrase(.friendsRemoveKeep, .text("Bob")),
                act: Phrase(.friendsRemove)
            )
        )
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsRemoveText.rawValue, "en"), "You will not see each other any more. Running duels between you two end. %@ gets no message about it.")
        model.keep()
        XCTAssertEqual(phone.count("POST", "/friends/remove"), 0)
        XCTAssertEqual(model.friends.count, 2)

        model.askToRemove(userId: bob)
        await model.confirm()

        XCTAssertEqual(model.friends.map(\.name), ["Carol"])
        XCTAssertEqual(phone.bodies("POST", "/friends/remove"), [["userId": .string(bob)]])
    }

    @MainActor
    func test_FR_FRND_02_a_friend_is_blocked_after_a_question_and_is_listed_as_blocked() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(phone, overview(friends: [friend(BOB_FRIEND)]))
        phone.transport.on("POST", "/friends/block") { _ in
            server.set(overview())
            server.setBlocked([block(BOB_FRIEND, at: "2026-12-02T12:00:00Z")])
            return Reply.noContent()
        }

        model.askToBlock(userId: bob)
        XCTAssertEqual(model.question, .block(userId: bob, name: "Bob"))
        XCTAssertEqual(
            model.questionWords,
            QuestionWords(
                title: Phrase(.friendsBlockQuestion, .text("Bob")),
                text: Phrase(.friendsBlockText, .text("Bob"), .text("Bob")),
                keep: Phrase(.friendsBlockKeep),
                act: Phrase(.friendsBlock)
            )
        )
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsBlockText.rawValue, "en"), "%@ cannot ask you to be friends again, also not with a new code of yours. %@ is not told.")
        await model.confirm()

        XCTAssertEqual(model.blocked, [PersonRow(userId: bob, name: "Bob", line: nil)])
        XCTAssertEqual(phone.bodies("POST", "/friends/block"), [["userId": .string(bob)]])
        XCTAssertEqual(model.friends, [])
    }

    @MainActor
    func test_FR_FRND_02_somebody_who_only_asked_can_be_blocked_too() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, overview(incoming: [friendRequest(CAROL_FRIEND)]))
        phone.givenDone("/friends/block")

        model.askToBlock(userId: carol)
        XCTAssertEqual(model.question, .block(userId: carol, name: "Carol"))
        await model.confirm()

        XCTAssertEqual(phone.bodies("POST", "/friends/block"), [["userId": .string(carol)]])
    }

    @MainActor
    func test_FR_FRND_02_a_block_is_lifted_which_does_not_make_the_two_friends_again() async throws {
        let phone = Phone()
        let (_, model, _) = try await openFriends(phone, blocked: [block(BOB_FRIEND)])
        phone.givenDone("/friends/unblock")
        XCTAssertEqual(model.blocked, [PersonRow(userId: bob, name: "Bob", line: nil)])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsBlockedText.rawValue, "en"), "Lifting a block does not make you friends again: one of you has to ask.")

        await model.unblock(userId: bob)

        XCTAssertEqual(model.blocked, [])
        XCTAssertEqual(phone.bodies("POST", "/friends/unblock"), [["userId": .string(bob)]])
        XCTAssertEqual(model.friends, [])
    }

    @MainActor
    func test_FR_FRND_02_a_friend_who_is_gone_meanwhile_says_so_and_the_list_is_loaded_again() async throws {
        let phone = Phone()
        let (_, model, server) = try await openFriends(phone, overview(friends: [friend(BOB_FRIEND)]))
        phone.transport.on("POST", "/friends/remove") { _ in Reply.problem(404, "friend_not_found") }
        server.set(overview())

        model.askToRemove(userId: bob)
        await model.confirm()

        XCTAssertEqual(model.message, Phrase(.friendsProblemFriendGone, .text("Bob")))
        XCTAssertEqual(model.friends, [])
    }

    @MainActor
    func test_the_friends_cannot_be_loaded_it_says_so_and_tries_again_when_asked() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        for path in ["/friends", "/me/invite", "/friends/blocked"] {
            phone.transport.on("GET", path) { _ in throw ConnectionLost() }
        }
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))

        await model.open()

        XCTAssertEqual(model.loadProblem, Phrase(.problemNoConnection))
        XCTAssertFalse(model.isLoaded)
        XCTAssertEqual(model.friends, [])

        phone.givenFriends(overview(friends: [friend(BOB_FRIEND)]))
        await model.tryAgain()

        XCTAssertTrue(model.isLoaded)
        XCTAssertEqual(model.friends.map(\.name), ["Bob"])
        XCTAssertNil(model.loadProblem)
    }

    @MainActor
    func test_FR_FRND_01_the_invite_link_asks_its_owner_once_the_user_confirmed_it_when_opened_by_somebody_who_is_signed_in() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        let app = phone.app()

        // The app is opened with the link.
        app.openLink(try XCTUnwrap(URL(string: INVITE_URL)))
        await app.start()

        // The screen it ends on is the friends screen.
        XCTAssertEqual(app.route, .friends)
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        // Changed in slice 4 (the audit of slice 3, I3): a request from a link is asked first, and sent on `confirm()`.
        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
        await model.confirm()
        XCTAssertEqual(model.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": "K7M2QX9RTB"]])
    }

    @MainActor
    func test_FR_FRND_01_the_invite_link_of_somebody_who_is_signed_out_leads_through_the_login_and_then_asks_once_confirmed() async throws {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        app.openLink(try XCTUnwrap(URL(string: INVITE_URL)))
        await app.start()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(app.loginNotice, Phrase(.loginInvite))
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.loginInvite.rawValue, "en"), "Log in to answer the invitation. No account yet? Sign up first, then open the link again.")
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)

        phone.givenAnAccount(member())
        phone.givenFriends()
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(anna))) }
        let login = LoginModel(app: app)
        login.email = "anna@example.org"
        login.password = "correct horse battery"
        await login.logIn()

        await waitForRoute(app, .friends)
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        // Changed in slice 4 (the audit of slice 3, I3): a request from a link is asked first, and sent on `confirm()`.
        XCTAssertEqual(model.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
        await model.confirm()
        XCTAssertEqual(model.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))
        XCTAssertEqual(phone.bodies("POST", "/friends/requests"), [["code": "K7M2QX9RTB"]])
    }

    @MainActor
    func test_FR_FRND_01_the_invite_is_taken_once_and_another_visit_of_the_screen_asks_nobody_again() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        phone.givenRequestAnswers("pending", ERIN_FRIEND)
        let app = phone.app()
        app.openLink(try XCTUnwrap(URL(string: INVITE_URL)))
        await app.start()
        let first = try XCTUnwrap(FriendsModel(app: app))
        await first.open()
        // Changed in slice 4 (the audit of slice 3, I3): a request from a link is asked first, and sent on `confirm()`.
        XCTAssertEqual(first.question, .sendInvite(code: INVITE_CODE))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
        await first.confirm()
        XCTAssertEqual(first.status, Phrase(.friendsRequestSent, .text("Erin"), .text("Erin")))

        // Back to the dashboard and to the friends again (the web: the back button).
        app.show(.home)
        app.show(.friends)
        let again = try XCTUnwrap(FriendsModel(app: app))
        await again.open()

        XCTAssertEqual(phone.count("POST", "/friends/requests"), 1)
        XCTAssertNil(again.status)
        // Nothing holds the code any more.
        XCTAssertNil(app.heldInvite)
        XCTAssertNil(app.takeInvite())
    }

    @MainActor
    func test_FR_FRND_01_an_invite_link_without_a_usable_code_says_so_and_sends_nothing() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        let app = phone.app()
        app.openLink(try XCTUnwrap(URL(string: "https://app.example.org/invite#not-a-code")))
        await app.start()

        XCTAssertEqual(app.route, .friends)
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        XCTAssertTrue(model.isLoaded)
        XCTAssertEqual(model.message, Phrase(.friendsLinkBroken))
        XCTAssertEqual(phone.count("POST", "/friends/requests"), 0)
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsLinkBroken.rawValue, "en"), "This invite link is not complete. Ask for it again, or type the code in below.")
    }

    @MainActor
    func test_FR_I18N_01_the_friends_screen_in_German() async throws {
        let (app, model, _) = try await openFriends(
            Phone(),
            overview(friends: [friend(BOB_FRIEND)], incoming: [friendRequest(CAROL_FRIEND)]),
            language: .de
        )

        XCTAssertEqual(app.language, .de)
        let card = try XCTUnwrap(model.friends.first)
        XCTAssertEqual(card.level, Phrase(.friendsLevel, .number(4)))
        XCTAssertEqual(card.xp, Phrase(.friendsXp, .number(1250)))
        XCTAssertEqual(card.checkInStreak, Phrase(.friendsCheckInStreak, .number(6)))
        XCTAssertEqual(model.incoming.map(\.name), ["Carol"])
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.friendsTitle.rawValue, "de"), "Freunde")
        XCTAssertEqual(catalog.text(TextKey.friendsListTitle.rawValue, "de"), "Deine Freunde")
        XCTAssertEqual(catalog.text(TextKey.friendsLevel.rawValue, "de"), "Level %lld")
        XCTAssertEqual(catalog.entries[TextKey.friendsCheckInStreak.rawValue]?.texts["de"]?["other"], "Check-in-Serie: %lld Tage")
        XCTAssertEqual(catalog.text(TextKey.friendsAcceptName.rawValue, "de"), "%@ annehmen")
        XCTAssertEqual(catalog.text(TextKey.navToday.rawValue, "de"), "Heute")
    }
}
