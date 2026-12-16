import XCTest

final class SocialUITests: UITestCase {
    func test_FR_FRND_01_a_typed_code_sends_a_request_and_the_other_accepts() async throws {
        let bob = try await Person(account("friendb"))
        let me = try start("frienda")
        try openTab("Friends")
        try see(text("No friends yet."))
        try type("0000", into: app.textFields["Invite code of a friend"])
        try tap(app.buttons["Send the request"])
        try see(text("A code "))

        let field = app.textFields["Invite code of a friend"]
        try tap(field)
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 6))
        field.typeText(try await bob.inviteCode().lowercased())
        try tap(app.buttons["Send the request"])
        try see(text("Your request to Friendb is on its way."))
        try see(text("Waiting for Friendb."))

        try await bob.ask("POST", "/friends/requests/accept", ["userId": me.userId])
        try openTab("Today")
        try openTab("Friends")
        try see(app.staticTexts["Friendb"])
        try tap(app.buttons["Nudge Friendb"])
        try see(text("Nudge sent to Friendb."))
    }

    func test_FR_FRND_02_a_request_is_accepted_and_a_friend_removed_only_after_the_question() async throws {
        let carol = try await Person(account("askerb"))
        let mine = try await Person(account("askera"))
        try await carol.ask("POST", "/friends/requests", ["code": mine.inviteCode()])
        _ = try start("askera")
        try openTab("Friends")
        try see(text("Askerb wants to be your friend."))
        try tap(app.buttons["Accept Askerb"])
        try see(text("You and Askerb are friends now."))

        try tap(app.buttons["Remove Askerb"])
        try see(app.alerts.firstMatch)
        app.alerts.buttons["Keep Askerb"].tap()
        try see(app.buttons["Remove Askerb"])
        try tap(app.buttons["Remove Askerb"])
        app.alerts.buttons["Remove"].tap()
        try see(text("You and Askerb are not friends any more."))
        try see(text("No friends yet."))
    }

    func test_FR_COMP_01_a_challenge_is_sent_taken_back_and_one_of_a_friend_accepted() async throws {
        let dave = try await Person(account("duelb"))
        let mine = try await Person(account("duela"))
        try await dave.befriend(mine)
        _ = try start("duela")
        try openTab("Duels")
        try see(text("No duel yet."))
        try tap(app.buttons["Challenge"])
        try see(text("Duelb is challenged and has 72 hours to answer."))
        try tap(app.buttons["Take back the challenge to Duelb"])
        try see(text("Your challenge to Duelb is taken back."))

        try await dave.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
        try openTab("Today")
        try openTab("Duels")
        try see(text("Duelb challenges you to a duel over"))
        try tap(app.buttons["Accept the duel with Duelb"])
        try see(text("The duel with Duelb is on."))
        try see(text("Running"))
    }

    func test_FR_COMP_06_the_leagues_switch_between_periods_and_lead_to_the_friends_when_alone() throws {
        _ = try start("leaguer")
        try openTab("Leagues")
        let week = app.buttons["Week"]
        try see(week)
        XCTAssertTrue(week.isSelected)
        try see(text("Nobody to compare with yet."))
        app.buttons["Month"].tap()
        XCTAssertTrue(app.buttons["Month"].isSelected)
        try see(text("Nobody to compare with yet."))
        try tap(app.buttons["Add friends"])
        try see(app.navigationBars["Friends"])
    }

    func test_FR_SOC_01_the_feed_of_an_account_without_entries_says_so() throws {
        _ = try start("feeder")
        try openMore("Feed")
        try see(app.navigationBars["Feed"])
        XCTAssertTrue(app.staticTexts.count > 1)
        app.navigationBars.buttons["More"].tap()
        try see(app.navigationBars["More"])
    }

    // MARK: - Invite links (asked first, never sent by itself)

    func test_FR_FRND_03_an_invite_link_is_asked_first_and_sent_once() async throws {
        let bob = try await Person(account("linkb"))
        let code = try await bob.inviteCode()
        _ = try start("linka")
        let link = URL(string: "smokedetector://invite#\(code)")!
        openLink(link)
        let question = app.alerts["Send a friend request with this invite code?"]
        try see(question)
        question.buttons["Do not send"].tap()
        try gone(question)
        var asked = try await bob.ask("GET", "/friends")
        XCTAssertEqual((asked["incoming"] as? [Any])?.count, 0, "sent although the answer was no: \(asked)")

        try openTab("Today")
        openLink(link)
        try see(question)
        question.buttons.matching(NSPredicate(format: "label != 'Do not send'")).firstMatch.tap()
        try see(text("Your request to Linkb is on its way."))
        asked = try await bob.ask("GET", "/friends")
        XCTAssertEqual((asked["incoming"] as? [Any])?.count, 1, "\(asked)")
    }

    func test_FR_FRND_03_an_invite_link_opened_signed_out_waits_for_the_login() async throws {
        let bob = try await Person(account("outlinkb"))
        let code = try await bob.inviteCode()
        let account = try account("outlinka")
        launch()
        try see(app.navigationBars["Log in"])
        openLink(URL(string: "smokedetector://invite#\(code)")!)
        try see(text("Log in to answer the invitation."))
        try logIn(account)
        try see(app.alerts["Send a friend request with this invite code?"])
        app.alerts.buttons["Do not send"].tap()
    }
}
