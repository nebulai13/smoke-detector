import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// What a second audit of the screens of slice 1 found (findings B1, B3).
//
// B1: an answer of `GET /me` or `PUT /me/plan` that arrives after the session ended (or became somebody else's) is
// dropped: it sets no account, the device does not remember it as the account last signed in, and the home screen does
// not open.
//
// B3: a password does not stay in memory longer than it is needed. Decided here which failures empty it too: the ones
// after which the user must type it again anyway. The login: `invalid_credentials` (the password was wrong, or the
// address). The registration: a refusal at the field `password` (the server's rules). Kept: a failure where the same
// password is right and can be sent again as it is (no connection, a failure of the server, too many tries), and the
// registration's refusals at other fields.

final class ScreensSecondAuditTests: XCTestCase {
    // MARK: B1

    @MainActor
    func test_NFR_03_an_account_that_arrives_after_the_session_ended_is_dropped() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member())
        let gate = Gate()
        let asked = Locked(false)
        phone.transport.on("GET", "/me") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(member())
        }
        let app = phone.app()
        let starting = Task { @MainActor in await app.start() }
        let onItsWay = await eventually { asked.value }
        XCTAssertTrue(onItsWay, "the account was never asked for")

        app.services.session.end()
        await gate.open()
        await starting.value

        XCTAssertNil(app.account)
        XCTAssertNil(phone.lastAccount.stored, "the device remembers an account whose session had ended")
        XCTAssertNotEqual(app.route, .home)
        await waitForRoute(app, .login)
    }

    @MainActor
    func test_NFR_03_a_plan_saved_after_logging_out_of_the_onboarding_opens_nothing() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(newcomer())
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }
        let gate = Gate()
        let asked = Locked(false)
        phone.transport.on("PUT", "/me/plan") { _ in
            asked.value = true
            await gate.wait()
            return Reply.json(withPlan(newcomer()))
        }
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .onboarding)
        let onboarding = OnboardingModel(app: app)
        onboarding.baseline = "12"
        onboarding.target = "6"
        let saving = Task { @MainActor in await onboarding.save() }
        let onItsWay = await eventually { asked.value }
        XCTAssertTrue(onItsWay, "the plan was never sent")

        await onboarding.logOut()
        await gate.open()
        await saving.value

        XCTAssertNil(app.account)
        XCTAssertNil(phone.lastAccount.stored, "the device remembers an account that logged out")
        XCTAssertEqual(app.route, .login)
    }

    // MARK: B3: the login

    @MainActor
    private func openLogin() async -> (Phone, AppModel, LoginModel) {
        let phone = Phone()
        phone.givenAnAccount(member())
        let app = phone.app()
        await app.start()
        let login = LoginModel(app: app)
        login.email = "anna@example.org"
        login.password = "correct horse battery"
        return (phone, app, login)
    }

    @MainActor
    func test_NFR_06_the_password_of_a_login_is_emptied_once_the_login_succeeded() async {
        let (phone, app, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in Reply.json(sessionAnswer(access: tokenFor(anna))) }

        await login.logIn()

        await waitForRoute(app, .home)
        XCTAssertEqual(login.password, "")
    }

    @MainActor
    func test_NFR_06_the_password_of_a_login_is_emptied_after_a_refusal_and_kept_without_a_connection() async {
        let (phone, _, login) = await openLogin()
        phone.transport.on("POST", "/auth/login") { _ in throw ConnectionLost() }

        await login.logIn()

        XCTAssertEqual(login.problem?.text, Phrase(.problemNoConnection))
        XCTAssertEqual(login.password, "correct horse battery", "the same password can be sent again as it is")

        phone.transport.on("POST", "/auth/login") { _ in Reply.problem(401, "invalid_credentials") }
        await login.logIn()

        XCTAssertEqual(login.problem?.text, Phrase(.problemInvalidCredentials))
        XCTAssertEqual(login.password, "", "a password the server refused stays in memory")
        XCTAssertEqual(login.email, "anna@example.org")
    }

    // MARK: B3: the registration

    @MainActor
    private func openRegistration() async -> (Phone, RegisterModel) {
        let phone = Phone()
        let app = phone.app()
        await app.start()
        app.show(.register)
        phone.transport.on("GET", "/legal/consents") { _ in Reply.json(["age18": "draft-2", "art9": "draft-2", "privacy": "draft-2"]) }
        let model = RegisterModel(app: app)
        await model.load()
        model.displayName = "Anna"
        model.email = "anna@example.org"
        model.password = "correct horse battery"
        model.consents = Set(ConsentKey.allCases)
        return (phone, model)
    }

    @MainActor
    func test_NFR_06_the_password_of_a_registration_is_emptied_when_the_mail_is_on_its_way() async {
        let (phone, model) = await openRegistration()
        phone.transport.on("POST", "/auth/register") { _ in verificationSent() }

        await model.register()

        XCTAssertEqual(model.stage, .sent(email: "anna@example.org"))
        XCTAssertEqual(model.password, "")
    }

    @MainActor
    func test_NFR_06_the_password_of_a_registration_is_emptied_after_a_refusal_at_its_field_and_kept_otherwise() async {
        let (phone, model) = await openRegistration()
        phone.transport.on("POST", "/auth/register") { _ in Reply.problem(503, "service_unavailable") }

        await model.register()

        XCTAssertEqual(model.message, Phrase(.problemServer))
        XCTAssertEqual(model.password, "correct horse battery", "the same password can be sent again as it is")

        phone.transport.on("POST", "/auth/register") { _ in invalid((field: "password", code: "too_short")) }
        await model.register()

        XCTAssertEqual(model.fieldErrors[.password], Phrase(.fieldPasswordTooShort))
        XCTAssertEqual(model.password, "", "a password the server refused stays in memory")
    }
}
