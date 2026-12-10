package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services
import org.smokedetector.core.logging.ProductType

/**
 * The plan form. Starts with "Smoke less", the normal pace and cigarettes, and empty numbers. The UI shows the health
 * disclaimer ([StringKey.OnboardingDisclaimer], SRS LEG-04) and the hint that the number cannot be changed later
 * ([StringKey.OnboardingBaselineHint]).
 *
 * @property baseline the number of a normal day, as typed.
 * @property target as typed; asked only for [GoalMode.Reduce] ([showsTarget]).
 * @property products every product of the contract, in its order.
 */
public data class OnboardingState(
    val baseline: String = "",
    val goal: GoalMode = GoalMode.Reduce,
    val target: String = "",
    val pace: TaperSpeed = TaperSpeed.Normal,
    val product: ProductType = ProductType.Cigarette,
    val products: List<ProductType> = ProductType.entries,
    val baselineError: Text? = null,
    val targetError: Text? = null,
    val message: Text? = null,
    val busy: Boolean = false,
) {
    /** Whether the target field is shown: quitting has no number to choose. */
    val showsTarget: Boolean
        get() = TODO("not built yet")
}

/**
 * The onboarding (FR-PLAN-01, FR-PLAN-03, LEG-04; HLD §6.2; the web's `OnboardingScreen.tsx` and `app/plan.ts`).
 *
 * [submit] checks before anything is sent (the web's `checkPlan`): the baseline a whole number from 1 to 80
 * ([StringKey.FieldStartingBaselineRequired], [StringKey.FieldStartingBaselineOutOfRange]); for "Smoke less" the
 * target a whole number ([StringKey.FieldTargetRequired], [StringKey.FieldTargetWrongType]), at least 1
 * ([StringKey.FieldTargetTooLow]) and below the baseline ([StringKey.FieldTargetMustBeBelowBaseline]); for "Quit
 * completely" the target is 0, whatever was typed. Then `PUT /me/plan` through `services.apiFor(me.id)`; its answer
 * goes to [SignedInArea.planSaved]. The server's codes for `startingBaseline` and `target` are said at the fields with
 * [StringKey.ProblemCheckFields]; one about a field the form does not show is [StringKey.ProblemUnexpected]. A field
 * that is changed loses its error (changing the goal removes the target's). Nothing is sent while a plan is on its way.
 */
public class OnboardingModel(
    private val services: Services,
    private val me: Me,
    private val area: SignedInArea,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<OnboardingState>
        get() = TODO("not built yet")

    public fun setBaseline(baseline: String): Unit = TODO("not built yet")

    public fun setGoal(goal: GoalMode): Unit = TODO("not built yet")

    public fun setTarget(target: String): Unit = TODO("not built yet")

    public fun setPace(pace: TaperSpeed): Unit = TODO("not built yet")

    public fun setProduct(product: ProductType): Unit = TODO("not built yet")

    public fun submit(): Job = TODO("not built yet")

    /** The way out: [SignedInArea.logOut]. */
    public fun logOut(): Job = TODO("not built yet")
}
