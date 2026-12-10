package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import java.util.concurrent.atomic.AtomicBoolean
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
    /** Without the numbers that were typed (NFR-06: what somebody smokes). */
    override fun toString(): String =
        "OnboardingState(goal=$goal, pace=$pace, product=$product, baselineError=$baselineError, targetError=$targetError, " +
            "message=$message, busy=$busy)"

    /** Whether the target field is shown: quitting has no number to choose. */
    val showsTarget: Boolean
        get() = goal == GoalMode.Reduce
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
    private val _state = MutableStateFlow(OnboardingState())
    private val sending = AtomicBoolean(false)

    public val state: StateFlow<OnboardingState> = _state.asStateFlow()

    public fun setBaseline(baseline: String) {
        _state.update { it.copy(baseline = baseline, baselineError = null) }
    }

    public fun setGoal(goal: GoalMode) {
        _state.update { it.copy(goal = goal, targetError = null) }
    }

    public fun setTarget(target: String) {
        _state.update { it.copy(target = target, targetError = null) }
    }

    public fun setPace(pace: TaperSpeed) {
        _state.update { it.copy(pace = pace) }
    }

    public fun setProduct(product: ProductType) {
        _state.update { it.copy(product = product) }
    }

    public fun submit(): Job {
        if (!sending.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                val plan = checked(_state.value) ?: return@launch
                _state.update { it.copy(busy = true, message = null) }
                val saved = request(::failed) {
                    val answer = services.apiFor(me.id).put("/me/plan", contractJson.encodeToJsonElement(PlanRequest.serializer(), plan))
                        ?: throw ApiProblem(200, "unexpected_response", "Unexpected response")
                    try {
                        contractJson.decodeFromJsonElement(Me.serializer(), answer)
                    } catch (e: IllegalArgumentException) {
                        throw ApiProblem(200, "unexpected_response", "Unexpected response")
                    }
                } ?: return@launch
                area.planSaved(saved)
            } finally {
                _state.update { it.copy(busy = false) }
                sending.set(false)
            }
        }
    }

    /** The way out: [SignedInArea.logOut]. */
    public fun logOut(): Job = area.logOut()

    /**
     * The web's `checkPlan`: the plan to send, or `null` with the words at the fields. The number of a day is a whole
     * number from 1 to 80; for "Smoke less" the target is a whole number from 1 to below that number; for "Quit
     * completely" it is 0, whatever was typed.
     */
    private fun checked(typed: OnboardingState): PlanRequest? {
        val baseline = wholeNumber(typed.baseline)
        val baselineError = when {
            typed.baseline.isBlank() -> words(StringKey.FieldStartingBaselineRequired)
            baseline == null || baseline !in BASELINES -> words(StringKey.FieldStartingBaselineOutOfRange)
            else -> null
        }
        val target = if (typed.goal == GoalMode.Quit) 0L else wholeNumber(typed.target)
        val targetError = when {
            typed.goal == GoalMode.Quit -> null
            typed.target.isBlank() -> words(StringKey.FieldTargetRequired)
            target == null -> words(StringKey.FieldTargetWrongType)
            target < 1 -> words(StringKey.FieldTargetTooLow)
            baselineError == null && baseline != null && target >= baseline -> words(StringKey.FieldTargetMustBeBelowBaseline)
            else -> null
        }
        _state.update { it.copy(baselineError = baselineError, targetError = targetError, message = null) }
        if (baselineError != null || targetError != null || baseline == null || target == null) return null

        // Both are in range here (the baseline at most 80, the target below it), so they fit an Int.
        return PlanRequest(baseline.toInt(), typed.goal, target.toInt(), typed.pace, typed.product)
    }

    private fun failed(error: Throwable) {
        val explained = explain(error, setOf("startingBaseline", "target"))
        _state.update {
            it.copy(
                message = explained.message,
                baselineError = explained.fields["startingBaseline"] ?: it.baselineError,
                targetError = explained.fields["target"] ?: it.targetError,
            )
        }
    }

    private companion object {
        val BASELINES = 1L..80L
    }
}
