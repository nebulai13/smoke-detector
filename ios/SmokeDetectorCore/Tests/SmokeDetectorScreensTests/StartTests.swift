import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The start of the app (HLD §6.2 "The shell"; NFR-05), ported from `web/src/app/start.test.tsx`, one test per web
// test in the same order. Who is signed in is found out from the refresh token in the Keychain before anything is
// shown, and a screen that needs a user is shown to a user only.
//
// Adapted: the web's addresses are `Route` values, its links `AppModel.show(_:)`, `document.documentElement.lang` is
// `AppModel.language`. Dropped: "an address that does not exist says so and leads back" (the app has no addresses).
// On the phone, somebody who is not signed in has no refresh token, so the start asks the server nothing.

final class StartTests: XCTestCase {
    @MainActor
    func test_NFR_05_shows_that_it_is_loading_until_it_knows_whether_somebody_is_signed_in() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let gate = Gate()
        phone.transport.on("POST", "/auth/refresh") { _ in
            await gate.wait()
            return Reply.json(sessionAnswer(access: tokenFor(anna)))
        }
        let app = phone.app()

        let starting = Task { @MainActor in await app.start() }
        _ = await eventually { phone.count("POST", "/auth/refresh") == 1 }

        XCTAssertEqual(app.route, .loading)
        await gate.open()
        await starting.value
        XCTAssertEqual(app.route, .home)
    }

    @MainActor
    func test_FR_ACC_04_sends_somebody_who_is_not_signed_in_to_the_login() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(phone.transport.calls, [])
    }

    @MainActor
    func test_FR_ACC_04_shows_the_home_screen_to_somebody_who_is_signed_in_also_at_the_login_and_the_registration() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let app = phone.app()

        await app.start()
        XCTAssertEqual(app.route, .home)

        for asked in [Route.login, .register, .home] {
            app.show(asked)
            XCTAssertEqual(app.route, .home, "asked for \(asked)")
        }
    }

    @MainActor
    func test_FR_ACC_04_logging_out_ends_the_session_on_the_server_and_leads_to_the_login() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        await app.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
        XCTAssertEqual(app.services.session.status, .signedOut)
        XCTAssertNil(app.account)
    }

    @MainActor
    func test_FR_ACC_04_a_session_that_ends_while_the_app_is_open_leads_to_the_login() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        // The refresh token was revoked on another device: the next renewal fails.
        phone.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }
        _ = try? await app.services.session.refresh()

        await waitForRoute(app, .login)
    }

    @MainActor
    func test_without_a_connection_at_the_start_it_says_so_and_tries_again_when_asked() async {
        let phone = Phone()
        phone.givenNoConnection()
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .startFailed)
        XCTAssertEqual(app.problem, Phrase(.problemNoConnection))

        phone.givenSomebodyIsSignedIn()
        await app.tryAgain()

        XCTAssertEqual(app.route, .home)
        XCTAssertNil(app.problem)
    }

    @MainActor
    func test_FR_I18N_01_speaks_German_when_German_is_asked_for() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app(language: .de)

        await app.start()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(app.language, .de)
    }

    @MainActor
    func test_FR_I18N_01_speaks_English_when_English_is_asked_for() async {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app(language: .en)

        await app.start()

        XCTAssertEqual(app.route, .login)
        XCTAssertEqual(app.language, .en)
    }

    // New on the phone (the web checks it in `deviceMemory`'s callers; HLD §6.2 "Logging out with logs waiting"):
    // the logout of the shell is the web's `logOutHere`.
    @MainActor
    func test_NFR_03_logging_out_empties_the_accounts_logbook_and_forgets_what_the_device_keeps_for_it() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        try await phone.givenLogsWaiting(of: anna, [.cigarette, .cigarette])
        // The server cannot take them: they still wait when the user logs out.
        phone.transport.on("POST", "/logs/sync") { _ in Reply.problem(503, "service_unavailable") }
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)
        _ = await eventually { phone.count("POST", "/logs/sync") == 1 }

        await app.logOut()

        await waitForRoute(app, .login)
        let pending = try await phone.pending(of: anna)
        XCTAssertEqual(pending, 0)
        XCTAssertEqual(phone.accountData.forgotten, [anna])
        XCTAssertNil(phone.lastAccount.stored)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
    }
}
