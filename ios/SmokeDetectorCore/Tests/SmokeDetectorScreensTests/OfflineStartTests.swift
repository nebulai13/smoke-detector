import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Starting without a connection (SRS FR-LOG-02; HLD §6.2; decided by the owner on 2026-12-08 in this narrow form),
// ported from `web/src/app/offline-start.test.tsx`, one test per web test in the same order: the phone remembers which
// account was last signed in here, and without a connection the app offers one thing: to log a session for that
// account, and to undo a log made in this visit. Nothing stored is shown: no name, no count, no history, not even how
// many logs were waiting before. The logs are sent only once the server has confirmed the session for the same
// account.
//
// Adapted: `localStorage` is `LastAccountStore`; the browser's `online` event is `AppEvent.connectionRestored`; "the
// language of the browser" is the device's. Dropped: "after the connection is back the app opens at its start, where
// the waiting logs are sent" (it opened the app at `/settings`: the app has no addresses, and always opens where
// `AppModel` leads; that the logs are sent is the next test but one). On the phone the account's logs are sent by the
// account gate (`AppModel`), not by a dashboard (a later slice).

final class OfflineStartTests: XCTestCase {
    /// A phone that remembers Anna and has no connection, at the offline start.
    @MainActor
    private func openOffline(language: Language = .en) async -> (Phone, AppModel, OfflineStartModel) {
        let phone = Phone(lastAccount: anna)
        phone.givenNoConnection()
        let app = phone.app(language: language)
        await app.start()
        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
        return (phone, app, OfflineStartModel(app: app, accountId: anna))
    }

