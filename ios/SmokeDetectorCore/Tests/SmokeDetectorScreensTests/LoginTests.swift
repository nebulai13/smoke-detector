import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The login (HLD §6.2; FR-ACC-03, FR-ACC-04, NFR-05), ported from `web/src/app/login.test.tsx`, one test per web test
// in the same order.
//
// Adapted: the refresh token is asked for in the body, not as a cookie (`refreshIn: body`); "the problem is where the
// screen reader is next" keeps its model part (the button is usable again, the problem is there). The focus itself is
// the view's job and is on the list of hand checks (`ios/README.md`).
// Dropped (the view's job, on the list of hand checks): "the fields say what they are to the browser and to a screen
// reader" (content types, a secure field) and "each screen has a title of its own and takes the focus to its heading".

final class LoginTests: XCTestCase {
    /// A phone where nobody is signed in, at the login; whoever gets a session has an account with a plan.
    @MainActor
    private func openLogin() async -> (Phone, AppModel, LoginModel) {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        phone.givenAnAccount(member())
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .login)
        return (phone, app, LoginModel(app: app))
    }

    @MainActor
    private func fillIn(_ login: LoginModel, email: String = "anna@example.org", password: String = "correct horse battery") {
        login.email = email
        login.password = password
    }

    @MainActor
    func test_FR_ACC_04_logs_in_with_address_and_password_asks_for_the_refresh_token_in_the_body_and_shows_the_home_screen() async {
        let (phone, app, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(anna))) }

        fillIn(login)
        await login.logIn()

        await waitForRoute(app, .home)
        // The password as it was typed, nothing trimmed.
        XCTAssertEqual(phone.bodies("POST", "/auth/login"), [["email": "anna@example.org", "password": "correct horse battery", "refreshIn": "body"]])
        XCTAssertEqual(app.services.session.status, .signedIn)
    }

    @MainActor
    func test_FR_ACC_04_a_login_that_does_not_succeed_says_the_same_for_every_reason_and_offers_the_confirmation_link_again() async {
        let (phone, app, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }

        fillIn(login)
        await login.logIn()

        // An unknown address, a wrong password, a registration that is not confirmed: one answer (the server's rule).
        XCTAssertEqual(login.problem, LoginProblem(text: Phrase(.problemInvalidCredentials), offersReset: false))
        XCTAssertEqual(app.route, .login)
        // What was typed stays, so that a typo can be corrected.
        XCTAssertEqual(login.email, "anna@example.org")
        XCTAssertTrue(login.offersResend)
    }

    @MainActor
    func test_FR_ACC_04_the_message_of_the_last_try_is_gone_when_the_next_one_is_stopped_at_a_field() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }
        fillIn(login)
        await login.logIn()
        XCTAssertNotNil(login.problem)

        login.password = ""
        await login.logIn()

        XCTAssertEqual(login.fieldErrors, [.password: Phrase(.fieldPasswordRequired)])
        XCTAssertNil(login.problem)
        XCTAssertEqual(phone.count("POST", "/auth/login"), 1)
    }

    @MainActor
    func test_FR_ACC_03_the_confirmation_link_is_asked_for_again_for_the_address_that_was_typed_and_the_answer_tells_nothing() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }
        phone.transport.on("POST", "/auth/resend-verification") { _ in verificationSent() }
        fillIn(login)
        await login.logIn()
        XCTAssertTrue(login.offersResend)

        await login.resendConfirmation()

        XCTAssertEqual(login.notice, Phrase(.loginResent))
        XCTAssertEqual(phone.bodies("POST", "/auth/resend-verification"), [["email": "anna@example.org"]])
    }

    @MainActor
    func test_FR_ACC_04_too_many_attempts_say_how_long_to_wait() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "540"]) }

        fillIn(login)
        await login.logIn()

        // Up to a quarter of an hour it is this device that guessed too often: nothing else to offer.
        XCTAssertEqual(login.problem, LoginProblem(text: Phrase(.problemRateLimited, .number(9)), offersReset: false))
    }

    @MainActor
    func test_FR_ACC_04_a_wait_of_more_than_a_quarter_of_an_hour_means_the_address_is_locked_for_everybody_and_the_reset_is_offered() async {
        let (phone, app, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "901"]) }

        fillIn(login)
        await login.logIn()

        // Somebody guessed from many places. A password reset clears that count (the contract's note).
        XCTAssertEqual(login.problem, LoginProblem(text: Phrase(.loginLockedForEverybody, .number(16)), offersReset: true))
        app.show(.forgotPassword)
        XCTAssertEqual(app.route, .forgotPassword)
    }

    @MainActor
    func test_NFR_09_after_a_problem_that_belongs_to_no_field_the_button_can_be_used_again() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }

        fillIn(login)
        await login.logIn()

        // The view moves the focus to the problem (hand check); the model must not leave the button disabled.
        XCTAssertNotNil(login.problem)
        XCTAssertFalse(login.busy)
    }

    @MainActor
    func test_a_connection_that_fails_says_so_and_the_form_can_be_sent_again() async {
        let (phone, app, login) = await openLogin()
        let attempts = Locked(0)
        phone.transport.on("POST", "/auth/login") { _ in
            let attempt = attempts.withLock { count -> Int in
                count += 1
                return count
            }
            if attempt == 1 {
                throw ConnectionLost()
            }
            return Reply.json(sessionAnswer(access: tokenFor(anna)))
        }

        fillIn(login)
        await login.logIn()
        XCTAssertEqual(login.problem?.text, Phrase(.problemNoConnection))

        await login.logIn()
        await waitForRoute(app, .home)
    }

    @MainActor
    func test_a_server_that_is_down_says_so_without_any_detail() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in
            Reply.problem(503, "service_unavailable", ["detail": "The database cannot be reached."])
        }

        fillIn(login)
        await login.logIn()

        // A key of the app's own words, nothing of the server's text.
        XCTAssertEqual(login.problem, LoginProblem(text: Phrase(.problemServer), offersReset: false))
    }

    @MainActor
    func test_what_the_server_says_about_a_field_is_shown_at_that_field_in_the_words_of_the_app() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in invalid((field: "email", code: "invalid_format")) }

        fillIn(login, email: "anna@example")
        await login.logIn()

        // Never the developer's text of the server: the words are a key of the app.
        XCTAssertEqual(login.fieldErrors, [.email: Phrase(.fieldEmailInvalidFormat)])
    }

    @MainActor
    func test_nothing_is_sent_twice_while_the_answer_is_on_its_way() async {
        let (phone, app, login) = await openLogin()
        let gate = Gate()
        phone.transport.on("POST", "/auth/login") { _ in
            await gate.wait()
            return Reply.json(sessionAnswer(access: tokenFor(anna)))
        }
        fillIn(login)

        let first = await whileOnItsWay({ await login.logIn() }, until: { login.busy })
        XCTAssertTrue(login.busy)
        await login.logIn()
        await gate.open()
        await first.value

        await waitForRoute(app, .home)
        XCTAssertEqual(phone.count("POST", "/auth/login"), 1)
    }

    @MainActor
    func test_leads_to_the_registration() async {
        let (_, app, _) = await openLogin()

        app.show(.register)

        XCTAssertEqual(app.route, .register)
    }

    @MainActor
    func test_leads_to_the_password_reset() async {
        let (_, app, _) = await openLogin()

        app.show(.forgotPassword)

        XCTAssertEqual(app.route, .forgotPassword)
    }
}
