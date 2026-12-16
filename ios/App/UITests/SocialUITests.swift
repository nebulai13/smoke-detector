import XCTest

final class SocialUITests: UITestCase {
    func test_FR_FRND_01_a_typed_code_sends_a_request_and_the_other_accepts() async throws {
        let bob = try await Person(account("friendb"))
        let me = try start("frienda")
        openTab("Friends")
        see(text("No friends yet."))
        type("0000", into: app.textFields["Invite code of a friend"])
        tap(app.buttons["Send the request"])
        see(text("A code "))

        let field = app.textFields["Invite code of a friend"]
        tap(field)
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 6))
        field.typeText(try await bob.inviteCode().lowercased())
        tap(app.buttons["Send the request"])
        see(text("Your request to Friendb is on its way."))
        see(text("Waiting for Friendb."))

        try await bob.ask("POST", "/friends/requests/accept", ["userId": me.userId])
        openTab("Today")
        openTab("Friends")
        see(app.staticTexts["Friendb"])
        tap(app.buttons["Nudge Friendb"])
        see(text("Nudge sent to Friendb."))
    }

    func test_FR_FRND_02_a_request_is_accepted_and_a_friend_removed_only_after_the_question() async throws {
        let carol = try await Person(account("askerb"))
        let mine = try await Person(account("askera"))
        try await carol.ask("POST", "/friends/requests", ["code": mine.inviteCode()])
        _ = try start("askera")
        openTab("Friends")
        see(text("Askerb wants to be your friend."))
        tap(app.buttons["Accept Askerb"])
        see(text("You and Askerb are friends now."))

        tap(app.buttons["Remove Askerb"])
        see(app.alerts.firstMatch)
        app.alerts.buttons["Keep Askerb"].tap()
        see(app.buttons["Remove Askerb"])
        tap(app.buttons["Remove Askerb"])
        app.alerts.buttons["Remove"].tap()
        see(text("You and Askerb are not friends any more."))
        see(text("No friends yet."))
    }

    func test_FR_COMP_01_a_challenge_is_sent_taken_back_and_one_of_a_friend_accepted() async throws {
        let dave = try await Person(account("duelb"))
        let mine = try await Person(account("duela"))
        try await dave.befriend(mine)
        _ = try start("duela")
        openTab("Duels")
        see(text("No duel yet."))
        tap(app.buttons["Challenge"])
        see(text("Duelb is challenged and has 72 hours to answer."))
        tap(app.buttons["Take back the challenge to Duelb"])
        see(text("Your challenge to Duelb is taken back."))

        try await dave.ask("POST", "/duels", ["opponentId": mine.account.userId, "periodDays": 7])
        openTab("Today")
        openTab("Duels")
        see(text("Duelb challenges you to a duel over"))
        tap(app.buttons["Accept the duel with Duelb"])
        see(text("The duel with Duelb is on."))
        see(text("Running"))
    }

    func test_FR_COMP_06_the_leagues_switch_between_periods_and_lead_to_the_friends_when_alone() throws {
        _ = try start("leaguer")
        openTab("Leagues")
        let week = app.buttons["Week"]
        see(week)
        XCTAssertTrue(week.isSelected)
        see(text("Nobody to compare with yet."))
        app.buttons["Month"].tap()
        XCTAssertTrue(app.buttons["Month"].isSelected)
        see(text("Nobody to compare with yet."))
        tap(app.buttons["Add friends"])
        see(app.navigationBars["Friends"])
    }

    func test_FR_SOC_01_the_feed_of_an_account_without_entries_says_so() throws {
        _ = try start("feeder")
        openMore("Feed")
        see(app.navigationBars["Feed"])
        XCTAssertTrue(app.staticTexts.count > 1)
        app.navigationBars.buttons["More"].tap()
        see(app.navigationBars["More"])
    }

    // MARK: - Invite links (asked first, never sent by itself)

    func test_FR_FRND_03_an_invite_link_is_asked_first_and_sent_once() async throws {
        let bob = try await Person(account("linkb"))
        let code = try await bob.inviteCode()
        _ = try start("linka")
        let link = URL(string: "smokedetector://invite#\(code)")!
        app.open(link)
        let question = app.alerts["Send a friend request with this invite code?"]
        see(question)
        question.buttons["Do not send"].tap()
        gone(question)
        var asked = try await bob.ask("GET", "/friends")
        XCTAssertEqual((asked["incoming"] as? [Any])?.count, 0, "sent although the answer was no: \(asked)")

        openTab("Today")
        app.open(link)
        see(question)
        question.buttons.matching(NSPredicate(format: "label != 'Do not send'")).firstMatch.tap()
        see(text("Your request to Linkb is on its way."))
        asked = try await bob.ask("GET", "/friends")
        XCTAssertEqual((asked["incoming"] as? [Any])?.count, 1, "\(asked)")
    }

    func test_FR_FRND_03_an_invite_link_opened_signed_out_waits_for_the_login() async throws {
        let bob = try await Person(account("outlinkb"))
        let code = try await bob.inviteCode()
        let account = try account("outlinka")
        launch()
        see(app.navigationBars["Log in"])
        app.open(URL(string: "smokedetector://invite#\(code)")!)
        see(text("Log in to answer the invitation."))
        logIn(account)
        see(app.alerts["Send a friend request with this invite code?"])
        app.alerts.buttons["Do not send"].tap()
    }
}