    @MainActor
    func test_FR_LOG_02_a_device_that_was_signed_in_remembers_whose_it_was_and_nothing_else_about_them() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member(displayName: "Anna Example"))
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .home)
        // The store takes an id and nothing else (`LastAccountStore`).
        XCTAssertEqual(phone.lastAccount.stored, anna)
    }

    @MainActor
    func test_FR_LOG_02_without_a_connection_and_without_a_remembered_account_the_app_only_says_so_as_before() async {
        let phone = Phone()
        phone.givenNoConnection()
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .startFailed)
        XCTAssertEqual(app.problem, Phrase(.problemNoConnection))
    }

    @MainActor
    func test_FR_LOG_02_with_a_remembered_account_it_offers_to_log_and_shows_nothing_that_is_stored() async throws {
        let phone = Phone(lastAccount: anna)
        // Two logs were waiting from before, of another product than the first.
        try await phone.givenLogsWaiting(of: anna, [.vape, .vape])
        phone.givenNoConnection()
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
        let model = OfflineStartModel(app: app, accountId: anna)
        // Not even the product the account logged last (decided after an audit on 2026-12-09: it says what somebody
        // smokes): the first product is offered, and the others can be chosen.
        XCTAssertEqual(model.product, .cigarette)
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productCigarette)))
        XCTAssertEqual(model.products, [.cigarette, .rolled, .cigar, .pipe, .shisha, .vape, .heatedTobacco, .other])
        // Nothing of the account: no name, no count of today, no number of logs waiting from before.
        XCTAssertNil(app.account)
        XCTAssertNil(model.status)
        XCTAssertEqual(model.loggedThisVisit, 0)
        XCTAssertFalse(model.canUndo)
        XCTAssertNil(app.offlineNotice)
    }

    @MainActor
    func test_FR_LOG_02_a_log_made_there_waits_on_the_device_is_counted_for_this_visit_only_and_can_be_undone() async throws {
        let phone = Phone(lastAccount: anna)
        try await phone.givenLogsWaiting(of: anna, [.cigarette])
        phone.givenNoConnection()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
        let model = OfflineStartModel(app: app, accountId: anna)

        await model.log()

        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))
        var pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 2)

        await model.log()
        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(2)))

        // Undo takes back the last one of this visit, and never one from before.
        await model.undo()
        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))
        XCTAssertTrue(model.canUndo)
        await model.undo()
        XCTAssertFalse(model.canUndo)
        XCTAssertNil(model.status)
        await model.undo()
        pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    @MainActor
    func test_FR_LOG_02_another_product_can_be_chosen_for_the_log_and_nothing_remembers_the_choice() async throws {
        let (phone, app, model) = await openOffline()

        model.product = .vape
        XCTAssertEqual(model.logButton, Phrase(.dashboardLog, .key(.productVape)))
        await model.log()

        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))
        let waiting = try await phone.store(of: anna).takeBatch(after: 0, upTo: .max, limit: 10)
        XCTAssertEqual(waiting.map(\.item.productType), [.vape])
        // The next visit starts with the first product again.
        XCTAssertEqual(OfflineStartModel(app: app, accountId: anna).product, .cigarette)
        XCTAssertEqual(phone.lastAccount.stored, anna)
    }

    @MainActor
    func test_NFR_09_trying_again_while_there_is_still_no_connection_says_so() async {
        let (_, app, _) = await openOffline()

        await app.tryAgain()

        XCTAssertEqual(app.offlineNotice, Phrase(.offlineStillOffline))
        XCTAssertEqual(app.route, .offlineStart(accountId: anna))
        XCTAssertFalse(app.retrying)
    }

    @MainActor
    func test_FR_LOG_02_when_the_phone_says_the_connection_is_back_the_app_tries_by_itself() async {
        let (phone, app, _) = await openOffline()

        phone.givenSomebodyIsSignedIn(member())
        await app.handle(.connectionRestored)

        await waitForRoute(app, .home)
    }

    @MainActor
    func test_FR_LOG_02_when_the_connection_is_back_and_the_session_is_the_same_accounts_the_app_opens_and_the_logs_go_out() async throws {
        let (phone, app, model) = await openOffline()
        let sent = phone.givenLogsAreAccepted()
        await model.log()
        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))
        XCTAssertEqual(sent.value.count, 0)

        phone.givenSomebodyIsSignedIn(member())
        await app.tryAgain()

        XCTAssertEqual(app.route, .home)
        let wentOut = await eventually { sent.value.count == 1 }
        XCTAssertTrue(wentOut)
        XCTAssertEqual(sent.value.first?.authorization, "Bearer \(tokenFor(anna))")
        XCTAssertEqual(sent.value.first?.ids.count, 1)
        let emptied = await eventually { (try? await phone.pending(of: anna)) == 0 }
        XCTAssertTrue(emptied)
    }

    @MainActor
    func test_NFR_03_when_the_server_says_the_session_is_over_the_login_comes_the_device_forgets_whose_it_was_and_nothing_is_sent() async throws {
        let (phone, app, model) = await openOffline()
        let sent = phone.givenLogsAreAccepted()
        await model.log()
        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))

        phone.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }
        await app.tryAgain()

        await waitForRoute(app, .login)
        XCTAssertNil(phone.lastAccount.stored)
        XCTAssertEqual(sent.value.count, 0)
        // The log is not lost: it waits for that account's next login on this phone.
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 1)
    }

    @MainActor
    func test_NFR_03_when_the_session_turns_out_to_be_somebody_elses_their_app_opens_and_the_logs_are_not_sent_as_theirs() async throws {
        let (phone, app, model) = await openOffline()
        let sent = phone.givenLogsAreAccepted()
        await model.log()
        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))

        phone.givenSomebodyIsSignedIn(member(id: bob, displayName: "Bob"))
        await app.tryAgain()

        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(app.account?.id, bob)
        XCTAssertEqual(phone.lastAccount.stored, bob)
        // Give a sync that should not happen the time to happen.
        _ = await eventually(timeout: .milliseconds(200)) { sent.value.count > 0 }
        XCTAssertEqual(sent.value.count, 0)
        let annas = try await phone.pending(of: anna)
        let bobs = try await phone.pending(of: bob)
        XCTAssertEqual(annas, 1)
        XCTAssertEqual(bobs, 0)
    }

    @MainActor
    func test_NFR_03_logging_out_makes_the_device_forget_whose_it_was() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member())
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let app = phone.app()
        await app.start()
        XCTAssertEqual(phone.lastAccount.stored, anna)

        await app.logOut()

        await waitForRoute(app, .login)
        XCTAssertNil(phone.lastAccount.stored)
    }

    @MainActor
    func test_NFR_03_while_a_logout_is_still_owed_to_the_server_nothing_can_be_logged_without_a_connection() async {
        // Should the two ever be there together: the logout wins.
        let phone = Phone(refreshToken: "refresh-0", logoutOwed: true, lastAccount: anna)
        phone.transport.on("POST", "/auth/logout") { _ in throw ConnectionLost() }
        phone.transport.on("POST", "/auth/refresh") { _ in throw ConnectionLost() }
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .login)
    }

    @MainActor
    func test_FR_ACC_09_in_German_the_language_of_the_device_the_accounts_is_not_known_without_a_connection() async throws {
        let (_, app, model) = await openOffline(language: .de)

        XCTAssertEqual(app.language, .de)
        await model.log()

        XCTAssertEqual(model.status, Phrase(.offlineLogged, .number(1)))
        XCTAssertTrue(model.canUndo)
        // The German words of the screen (the view shows them in `app.language`).
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.text(TextKey.offlineTitle.rawValue, "de"), "Keine Verbindung")
        XCTAssertEqual(catalog.text(TextKey.offlineAbout.rawValue, "de"), "Du kannst jetzt eintragen. Es wird gesendet, sobald die Verbindung wieder da ist.")
        XCTAssertEqual(catalog.entries[TextKey.offlineLogged.rawValue]?.texts["de"]?["one"], "In diesem Besuch eingetragen: %lld. Der Eintrag wartet auf diesem Gerät.")
    }
}
