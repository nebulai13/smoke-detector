import Foundation
import Observation
import SmokeDetectorCore

/// The onboarding (FR-PLAN-01, FR-PLAN-03, LEG-04; HLD §6.2 "The onboarding"; web: `OnboardingScreen.tsx`,
/// `plan.ts`): the plan, once, before anything else. Made for the account `app.account` (signed in, without a plan).
///
/// - It starts with "Smoke less", the normal pace, cigarettes, and both numbers empty. `products` are the eight of the
///   contract, in its order. Only "Smoke less" asks for the target (`showsTarget`).
/// - It shows the health disclaimer of SRS LEG-04 (`disclaimer`: `onboarding.disclaimer`), which the web's
///   onboarding lacks.
/// - `save()` checks first, as `web/src/app/plan.ts` does, and sends nothing while something is not right:
///   - the number of today (trimmed): empty is `field.startingBaseline.required`; anything but a whole number
///     (digits only) from 1 to 80 is `field.startingBaseline.out_of_range`;
///   - with "Smoke less", the target (trimmed): empty is `field.target.required`; not digits only is
///     `field.target.wrong_type`; below 1 is `field.target.too_low`; when the number of today is right and the target
///     is not below it, `field.target.must_be_below_baseline`.
///   With "Quit completely" the target is 0, whatever was typed before. Then `PUT /me/plan` with `{startingBaseline,
///   goalMode, target, taperSpeed, defaultProduct}`, sent with `services.api(for: account.id)` (never with the token
///   of somebody else who signed in meanwhile). The answer (the account with its plan) goes to `AppModel`, which
///   goes on to `.home`. A failure: at the fields `startingBaseline` and `target`, and in `message`
///   (`Problems.swift`). What was typed stays. While the answer is on its way `busy` is true and a second `save()`
///   sends nothing.
/// - Typing in a field removes the problem said at it (not writing the same text back, which SwiftUI does when the
///   field gets the focus: the same in every form); choosing the goal removes the problem of the target.
/// - "Log out" (the way out of the onboarding) is `app.logOut()`.
///
/// The view's job: the number pad for both numbers, the hint under the number of today
/// (`onboarding.baselineHint`: honest, cannot be changed later), the focus on the first field with a problem.
@MainActor
@Observable
public final class OnboardingModel {
    @ObservationIgnored public let app: AppModel

    /// The number of a normal day now, as typed.
    public var baseline = "" {
        didSet { if baseline != oldValue { fieldErrors[.startingBaseline] = nil } }
    }
    public var goalMode: GoalMode = .reduce {
        didSet { if goalMode != oldValue { fieldErrors[.target] = nil } }
    }
    /// The target, as typed (only with `.reduce`).
    public var target = "" {
        didSet { if target != oldValue { fieldErrors[.target] = nil } }
    }
    public var taperSpeed: TaperSpeed = .normal
    public var product: ProductType = .cigarette

    public private(set) var fieldErrors: [FieldName: Phrase] = [:]
    public private(set) var message: Phrase?
    public private(set) var busy = false

    public init(app: AppModel) {
        self.app = app
    }

    /// The products to choose from, in the order of the contract.
    public var products: [ProductType] {
        ProductType.allCases
    }

    /// Whether the target is asked for.
    public var showsTarget: Bool {
        goalMode == .reduce
    }

    /// The health disclaimer (LEG-04).
    public var disclaimer: Phrase? {
        Phrase(.onboardingDisclaimer)
    }

    public func save() async {
        guard !busy else {
            return
        }
        message = nil
        let checked = check()
        fieldErrors = checked.errors
        guard let request = checked.request else {
            return
        }
        guard let account = app.account else {
            message = Phrase(.problemUnexpected)
            return
        }
        busy = true
        defer { busy = false }
        let generation = app.services.session.generation
        do {
            // With this account's API: never with the token of somebody else who signed in meanwhile.
            let saved = try await app.services.api(for: account.id).send(Endpoint(.put, "/me/plan", body: request, as: Me.self))
            // Dropped by the app when the session ended or changed meanwhile (a logout of the onboarding).
            app.accountSaved(saved, sentIn: generation)
        } catch {
            let explained = Problems.explain(error, fields: [.startingBaseline, .target])
            fieldErrors = explained.fields
            message = explained.message
        }
    }

    public func logOut() async {
        await app.logOut()
    }

    /// The checks of `web/src/app/plan.ts`: the request, or the words for each field that is not right yet.
    private func check() -> (request: PlanRequest?, errors: [FieldName: Phrase]) {
        var errors: [FieldName: Phrase] = [:]
        let baselineText = trimmed(baseline)
        let baselineValue = Self.whole(baselineText)
        let baselineOk = baselineValue.map { (1...80).contains($0) } ?? false
        if baselineText.isEmpty {
            errors[.startingBaseline] = Phrase(.fieldStartingBaselineRequired)
        } else if !baselineOk {
            errors[.startingBaseline] = Phrase(.fieldStartingBaselineOutOfRange)
        }
        // Quitting has no number to choose: a target typed before is not sent.
        var targetValue = 0
        if goalMode == .reduce {
            let targetText = trimmed(target)
            if targetText.isEmpty {
                errors[.target] = Phrase(.fieldTargetRequired)
            } else if let value = Self.whole(targetText) {
                targetValue = value
                if value < 1 {
                    errors[.target] = Phrase(.fieldTargetTooLow)
                } else if baselineOk, let baselineValue, value >= baselineValue {
                    errors[.target] = Phrase(.fieldTargetMustBeBelowBaseline)
                }
            } else {
                errors[.target] = Phrase(.fieldTargetWrongType)
            }
        }
        guard errors.isEmpty, let baselineValue else {
            return (nil, errors)
        }
        return (PlanRequest(startingBaseline: baselineValue, goalMode: goalMode, target: targetValue, taperSpeed: taperSpeed, defaultProduct: product), [:])
    }

    /// The value of text that is ASCII digits only; too large a number is `Int.max` (still "a whole number").
    private static func whole(_ text: String) -> Int? {
        guard !text.isEmpty, text.unicodeScalars.allSatisfy({ ("0"..."9").contains($0) }) else {
            return nil
        }
        return Int(text) ?? Int.max
    }
}
