import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens
import XCTest

// Changing the plan after the onboarding (SRS FR-PLAN-01, FR-PLAN-03, FR-GAME-09; contract `PUT /me/plan`), ported from
// `web/src/app/plan-change.test.tsx` of the branch `dev/web-leftovers` (with `PlanSection.tsx` and `app/plan.ts` there),
// one test per web test in the same order. The part is `SettingsModel.plan`; its words are the app's own keys
// `settings.plan.*` until that branch is merged (the web's words, see `TextKey.slice4AppOnly`).
//
// Adapted: radios and the select are the part's values; "at the field" is `targetProblem`; "away and back" is a new
// `SettingsModel` made from the account the app holds.

final class PlanSettingsTests: XCTestCase {
    /// The server takes the plan and answers with the account and the plan as sent (and `answer` on top).
    private func givenThePlanIsSaved(_ phone: Phone, _ me: JSONValue, _ answer: [String: JSONValue] = [:]) {
        phone.transport.on("PUT", "/me/plan") { request in
            let sent = body(of: request) ?? [:]
            var plan = me["plan"] ?? [:]
            for name in ["goalMode", "target", "taperSpeed", "defaultProduct"] {
                if let value = sent[name] {
                    plan = plan.merging([name: value])
                }
            }
            return Reply.json(me.merging(["plan": plan.merging(answer)]))
        }
    }

    @MainActor
    func test_FR_PLAN_01_the_settings_show_the_plan_as_it_is_and_the_baseline_as_something_that_follows_the_logs() async throws {
        let me = memberWith(plan: planJSON(target: 4, taperSpeed: "gentle", product: "vape", baseline: 7.4, dailyLimit: 6))
        let (_, model, _) = try await openSettings(Phone(), me: me)

        let plan = model.plan
        XCTAssertEqual(plan.goalMode, .reduce)
        XCTAssertTrue(plan.asksTarget)
        XCTAssertEqual(plan.target, "4")
        XCTAssertEqual(plan.taperSpeed, .gentle)
        XCTAssertEqual(plan.product, .vape)
        XCTAssertEqual(try plan.baselineWords.map { try words($0) }, "Your baseline now: 7.4 a day. It follows what you log, week by week.")
        XCTAssertEqual(try plan.limitWords.map { try words($0) }, "Your limit today: 6.")
        XCTAssertNil(plan.pendingWords)
    }

    @MainActor
    func test_FR_PLAN_01_a_change_is_sent_without_a_baseline_and_the_screen_shows_the_plan_the_server_answered_with() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (app, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me, ["dailyLimit": 4])

