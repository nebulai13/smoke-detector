import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Deleting the account (SRS FR-ACC-08, NFR-03; HLD §6.2 "Deleting the account"), ported from
// `web/src/app/delete-account.test.tsx`, one test per web test in the same order (each case of an `it.each` a test).
//
// Adapted:
// - The part is `SettingsModel.deletion`; the field is `password`, the tick `confirmed`. The field's type and
//   `autocomplete` are the view's (a secure field with the content type `.password`: hand check).
// - `localStorage` and the IndexedDB database → what the app keeps per account (`AccountDeviceData`) and the
//   logbook's ERASURE (`LogbookStore.erase()`, the audit's A4), seen through `StoreKnobs`.
// - "Load the page again to find out" → `settings.delete.noAnswerApp` (an app is not reloaded).
// - The word on the login: `AppModel.loginWord` (in the account's language), taken once by the login.
// Dropped, with their native counterpart:
// - "when somebody else signed in in another tab meanwhile, the answer does not end their session" (no tabs: on the
//   phone nobody else can sign in while the settings are shown).
// - "NFR-09: the word comes into a region that was there before it" (the view's: the login announces `loginWord`; hand
//   check).

/// The phone, its app with knobbed stores, and the settings opened (the deletion's part is `model.deletion`).
@MainActor
private func openForDeletion(
    _ phone: Phone,
    me: JSONValue = member(),
    knobs: StoreKnobs = StoreKnobs(),
    push: PushSetup? = nil,
    file: StaticString = #filePath,
    line: UInt = #line
) async throws -> (AppModel, SettingsModel) {
    phone.givenSomebodyIsSignedIn(me)
    phone.givenSettings()
    let app = phone.app(knobs: knobs, accountData: phone.accountData)
    app.push = push
    await app.start()
    XCTAssertEqual(app.route, .home, file: file, line: line)
    app.show(.settings)
    let model = try XCTUnwrap(SettingsModel(app: app), file: file, line: line)
    await model.open()
    return (app, model)
}

extension Phone {
    /// `DELETE /me` answers; returns the passwords and the `Authorization` it was asked with. A logout is answered and
    /// noted in `logouts` (the tests expect none).
    func givenDeletionAnswers(_ answer: @escaping @Sendable () async throws -> HTTPResponse) -> (asked: Locked<[(password: String?, authorization: String?)]>, logouts: Locked<Int>) {
        let asked = Locked<[(password: String?, authorization: String?)]>([])
        let logouts = Locked(0)
        transport.on("DELETE", "/me") { request in
            asked.withLock { $0.append((string(body(of: request)?["password"]), header("Authorization", of: request))) }
            return try await answer()
        }
        transport.on("POST", "/auth/logout") { _ in
            logouts.withLock { $0 += 1 }
            return Reply.noContent()
        }
        return (asked, logouts)
    }
}

final class DeleteAccountTests: XCTestCase {
    private let password = "correct horse battery"

    @MainActor
    func test_FR_ACC_08_the_settings_say_what_deleting_means_before_anything_can_be_sent() async throws {
        let phone = Phone()
        let (asked, _) = phone.givenDeletionAnswers { Reply.noContent() }
        let (_, model) = try await openForDeletion(phone)
        let deletion = model.deletion

        XCTAssertTrue(try words([.settingsDeleteAbout])[0].contains("everything stored about you is deleted at once and cannot be restored"))
        XCTAssertTrue(try words([.settingsDeleteAbout])[0].contains("Running duels end"))

        await deletion.delete()
        XCTAssertEqual(deletion.passwordProblem, Phrase(.settingsDeletePasswordRequired))
        XCTAssertEqual(deletion.confirmProblem, Phrase(.settingsDeleteConfirmRequired))
        XCTAssertEqual(try words([.settingsDeletePasswordRequired, .settingsDeleteConfirmRequired]), ["Enter your password.", "Tick the box to confirm."])

        deletion.password = password
        await deletion.delete()
        XCTAssertNil(deletion.passwordProblem)
        XCTAssertEqual(deletion.confirmProblem, Phrase(.settingsDeleteConfirmRequired))
        XCTAssertEqual(asked.value.count, 0)
    }

    @MainActor
    func test_FR_ACC_08_with_the_password_and_the_tick_the_account_is_deleted_and_the_app_is_at_the_login_with_a_word_about_it() async throws {
        let phone = Phone()
        let (asked, logouts) = phone.givenDeletionAnswers { Reply.noContent() }
        let (app, model) = try await openForDeletion(phone)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        await waitForRoute(app, .login)
        XCTAssertEqual(app.takeLoginWord(), LoginWord(text: Phrase(.settingsDeleteDone), language: .en))
        XCTAssertNil(app.takeLoginWord(), "the word is said twice")
        XCTAssertEqual(try words([.settingsDeleteDone]), ["Your account and everything stored about you is deleted."])
        XCTAssertEqual(asked.value.map(\.password), [password])
        XCTAssertEqual(asked.value.map(\.authorization), ["Bearer \(tokenFor(anna))"])
        // The server ended every session: no logout is sent, none is owed, no new token is asked for.
        XCTAssertEqual(logouts.value, 0)
        XCTAssertFalse(phone.device.flags.isLogoutOwed())
        XCTAssertNil(phone.device.tokens.stored)
        XCTAssertEqual(phone.count("POST", "/auth/refresh"), 1)
        XCTAssertEqual(app.services.session.status, .signedOut)
        XCTAssertNil(app.services.session.accessToken)
    }

