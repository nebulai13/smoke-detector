import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// The onboarding (HLD §6.2, slice 2; SRS FR-PLAN-01, FR-PLAN-03, LEG-04), ported from
// `web/src/app/onboarding.test.tsx`, one test per web test in the same order (each case of an `it.each` is a test of
// its own): somebody without a plan sets one before anything else, with `PUT /me/plan`. The number of today is asked
// once and cannot be changed afterwards.
//
// Adapted: "whatever page they asked for" is whatever `Route` is asked for; "an account that turns out to have no plan
// when the dashboard is asked for" is `AppModel.planIsMissing()` (the dashboard, which gets the `plan_required`, is a
// later slice); the language is `AppModel.language`; "says that the number cannot be changed later" checks the words
// of the hint in the catalog (the view shows them under the field). The view's job (hand checks): the number pad, the
// hint under the field, the focus on the first field with a problem.
// New: the health disclaimer (LEG-04), which the web's onboarding lacks.

final class OnboardingTests: XCTestCase {
    /// Somebody without a plan is signed in, at the onboarding.
    @MainActor
    private func open(_ me: JSONValue = newcomer()) async -> (Phone, AppModel, OnboardingModel) {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(me)
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .onboarding)
        return (phone, app, OnboardingModel(app: app))
    }

    /// `PUT /me/plan` answers with the account that now has a plan, and so does `GET /me` from then on.
    private func givenThePlanIsSaved(_ phone: Phone, _ me: JSONValue = newcomer()) {
        phone.transport.on("PUT", "/me/plan") { _ in
            phone.givenAnAccount(withPlan(me))
            return Reply.json(withPlan(me))
        }
    }

    @MainActor
    func test_FR_PLAN_01_somebody_without_a_plan_is_led_to_the_onboarding_whatever_is_asked_for() async {
        let (phone, app, _) = await open()

        for asked in [Route.home, .onboarding, .login, .register] {
            app.show(asked)
            XCTAssertEqual(app.route, .onboarding, "asked for \(asked)")
        }
        // Nothing of the dashboard was asked for: an unexpected request would fail this test.
        XCTAssertEqual(phone.transport.calls, ["POST /auth/refresh", "GET /me"])
    }

    @MainActor
    func test_FR_PLAN_01_somebody_with_a_plan_is_not_asked_again() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member())
        let app = phone.app()
        await app.start()

        app.show(.onboarding)

        XCTAssertEqual(app.route, .home)
    }

    @MainActor
    func test_FR_PLAN_01_nobody_who_is_signed_out_sees_the_onboarding() async {
        let phone = Phone()
        phone.givenNoConnection()
        phone.transport.on("POST", "/auth/refresh") { _ in Reply.problem(401, "invalid_refresh_token") }
        let app = phone.app()
        await app.start()

        app.show(.onboarding)

        XCTAssertEqual(app.route, .login)
    }

    @MainActor
    func test_FR_PLAN_01_starts_with_smoking_less_the_normal_pace_and_cigarettes() async {
        let (_, _, model) = await open()

        XCTAssertEqual(model.baseline, "")
        XCTAssertEqual(model.target, "")
        XCTAssertEqual(model.goalMode, .reduce)
        XCTAssertTrue(model.showsTarget)
        XCTAssertEqual(model.taperSpeed, .normal)
        XCTAssertEqual(TaperSpeed.allCases, [.gentle, .normal, .fast])
        XCTAssertEqual(model.product, .cigarette)
        // Every product of the contract can be chosen, in its order.
        XCTAssertEqual(model.products, [.cigarette, .rolled, .cigar, .pipe, .shisha, .vape, .heatedTobacco, .other])
    }

    @MainActor
    func test_FR_PLAN_01_saves_a_plan_to_smoke_less_and_shows_the_dashboard() async {
        let (phone, app, model) = await open()
        givenThePlanIsSaved(phone)

        model.baseline = "12"
        model.target = "6"
        await model.save()

        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(app.account?.onboardingComplete, true)
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["startingBaseline": 12, "goalMode": "reduce", "target": 6, "taperSpeed": "normal", "defaultProduct": "cigarette"]])
        // Sent for this account only (`api(for:)`): with its token.
        let request = phone.transport.sent.first { $0.method == "PUT" }
        XCTAssertEqual(header("Authorization", of: request), "Bearer \(tokenFor(anna))")
    }

    @MainActor
    func test_FR_PLAN_03_saves_a_plan_to_quit_with_target_0_the_pace_and_the_product_that_were_chosen() async {
        let (phone, app, model) = await open()
        givenThePlanIsSaved(phone)

        model.baseline = "20"
        model.goalMode = .quit
        // Quitting has no number to choose.
        XCTAssertFalse(model.showsTarget)
        model.taperSpeed = .gentle
        model.product = .vape
        await model.save()

        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["startingBaseline": 20, "goalMode": "quit", "target": 0, "taperSpeed": "gentle", "defaultProduct": "vape"]])
    }

    @MainActor
    func test_FR_PLAN_01_a_target_typed_before_choosing_to_quit_is_not_sent() async {
        let (phone, app, model) = await open()
        givenThePlanIsSaved(phone)

        model.baseline = "20"
        model.target = "5"
        model.goalMode = .quit
        await model.save()

        XCTAssertEqual(app.route, .home)
        let sent = phone.bodies("PUT", "/me/plan").first ?? nil
        XCTAssertEqual(sent?["goalMode"], "quit")
        XCTAssertEqual(sent?["target"], 0)
    }

    func test_FR_PLAN_01_says_that_the_number_cannot_be_changed_later() throws {
        let catalog = try Catalog.load()

        for (language, pattern) in [("en", "honest.*cannot be changed"), ("de", "ehrlich.*nicht mehr ändern")] {
            let hint = try XCTUnwrap(catalog.text(TextKey.onboardingBaselineHint.rawValue, language))
            XCTAssertNotNil(hint.range(of: pattern, options: [.regularExpression, .caseInsensitive]), "\(language): \(hint)")
        }
    }

    // "FR-PLAN-01: "%s" a day is not sent: %s"

    @MainActor
    private func checkBaseline(_ typed: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async {
        let (phone, app, model) = await open()

        model.baseline = typed
        model.target = "1"
        await model.save()

        // No handler for PUT /me/plan: a request would fail the test.
        XCTAssertEqual(model.fieldErrors[.startingBaseline], Phrase(words), file: file, line: line)
        XCTAssertEqual(app.route, .onboarding, file: file, line: line)
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0, file: file, line: line)
    }

    @MainActor
    func test_FR_PLAN_01_an_empty_number_a_day_is_not_sent_please_fill_in_a_number() async {
        await checkBaseline("", .fieldStartingBaselineRequired)
    }

    @MainActor
    func test_FR_PLAN_01_0_a_day_is_not_sent_a_whole_number_from_1_to_80() async {
        await checkBaseline("0", .fieldStartingBaselineOutOfRange)
    }

    @MainActor
    func test_FR_PLAN_01_81_a_day_is_not_sent_a_whole_number_from_1_to_80() async {
        await checkBaseline("81", .fieldStartingBaselineOutOfRange)
    }

    @MainActor
    func test_FR_PLAN_01_7_5_a_day_is_not_sent_a_whole_number_from_1_to_80() async {
        await checkBaseline("7.5", .fieldStartingBaselineOutOfRange)
    }

    @MainActor
    func test_FR_PLAN_01_ten_a_day_is_not_sent_a_whole_number_from_1_to_80() async {
        await checkBaseline("ten", .fieldStartingBaselineOutOfRange)
    }

    // "FR-PLAN-01: with 12 a day now, a target of "%s" is not sent: %s"

    @MainActor
    private func checkTarget(_ typed: String, _ words: TextKey, file: StaticString = #filePath, line: UInt = #line) async {
        let (phone, _, model) = await open()

        model.baseline = "12"
        model.target = typed
        await model.save()

        XCTAssertEqual(model.fieldErrors[.target], Phrase(words), file: file, line: line)
        XCTAssertNil(model.fieldErrors[.startingBaseline], file: file, line: line)
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0, file: file, line: line)
    }

    @MainActor
    func test_FR_PLAN_01_with_12_a_day_now_an_empty_target_is_not_sent_please_fill_in_a_number() async {
        await checkTarget("", .fieldTargetRequired)
    }

    @MainActor
    func test_FR_PLAN_01_with_12_a_day_now_a_target_of_0_is_not_sent_at_least_1() async {
        await checkTarget("0", .fieldTargetTooLow)
    }

    @MainActor
    func test_FR_PLAN_01_with_12_a_day_now_a_target_of_12_is_not_sent_less_than_now() async {
        await checkTarget("12", .fieldTargetMustBeBelowBaseline)
    }

    @MainActor
    func test_FR_PLAN_01_with_12_a_day_now_a_target_of_15_is_not_sent_less_than_now() async {
        await checkTarget("15", .fieldTargetMustBeBelowBaseline)
    }

    @MainActor
    func test_FR_PLAN_01_with_12_a_day_now_a_target_of_3_5_is_not_sent_a_whole_number() async {
        await checkTarget("3.5", .fieldTargetWrongType)
    }

    @MainActor
    func test_FR_PLAN_01_a_field_that_is_being_corrected_is_no_longer_marked() async {
        let (_, _, model) = await open()
        await model.save()
        XCTAssertNotNil(model.fieldErrors[.startingBaseline])
        XCTAssertNotNil(model.fieldErrors[.target])

        model.baseline = "1"

        XCTAssertNil(model.fieldErrors[.startingBaseline])
        XCTAssertNotNil(model.fieldErrors[.target])
    }

    @MainActor
    func test_FR_I18N_01_what_the_server_refuses_is_said_at_the_field_in_the_words_of_the_app() async {
        let (phone, app, model) = await open()
        phone.transport.on("PUT", "/me/plan") { _ in
            invalid((field: "startingBaseline", code: "out_of_range"), (field: "target", code: "goal_target_mismatch"))
        }

        model.baseline = "12"
        model.target = "6"
        await model.save()

        XCTAssertEqual(model.message, Phrase(.problemCheckFields))
        XCTAssertEqual(model.fieldErrors, [
            .startingBaseline: Phrase(.fieldStartingBaselineOutOfRange),
            .target: Phrase(.fieldTargetGoalTargetMismatch),
        ])
        XCTAssertEqual(app.route, .onboarding)
    }

    @MainActor
    func test_FR_I18N_01_a_refusal_about_something_the_form_does_not_show_is_said_in_general_words() async {
        let (phone, _, model) = await open()
        phone.transport.on("PUT", "/me/plan") { _ in invalid((field: "taperSpeed", code: "invalid_value")) }

        model.baseline = "12"
        model.target = "6"
        await model.save()

        XCTAssertEqual(model.message, Phrase(.problemUnexpected))
    }

    @MainActor
    func test_without_a_connection_it_says_so_keeps_what_was_typed_and_works_at_the_second_try() async {
        let (phone, app, model) = await open()
        phone.transport.on("PUT", "/me/plan") { _ in throw ConnectionLost() }

        model.baseline = "12"
        model.target = "6"
        await model.save()

        XCTAssertEqual(model.message, Phrase(.problemNoConnection))
        XCTAssertEqual(model.baseline, "12")
        XCTAssertEqual(model.target, "6")

        givenThePlanIsSaved(phone)
        await model.save()

        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 2)
    }

    @MainActor
    func test_a_second_tap_while_the_plan_is_on_its_way_sends_nothing() async {
        let (phone, app, model) = await open()
        let gate = Gate()
        phone.transport.on("PUT", "/me/plan") { _ in
            await gate.wait()
            phone.givenAnAccount(withPlan(newcomer()))
            return Reply.json(withPlan(newcomer()))
        }
        model.baseline = "12"
        model.target = "6"

        let first = await whileOnItsWay({ await model.save() }, until: { model.busy })
        XCTAssertTrue(model.busy)
        await model.save()
        await gate.open()
        await first.value

        XCTAssertEqual(app.route, .home)
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 1)
    }

    @MainActor
    func test_FR_PLAN_01_an_account_that_turns_out_to_have_no_plan_is_led_to_the_onboarding() async {
        // The account said "has a plan", the dashboard says `plan_required` (the plan of another device is not there
        // any more, or the two answers do not agree): the onboarding, not an error.
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(member())
        let app = phone.app()
        await app.start()
        XCTAssertEqual(app.route, .home)

        app.planIsMissing()

        XCTAssertEqual(app.route, .onboarding)
    }

    @MainActor
    func test_the_account_cannot_be_loaded_it_says_so_and_tries_again_when_asked() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn()
        phone.transport.on("GET", "/me") { _ in Reply.problem(503, "service_unavailable") }
        let app = phone.app()

        await app.start()

        XCTAssertEqual(app.route, .startFailed)
        XCTAssertEqual(app.problem, Phrase(.problemServer))

        phone.givenAnAccount(member())
        await app.tryAgain()

        XCTAssertEqual(app.route, .home)
    }

    @MainActor
    func test_the_onboarding_has_a_way_out_logging_out() async {
        let (phone, app, model) = await open()
        phone.transport.on("POST", "/auth/logout") { _ in Reply.noContent() }

        await model.logOut()

        await waitForRoute(app, .login)
        XCTAssertEqual(phone.count("POST", "/auth/logout"), 1)
    }

    @MainActor
    func test_FR_I18N_01_speaks_the_language_of_the_account_not_of_the_device() async {
        let phone = Phone()
        phone.givenSomebodyIsSignedIn(newcomer(locale: "de"))
        let app = phone.app(language: .en)

        await app.start()

        XCTAssertEqual(app.route, .onboarding)
        XCTAssertEqual(app.language, .de)
    }

    @MainActor
    func test_LEG_04_the_onboarding_shows_that_the_app_is_no_medical_advice() async {
        let (_, _, model) = await open()

        XCTAssertEqual(model.disclaimer, Phrase(.onboardingDisclaimer))
    }
}
