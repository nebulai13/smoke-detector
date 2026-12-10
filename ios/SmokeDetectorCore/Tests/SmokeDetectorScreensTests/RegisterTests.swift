import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The registration (HLD §6.2; FR-ACC-01, FR-ACC-02, FR-ACC-03, LEG-03), ported from `web/src/app/register.test.tsx`,
// one test per web test in the same order: the three consents are given to the texts this build of the app shows,
// and each is sent with the version of its text.
//
// Adapted: "this page is out of date, load it again" is "this version of the app is out of date" (an app gets newer
// consent texts by an update, not by a reload: LEG-03); the time zone is the device's (`AppModel.timeZone`); the
// accessible descriptions of the fields are `fieldErrors` and `missingConsents`. The view's job (hand checks): the
// content types of the fields, the password hint under its field, and that none of the three toggles is on at first
// on the screen.

private let consentsInForce: JSONValue = ["age18": "draft-2", "art9": "draft-2", "privacy": "draft-2"]

final class RegisterTests: XCTestCase {
    /// A phone where nobody is signed in, at the registration; the consent versions are not asked for yet.
    @MainActor
    private func openRegistration(language: Language = .en) async -> (Phone, AppModel, RegisterModel) {
        let phone = Phone()
        phone.givenNobodyIsSignedIn()
        let app = phone.app(language: language)
        await app.start()
        app.show(.register)
        XCTAssertEqual(app.route, .register)
        return (phone, app, RegisterModel(app: app))
    }

    private func givenTheTextsAreInForce(_ phone: Phone) {
        phone.transport.on("GET", "/legal/consents") { _ in Reply.json(consentsInForce) }
    }

    @MainActor
    private func fillIn(_ model: RegisterModel, password: String = "correct horse battery", consents: Set<ConsentKey> = Set(ConsentKey.allCases)) {
        model.displayName = "Anna"
        model.email = "anna@example.org"
        model.password = password
        model.consents = consents
    }