    @MainActor
    func test_FR_ACC_08_NFR_03_what_the_device_kept_for_the_account_is_removed_its_keys_and_its_waiting_logs() async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.noContent() }
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        phone.givenNoConnectionForLogs()
        let knobs = StoreKnobs()
        let (app, model) = try await openForDeletion(phone, knobs: knobs)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        await waitForRoute(app, .login)
        XCTAssertEqual(phone.accountData.forgotten, [anna])
        XCTAssertEqual(knobs.erasures, [anna], "the account's logbook was not erased")
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 0)
        XCTAssertNil(phone.lastAccount.stored)
    }

    @MainActor
    func test_FR_ACC_08_a_wrong_password_deletes_nothing_and_says_so_the_user_stays_signed_in() async throws {
        let phone = Phone()
        let (asked, logouts) = phone.givenDeletionAnswers { Reply.problem(401, "invalid_credentials") }
        let (app, model) = try await openForDeletion(phone)
        model.deletion.password = "not my password"
        model.deletion.confirmed = true

        await model.deletion.delete()

        XCTAssertEqual(model.deletion.message, Phrase(.settingsDeleteWrongPassword))
        XCTAssertEqual(try words([.settingsDeleteWrongPassword]), ["That is not your password. Nothing was deleted."])
        XCTAssertEqual(asked.value.count, 1)
        XCTAssertEqual(phone.count("POST", "/auth/refresh"), 1)
        XCTAssertEqual(logouts.value, 0)
        XCTAssertEqual(app.services.session.status, .signedIn)
        XCTAssertEqual(app.route, .settings)
        XCTAssertEqual(model.deletion.password, "")
        XCTAssertTrue(model.deletion.confirmed)
    }

    @MainActor
    private func tooMany(seconds: Int, minutes: Int, words expected: String, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.problem(429, "rate_limited", headers: ["Retry-After": String(seconds)]) }
        let (app, model) = try await openForDeletion(phone, file: file, line: line)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        XCTAssertEqual(model.deletion.message, Phrase(.settingsDeleteTooMany, .number(minutes)), file: file, line: line)
        XCTAssertEqual(try words(Phrase(.settingsDeleteTooMany, .number(minutes))), expected, file: file, line: line)
        XCTAssertEqual(app.services.session.status, .signedIn, file: file, line: line)
        XCTAssertEqual(model.deletion.password, "", file: file, line: line)
    }

    @MainActor
    func test_FR_ACC_08_too_many_attempts_the_screen_says_how_long_the_server_asks_to_wait_900_s_and_that_nothing_was_deleted() async throws {
        try await tooMany(seconds: 900, minutes: 15, words: "Too many attempts. Nothing was deleted. Try again in 15 minutes.")
    }

    @MainActor
    func test_FR_ACC_08_too_many_attempts_the_screen_says_how_long_the_server_asks_to_wait_120_s_and_that_nothing_was_deleted() async throws {
        try await tooMany(seconds: 120, minutes: 2, words: "Too many attempts. Nothing was deleted. Try again in 2 minutes.")
    }

    @MainActor
    func test_FR_ACC_08_without_an_answer_the_screen_does_not_claim_either_way() async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { throw ConnectionLost() }
        let (app, model) = try await openForDeletion(phone)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        XCTAssertEqual(model.deletion.message, Phrase(.settingsDeleteNoAnswerApp))
        XCTAssertEqual(app.services.session.status, .signedIn)
        XCTAssertEqual(phone.accountData.forgotten, [], "something was forgotten on a guess")
        XCTAssertEqual(model.deletion.password, "")
    }

    @MainActor
    private func answerBetween(_ status: Int, file: StaticString = #filePath, line: UInt = #line) async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.text("<html><body>Gateway</body></html>", status: status) }
        let (app, model) = try await openForDeletion(phone, file: file, line: line)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        XCTAssertEqual(model.deletion.message, Phrase(.settingsDeleteNoAnswerApp), file: file, line: line)
        XCTAssertEqual(app.services.session.status, .signedIn, file: file, line: line)
    }

    @MainActor
    func test_FR_ACC_08_an_answer_502_of_something_between_the_app_and_the_server_does_not_claim_either_way() async throws {
        try await answerBetween(502)
    }

    @MainActor
    func test_FR_ACC_08_an_answer_503_of_something_between_the_app_and_the_server_does_not_claim_either_way() async throws {
        try await answerBetween(503)
    }

    @MainActor
    func test_FR_ACC_08_an_answer_504_of_something_between_the_app_and_the_server_does_not_claim_either_way() async throws {
        try await answerBetween(504)
    }

    @MainActor
    func test_FR_ACC_08_a_500_that_is_not_the_servers_own_word_does_not_claim_either_way() async throws {
        try await answerBetween(500)
    }

    @MainActor
    func test_FR_ACC_08_an_error_of_the_server_says_that_nothing_was_deleted() async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.problem(500, "internal_error") }
        let (_, model) = try await openForDeletion(phone)
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        XCTAssertEqual(model.deletion.message, Phrase(.settingsDeleteServerFailed))
        XCTAssertEqual(try words([.settingsDeleteServerFailed]), ["The server could not delete the account. Nothing was deleted. Try again later."])
    }

    @MainActor
    func test_FR_ACC_08_a_second_tap_while_the_deletion_is_on_its_way_sends_nothing_more() async throws {
        let phone = Phone()
        let gate = Gate()
        let (asked, _) = phone.givenDeletionAnswers {
            await gate.wait()
            return Reply.noContent()
        }
        let (app, model) = try await openForDeletion(phone)
        model.deletion.password = password
        model.deletion.confirmed = true

        let first = await whileOnItsWay({ await model.deletion.delete() }, until: { asked.value.count == 1 })
        XCTAssertTrue(model.deletion.isBusy)
        model.deletion.password = password
        await model.deletion.delete()
        await gate.open()
        await first.value

        await waitForRoute(app, .login)
        XCTAssertEqual(asked.value.count, 1)
    }

    @MainActor
    func test_FR_ACC_08_the_password_is_not_kept_anywhere_on_the_device() async throws {
        let phone = Phone()
        let started = Date().addingTimeInterval(-1)
        _ = phone.givenDeletionAnswers { Reply.problem(401, "invalid_credentials") }
        let (app, model) = try await openForDeletion(phone)
        model.deletion.password = "a-password-nobody-should-find"
        model.deletion.confirmed = true

        await model.deletion.delete()
        XCTAssertNotNil(model.deletion.message)

        XCTAssertFalse(held(by: model).texts.contains { $0.contains("a-password-nobody-should-find") })
        XCTAssertNotEqual(phone.device.tokens.stored, "a-password-nobody-should-find")
        XCTAssertNotEqual(phone.lastAccount.stored, "a-password-nobody-should-find")
        XCTAssertEqual(filesHolding("a-password-nobody-should-find", since: started), [])
        XCTAssertFalse("\(DeleteMeRequest(password: "a-password-nobody-should-find"))".contains("a-password"))
        _ = app
    }

    @MainActor
    func test_NFR_03_a_logbook_the_dashboard_holds_open_is_erased_all_the_same() async throws {
        // Adapted from "a logbook that another tab holds open is let go and removed all the same": no tabs; the
        // dashboard's logbook (one per user in `Services`) holds a log that waits, and is erased by the deletion.
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.noContent() }
        phone.givenADashboard()
        phone.givenNoConnectionForLogs()
        phone.givenSettings()
        let knobs = StoreKnobs()
        let app = phone.app(knobs: knobs, accountData: phone.accountData)
        await app.start()
        let dashboard = try XCTUnwrap(DashboardModel(app: app, products: FakeLastProducts()))
        await dashboard.open()
        await dashboard.log()
        XCTAssertEqual(dashboard.waiting, Phrase(.dashboardWaiting, .number(1)))
        app.show(.settings)
        let model = try XCTUnwrap(SettingsModel(app: app))
        await model.open()
        model.deletion.password = password
        model.deletion.confirmed = true

        await model.deletion.delete()

        await waitForRoute(app, .login)
        XCTAssertEqual(knobs.erasures, [anna])
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 0)
    }

    @MainActor
    func test_FR_ACC_09_in_German() async throws {
        let phone = Phone()
        _ = phone.givenDeletionAnswers { Reply.noContent() }
        let (app, model) = try await openForDeletion(phone, me: member(locale: "de"))
        XCTAssertEqual(app.language, .de)

        await model.deletion.delete()
        XCTAssertEqual(try words([.settingsDeletePasswordRequired, .settingsDeleteConfirmRequired], "de"), ["Gib dein Passwort ein.", "Setze das Häkchen zur Bestätigung."])
        model.deletion.password = password
        model.deletion.confirmed = true
        await model.deletion.delete()

        // The login speaks the device's language again (English here): the account's language is gone with it. The
        // word about the deletion is in the language it was asked in.
        await waitForRoute(app, .login)
        XCTAssertEqual(app.language, .en)
        let word = try XCTUnwrap(app.takeLoginWord())
        XCTAssertEqual(word.language, .de)
        XCTAssertEqual(try words(word.text, "de"), "Dein Konto und alles, was über dich gespeichert war, ist gelöscht.")
    }
}
