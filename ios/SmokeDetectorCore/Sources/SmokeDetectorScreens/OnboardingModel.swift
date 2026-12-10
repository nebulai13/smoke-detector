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
/// - Typing in a field removes the problem said at it; choosing the goal removes the problem of the target.
/// - "Log out" (the way out of the onboarding) is `app.logOut()`.
///
/// The view's job: the number pad for both numbers, the hint under the number of today
/// (`onboarding.baselineHint`: honest, cannot be changed later), the focus on the first field with a problem.
@MainActor
@Observable
public final class OnboardingModel {
    @ObservationIgnored public let app: AppModel

    /// The number of a normal day now, as typed.
    public var baseline = ""
    public var goalMode: GoalMode = .reduce
    /// The target, as typed (only with `.reduce`).
    public var target = ""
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
        []
    }

    /// Whether the target is asked for.
    public var showsTarget: Bool {
        false
    }

    /// The health disclaimer (LEG-04).
    public var disclaimer: Phrase? {
        nil
    }

    public func save() async {}

    public func logOut() async {}
}
