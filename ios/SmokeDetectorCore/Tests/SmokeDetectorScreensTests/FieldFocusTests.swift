import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Found with the app running (UI test of the onboarding, 2026-12-16): after a check that failed, the view moves the
// focus to the first field with a problem, and SwiftUI then writes the text of the field back, unchanged. Writing the
// same text is not typing: the words at the field stay, else nobody ever reads them.

final class FieldFocusTests: XCTestCase {
    @MainActor
    private func signedOut() async -> (Phone, AppModel) {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app()
        await app.start()
        return (phone, app)
    }

    @MainActor
    func test_FR_PLAN_01_a_field_that_only_gets_the_focus_keeps_its_problem() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(newcomer())
        let app = phone.app()
        await app.start()
        let model = OnboardingModel(app: app)
        model.baseline = "0"
        model.target = "x"
        await model.save()

        model.baseline = "0"
        model.target = "x"
        model.goalMode = .reduce

        XCTAssertEqual(model.fieldErrors, [
            .startingBaseline: Phrase(.fieldStartingBaselineOutOfRange),
            .target: Phrase(.fieldTargetWrongType),
        ])
    }

    @MainActor
    func test_FR_ACC_03_a_field_of_the_login_that_only_gets_the_focus_keeps_its_problem() async {
        let (phone, app) = await signedOut()
        phone.transport.on("POST", "/auth/login") { _ in
            invalid((field: "email", code: "invalid_format"), (field: "password", code: "required"))
        }
        let model = LoginModel(app: app)
        model.email = "anna@example"
        model.password = "ten letters"
        await model.logIn()
        XCTAssertEqual(model.fieldErrors.count, 2)

        // The password may have been emptied by the model: what is there is written back.
        model.email = model.email + ""
        model.password = model.password + ""

        XCTAssertEqual(model.fieldErrors, [.email: Phrase(.fieldEmailInvalidFormat), .password: Phrase(.fieldPasswordRequired)])
    }

    @MainActor
    func test_FR_ACC_01_a_field_of_the_registration_that_only_gets_the_focus_keeps_its_problem() async {
        let (phone, app) = await signedOut()
        app.show(.register)
        phone.transport.on("GET", "/legal/consents") { _ in Reply.json(["age18": "draft-2", "art9": "draft-2", "privacy": "draft-2"]) }
        phone.transport.on("POST", "/auth/register") { _ in
            invalid((field: "displayName", code: "too_short"), (field: "email", code: "invalid_format"), (field: "password", code: "too_long"))
        }
        let model = RegisterModel(app: app)
        await model.load()
        model.displayName = "Anna"
        model.email = "anna@example"
        model.password = "a long enough password"
        model.consents = Set(ConsentKey.allCases)
        await model.register()
        XCTAssertEqual(model.fieldErrors.count, 3)

        model.displayName = model.displayName + ""
        model.email = model.email + ""
        model.password = model.password + ""

        XCTAssertEqual(model.fieldErrors.count, 3)
    }

    @MainActor
    func test_FR_ACC_04_the_address_for_a_new_password_that_only_gets_the_focus_keeps_its_problem() async {
        let (phone, app) = await signedOut()
        app.show(.forgotPassword)
        phone.transport.on("POST", "/auth/password-reset/request") { _ in invalid((field: "email", code: "invalid_format")) }
        let model = ForgotPasswordModel(app: app)
        model.email = "anna@example"
        await model.send()
        XCTAssertEqual(model.fieldErrors, [.email: Phrase(.fieldEmailInvalidFormat)])

        model.email = "anna@example"

        XCTAssertEqual(model.fieldErrors, [.email: Phrase(.fieldEmailInvalidFormat)])
    }

    @MainActor
    func test_FR_FRND_01_the_code_that_only_gets_the_focus_keeps_its_problem() async throws {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.givenFriends()
        let app = phone.app()
        await app.start()
        let model = try XCTUnwrap(FriendsModel(app: app))
        await model.open()
        model.code = "K7M2"
        await model.send()
        XCTAssertEqual(model.codeProblem, Phrase(.friendsCodeFormat))

        model.code = "K7M2"
        XCTAssertEqual(model.codeProblem, Phrase(.friendsCodeFormat))

        model.code = "K7M2Q"
        XCTAssertNil(model.codeProblem)
    }
}