        model.plan.target = "3"
        model.plan.taperSpeed = .fast
        model.plan.product = .shisha
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(try words([.settingsPlanSaved]), ["Plan saved. Nothing you reached is reset."])
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "reduce", "target": 3, "taperSpeed": "fast", "defaultProduct": "shisha"]])
        XCTAssertEqual(model.plan.limitWords, Phrase(.settingsPlanLimit, .number(4)))
        XCTAssertEqual(app.account?.plan?.dailyLimit, 4)
    }

    @MainActor
    func test_FR_PLAN_03_switching_to_quitting_sends_target_0_and_asks_for_no_number() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me, ["dailyLimit": 5])

        model.plan.goalMode = .quit
        XCTAssertFalse(model.plan.asksTarget)
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "quit", "target": 0, "taperSpeed": "normal", "defaultProduct": "cigarette"]])
        XCTAssertEqual(model.plan.goalMode, .quit)
    }

    @MainActor
    func test_FR_GAME_09_the_day_of_the_last_session_before_joining_is_sent_along_as_it_was() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON(extra: ["lastSessionBefore": "2026-11-01"]))
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        model.plan.taperSpeed = .fast
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "reduce", "target": 4, "taperSpeed": "fast", "defaultProduct": "cigarette", "lastSessionBefore": "2026-11-01"]])
    }

    @MainActor
    func test_FR_PLAN_01_a_target_that_is_not_below_the_baseline_is_said_at_the_field_before_anything_is_sent() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        // The baseline is 7.4: 8 is not below it.
        model.plan.target = "8"
        await model.plan.save()

        XCTAssertEqual(model.plan.targetProblem, Phrase(.fieldTargetMustBeBelowBaseline))
        XCTAssertTrue(try words([.fieldTargetMustBeBelowBaseline])[0].lowercased().contains("must be less than you smoke now"))
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0)
    }

    @MainActor
    func test_FR_PLAN_01_what_the_server_refuses_is_said_at_its_field_and_the_plan_stays_as_it_was() async throws {
        let phone = Phone()
        let (app, model, _) = try await openSettings(phone, me: memberWith(plan: planJSON()))
        phone.transport.on("PUT", "/me/plan") { _ in invalid((field: "target", code: "must_be_below_baseline")) }

        model.plan.target = "7"
        await model.plan.save()

        XCTAssertEqual(model.plan.targetProblem, Phrase(.fieldTargetMustBeBelowBaseline))
        XCTAssertNil(model.plan.status)
        XCTAssertEqual(app.account?.plan?.target, 4)
    }

    @MainActor
    func test_FR_PLAN_01_a_server_that_cannot_save_says_so_and_nothing_is_shown_as_saved() async throws {
        let phone = Phone()
        let (_, model, _) = try await openSettings(phone, me: memberWith(plan: planJSON()))
        phone.transport.on("PUT", "/me/plan") { _ in throw ConnectionLost() }

        model.plan.taperSpeed = .fast
        await model.plan.save()

        XCTAssertEqual(model.plan.message, Phrase(.problemNoConnection))
        XCTAssertNil(model.plan.status)
    }

    @MainActor
    func test_FR_PLAN_01_a_baseline_that_fell_below_the_target_that_is_kept_does_not_stop_a_change_of_the_pace() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON(target: 4, baseline: 3.2, dailyLimit: 4))
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        model.plan.taperSpeed = .gentle
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "reduce", "target": 4, "taperSpeed": "gentle", "defaultProduct": "cigarette"]])
    }

    @MainActor
    func test_FR_PLAN_01_the_same_target_typed_another_way_is_still_the_same_target() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON(target: 4, baseline: 3.2, dailyLimit: 4))
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        model.plan.target = " 04 "
        model.plan.taperSpeed = .gentle
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "reduce", "target": 4, "taperSpeed": "gentle", "defaultProduct": "cigarette"]])
    }

    @MainActor
    func test_FR_PLAN_03_back_from_quitting_to_smoking_less_asks_for_a_number_below_the_baseline() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON(goalMode: "quit", target: 0))
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)
        XCTAssertEqual(model.plan.target, "")

        model.plan.goalMode = .reduce
        await model.plan.save()
        XCTAssertEqual(model.plan.targetProblem, Phrase(.fieldTargetRequired))
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0)

        model.plan.target = "5"
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(phone.bodies("PUT", "/me/plan"), [["goalMode": "reduce", "target": 5, "taperSpeed": "normal", "defaultProduct": "cigarette"]])
    }

    @MainActor
    func test_FR_PLAN_01_saving_with_nothing_changed_sends_nothing_and_says_so() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanUnchanged))
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0)
    }

    @MainActor
    func test_FR_PLAN_01_a_change_that_counts_from_a_later_day_says_from_which_day() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me, ["pendingFrom": "2026-12-03"])

        model.plan.taperSpeed = .fast
        await model.plan.save()

        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        XCTAssertEqual(try model.plan.pendingWords.map { try words($0) }, "Your change counts from 3 December 2026. Until then your limit follows the plan as it was.")
    }

    @MainActor
    func test_FR_PLAN_01_the_saved_plan_is_the_accounts_plan_everywhere_in_the_app_not_only_in_this_part() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (app, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)
        model.plan.taperSpeed = .fast
        model.plan.product = .vape
        await model.plan.save()
        XCTAssertEqual(model.plan.status, Phrase(.settingsPlanSaved))
        let asked = phone.count("GET", "/me")

        // Away and back: the part is made again from the account the app holds (no request for the account).
        app.show(.home)
        app.show(.settings)
        let again = try XCTUnwrap(SettingsModel(app: app))

        XCTAssertEqual(again.plan.taperSpeed, .fast)
        XCTAssertEqual(again.plan.product, .vape)
        XCTAssertEqual(phone.count("GET", "/me"), asked)
    }

    @MainActor
    func test_FR_PLAN_01_a_plan_that_changed_elsewhere_meanwhile_is_what_the_form_shows_not_what_it_showed_before() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON())
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)
        // The profile is saved, and the server answers with a plan another device changed.
        phone.transport.on("PATCH", "/me") { _ in
            Reply.json(me.merging(["displayName": "Kim B.", "plan": planJSON(target: 2, taperSpeed: "gentle")]))
        }

        model.profile.displayName = "Kim B."
        await model.profile.save()

        XCTAssertEqual(model.plan.taperSpeed, .gentle)
        XCTAssertEqual(model.plan.target, "2")
        XCTAssertEqual(phone.count("PUT", "/me/plan"), 0)
    }

    @MainActor
    func test_FR_ACC_09_in_German() async throws {
        let phone = Phone()
        let me = memberWith(plan: planJSON(), locale: "de")
        let (_, model, _) = try await openSettings(phone, me: me)
        givenThePlanIsSaved(phone, me)

        XCTAssertTrue(try words(XCTUnwrap(model.plan.baselineWords), "de").hasPrefix("Deine Basis jetzt: 7,4 am Tag."))
        model.plan.taperSpeed = .fast
        await model.plan.save()

        XCTAssertEqual(try words([.onboardingFast, .settingsPlanSave], "de"), ["Schnell", "Plan speichern"])
        XCTAssertEqual(try model.plan.status.map { try words($0, "de") }, "Plan gespeichert. Nichts von dem, was du erreicht hast, wird zurückgesetzt.")
    }
}