    @MainActor
    func test_FR_ACC_01_registers_with_name_address_password_and_the_three_consents_and_says_to_look_into_the_inbox() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in verificationSent() }
        await model.load()

        fillIn(model)
        await model.register()

        XCTAssertEqual(model.stage, .sent(email: "anna@example.org"))
        // Whether or not the address had an account already: the same words (the server's rule). Not "we have sent":
        // the mail is queued and goes out a minute or two later.
        XCTAssertEqual(model.sentTo, Phrase(.inboxSentTo, .text("anna@example.org")))
        // Sending again is not the first thing to do about an empty inbox: it is behind "Nothing arrived?".
        XCTAssertFalse(model.nothingArrivedOpen)
        XCTAssertEqual(phone.bodies("POST", "/auth/register"), [[
            "email": "anna@example.org",
            "password": "correct horse battery",
            "displayName": "Anna",
            "avatar": "avatar-01",
            "locale": "en",
            "timeZone": "Europe/Vienna",
            "consents": [
                "age18": ["accepted": true, "version": "draft-2"],
                "art9": ["accepted": true, "version": "draft-2"],
                "privacy": ["accepted": true, "version": "draft-2"],
            ],
        ]])
    }

    @MainActor
    func test_FR_ACC_02_shows_the_three_consents_each_with_its_text_and_none_is_given_for_the_user() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)

        await model.load()

        XCTAssertEqual(model.stage, .form)
        XCTAssertEqual(ConsentKey.allCases, [.age18, .art9, .privacy])
        XCTAssertEqual(ConsentKey.allCases.map(\.text), [.consentAge18, .consentArt9, .consentPrivacy])
        XCTAssertEqual(model.consents, [])
        XCTAssertEqual(model.missingConsents, [])
    }

    @MainActor
    func test_FR_ACC_02_without_all_three_consents_nothing_is_sent_and_each_missing_one_says_so() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        await model.load()
        fillIn(model, consents: [.age18])

        await model.register()

        XCTAssertEqual(model.missingConsents, [.art9, .privacy])
        XCTAssertEqual(model.fieldErrors, [:])
        XCTAssertEqual(model.stage, .form)
        // No request went out: an unexpected one would fail this test.
        XCTAssertEqual(phone.count("POST", "/auth/register"), 0)
    }

    @MainActor
    func test_LEG_03_when_the_texts_in_force_are_newer_than_the_ones_this_app_has_it_offers_no_form_but_says_to_update() async {
        let (phone, _, model) = await openRegistration()
        phone.transport.on("GET", "/legal/consents") { _ in Reply.json(consentsInForce.merging(["art9": "a-newer-version"])) }

        await model.load()

        XCTAssertEqual(model.stage, .outdated)
        XCTAssertEqual(model.message, Phrase(.registerOutdatedApp))
    }

    @MainActor
    func test_LEG_03_texts_that_changed_between_the_look_and_the_registration_lead_to_the_same() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in invalid((field: "consents.privacy.version", code: "outdated_version")) }
        await model.load()

        fillIn(model)
        await model.register()

        XCTAssertEqual(model.stage, .outdated)
        XCTAssertEqual(model.message, Phrase(.registerOutdatedApp))
    }

    @MainActor
    func test_the_versions_cannot_be_read_it_says_so_and_tries_again_when_asked() async {
        let (phone, _, model) = await openRegistration()
        phone.transport.on("GET", "/legal/consents") { _ in Reply.problem(503, "service_unavailable") }

        await model.load()

        XCTAssertEqual(model.stage, .failed)
        XCTAssertEqual(model.message, Phrase(.problemServer))

        givenTheTextsAreInForce(phone)
        await model.load()

        XCTAssertEqual(model.stage, .form)
        XCTAssertNil(model.message)
    }

    @MainActor
    func test_FR_ACC_01_a_password_under_ten_characters_is_said_at_the_field_before_anything_is_sent() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        await model.load()

        fillIn(model, password: "too short")
        await model.register()

        XCTAssertEqual(model.fieldErrors, [.password: Phrase(.commonPasswordTooShort)])
        XCTAssertEqual(model.stage, .form)
        XCTAssertEqual(phone.count("POST", "/auth/register"), 0)
    }

    @MainActor
    func test_FR_ACC_01_what_the_server_says_about_each_field_is_shown_at_that_field_in_the_words_of_the_app() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in
            invalid((field: "displayName", code: "too_short"), (field: "email", code: "invalid_format"), (field: "password", code: "too_long"))
        }
        await model.load()

        fillIn(model)
        await model.register()

        XCTAssertEqual(model.fieldErrors, [
            .displayName: Phrase(.fieldDisplayNameTooShort),
            .email: Phrase(.fieldEmailInvalidFormat),
            .password: Phrase(.fieldPasswordTooLong),
        ])
        XCTAssertEqual(model.stage, .form)
        // What was typed stays.
        XCTAssertEqual(model.displayName, "Anna")
    }

    @MainActor
    func test_FR_ACC_01_too_many_registrations_say_how_long_to_wait() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in Reply.problem(429, "rate_limited", headers: ["Retry-After": "90"]) }
        await model.load()

        fillIn(model)
        await model.register()

        XCTAssertEqual(model.message, Phrase(.problemRateLimited, .number(2)))
        XCTAssertEqual(model.stage, .form)
    }

    @MainActor
    func test_FR_ACC_03_from_the_inbox_screen_the_link_can_be_asked_for_again() async {
        let (phone, _, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in verificationSent() }
        phone.transport.on("POST", "/auth/resend-verification") { _ in verificationSent() }
        await model.load()
        fillIn(model)
        await model.register()
        XCTAssertEqual(model.stage, .sent(email: "anna@example.org"))

        // What it costs (`mail.newLinkCost`), before it is done: behind "Nothing arrived?".
        model.toggleNothingArrived()
        XCTAssertTrue(model.nothingArrivedOpen)
        await model.resend()

        XCTAssertEqual(model.notice, Phrase(.inboxResent))
        XCTAssertEqual(phone.bodies("POST", "/auth/resend-verification"), [["email": "anna@example.org"]])
    }

    @MainActor
    func test_FR_I18N_01_registers_in_the_language_the_app_speaks() async {
        let (phone, _, model) = await openRegistration(language: .de)
        givenTheTextsAreInForce(phone)
        phone.transport.on("POST", "/auth/register") { _ in verificationSent() }
        await model.load()

        fillIn(model)
        await model.register()

        XCTAssertEqual(model.stage, .sent(email: "anna@example.org"))
        XCTAssertEqual(phone.bodies("POST", "/auth/register").first??["locale"], "de")
    }

    @MainActor
    func test_leads_to_the_login_for_somebody_who_has_an_account() async {
        let (phone, app, model) = await openRegistration()
        givenTheTextsAreInForce(phone)
        await model.load()
        XCTAssertEqual(model.stage, .form)

        app.show(.login)

        XCTAssertEqual(app.route, .login)
    }
}
