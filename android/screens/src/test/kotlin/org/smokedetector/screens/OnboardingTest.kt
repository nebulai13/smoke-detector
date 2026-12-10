package org.smokedetector.screens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.Gate
import org.smokedetector.screens.testing.AndroidStrings
import org.smokedetector.screens.testing.eventually
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.meJson
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.newcomer
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.text
import java.util.stream.Stream

// The onboarding and the account gate (HLD §6.2 "The account gate", "The onboarding"; SRS FR-PLAN-01, FR-PLAN-03,
// LEG-04), ported from web/src/app/onboarding.test.tsx, one test for each test there and in the same order: somebody
// without a plan sets one before anything else, with `PUT /me/plan`. The baseline is asked once and cannot be changed.
//
// The UI's part, to check by hand: the number fields open the number keyboard; the goal and the pace are radio groups
// TalkBack reads as such; the product is a list of the eight products; the focus goes to the first field with a
// problem; the disclaimer is shown on the screen.

class OnboardingTest {
    private fun planOf(me: Me): Me = me.copy(
        onboardingComplete = true,
        plan = CurrentPlan(GoalMode.Reduce, 6, TaperSpeed.Normal, ProductType.Cigarette, "2026-12-02", baseline = 12.0, dailyLimit = 9),
    )

    /** `PUT /me/plan` answers with the account that now has a plan, and so does `GET /me` from then on. */
    private fun Device.givenThePlanIsSaved(me: Me) {
        server.on("PUT", "/me/plan") {
            givenAnAccount(planOf(me))
            json(meJson(planOf(me)))
        }
    }

    private class Opened(val app: AppModel, val me: Me, val onboarding: OnboardingModel)

    private suspend fun Device.open(me: Me = newcomer()): Opened {
        givenSomebodyIsSignedIn(me)
        val app = app()
        app.start().join()
        assertEquals(Route.Onboarding, app.route.value)

        return Opened(app, me, OnboardingModel(services, app.account.value!!, app, scope))
    }

    private fun Device.planRequests() = server.requests("PUT", "/me/plan")

    @Test
    fun `FR-PLAN-01 somebody without a plan is led to the onboarding, whatever screen they asked for`() = screensTest {
        // Adapted: the web opens / and /onboarding; here the home screen is asked for once the app stands at the
        // onboarding. The dashboard is not asked for: no handler answers it, and a request would fail the test.
        val app = open().app

        app.open(Route.Home)

        assertEquals(Route.Onboarding, app.route.value)
    }

    @Test
    fun `FR-PLAN-01 somebody with a plan is not asked again`() = screensTest {
        givenSomebodyIsSignedIn(member())
        val app = app()
        app.start().join()

        app.open(Route.Onboarding)

        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `FR-PLAN-01 nobody who is signed out sees the onboarding`() = screensTest {
        givenNobodyIsSignedIn()
        val app = app()
        app.start().join()

        app.open(Route.Onboarding)

        assertEquals(Route.Login, app.route.value)
    }

    @Test
    fun `FR-PLAN-01 starts with smoking less, the normal pace and cigarettes`() = screensTest {
        val state = open().onboarding.state.value

        assertEquals("", state.baseline)
        assertEquals(GoalMode.Reduce, state.goal)
        assertEquals(TaperSpeed.Normal, state.pace)
        assertEquals(ProductType.Cigarette, state.product)
        assertTrue(state.showsTarget)
        // Every product of the contract can be chosen, in its order.
        assertEquals(
            listOf("cigarette", "rolled", "cigar", "pipe", "shisha", "vape", "heated_tobacco", "other"),
            state.products.map { it.nameKey.resName.removePrefix("product_") },
        )
    }

    @Test
    fun `FR-PLAN-01 saves a plan to smoke less and shows the home screen`() = screensTest {
        val opened = open()
        givenThePlanIsSaved(opened.me)

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget("6")
        opened.onboarding.submit().join()

        assertEquals(Route.Home, opened.app.route.value)
        assertEquals(true, opened.app.account.value?.onboardingComplete)
        assertEquals(
            listOf(parse("""{"startingBaseline":12,"goalMode":"reduce","target":6,"taperSpeed":"normal","defaultProduct":"cigarette"}""")),
            planRequests().map { it.json },
        )
    }

    @Test
    fun `FR-PLAN-03 saves a plan to quit, with target 0, the pace and the product that were chosen`() = screensTest {
        val opened = open()
        givenThePlanIsSaved(opened.me)

        opened.onboarding.setBaseline("20")
        opened.onboarding.setGoal(GoalMode.Quit)
        // Quitting has no number to choose.
        assertFalse(opened.onboarding.state.value.showsTarget)
        opened.onboarding.setPace(TaperSpeed.Gentle)
        opened.onboarding.setProduct(ProductType.Vape)
        opened.onboarding.submit().join()

        assertEquals(Route.Home, opened.app.route.value)
        assertEquals(
            listOf(parse("""{"startingBaseline":20,"goalMode":"quit","target":0,"taperSpeed":"gentle","defaultProduct":"vape"}""")),
            planRequests().map { it.json },
        )
    }

    @Test
    fun `FR-PLAN-01 a target typed before choosing to quit is not sent`() = screensTest {
        val opened = open()
        givenThePlanIsSaved(opened.me)

        opened.onboarding.setBaseline("20")
        opened.onboarding.setTarget("5")
        opened.onboarding.setGoal(GoalMode.Quit)
        opened.onboarding.submit().join()

        assertEquals(
            listOf(parse("""{"startingBaseline":20,"goalMode":"quit","target":0,"taperSpeed":"normal","defaultProduct":"cigarette"}""")),
            planRequests().map { it.json },
        )
    }

    @Test
    fun `FR-PLAN-01 says that the number cannot be changed later`() {
        // Adapted: the hint is static words of the UI; checked here in the resources the UI shows.
        val hint = AndroidStrings.of("en").strings.getValue(StringKey.OnboardingBaselineHint.resName)

        assertTrue(Regex("be honest.*cannot be changed", RegexOption.IGNORE_CASE).containsMatchIn(hint), hint)
    }

    @ParameterizedTest(name = "FR-PLAN-01 \"{0}\" a day is not sent: {1}")
    @MethodSource("wrongBaselines")
    fun `FR-PLAN-01 a wrong number of a day is not sent`(typed: String, words: StringKey) = screensTest {
        val opened = open()

        opened.onboarding.setBaseline(typed)
        opened.onboarding.setTarget("1")
        opened.onboarding.submit().join()

        // No handler for PUT /me/plan: a request would fail the test.
        assertEquals(text(words), opened.onboarding.state.value.baselineError)
        assertEquals(Route.Onboarding, opened.app.route.value)
    }

    @ParameterizedTest(name = "FR-PLAN-01 with 12 a day now, a target of \"{0}\" is not sent: {1}")
    @MethodSource("wrongTargets")
    fun `FR-PLAN-01 with 12 a day now, a wrong target is not sent`(typed: String, words: StringKey) = screensTest {
        val opened = open()

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget(typed)
        opened.onboarding.submit().join()

        assertEquals(text(words), opened.onboarding.state.value.targetError)
        assertNull(opened.onboarding.state.value.baselineError)
    }

    @Test
    fun `FR-PLAN-01 a field that is being corrected is no longer marked`() = screensTest {
        val opened = open()
        opened.onboarding.submit().join()
        assertEquals(text(StringKey.FieldStartingBaselineRequired), opened.onboarding.state.value.baselineError)
        assertEquals(text(StringKey.FieldTargetRequired), opened.onboarding.state.value.targetError)

        opened.onboarding.setBaseline("1")

        assertNull(opened.onboarding.state.value.baselineError)
        assertEquals(text(StringKey.FieldTargetRequired), opened.onboarding.state.value.targetError)
    }

    @Test
    fun `FR-I18N-01 what the server refuses is said at the field, in the words of the app`() = screensTest {
        val opened = open()
        server.on("PUT", "/me/plan") { invalid("startingBaseline" to "out_of_range", "target" to "goal_target_mismatch") }

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget("6")
        opened.onboarding.submit().join()

        val state = opened.onboarding.state.value
        assertEquals(text(StringKey.ProblemCheckFields), state.message)
        assertEquals(text(StringKey.FieldStartingBaselineOutOfRange), state.baselineError)
        assertEquals(text(StringKey.FieldTargetGoalTargetMismatch), state.targetError)
        assertFalse(state.toString().contains("The server says"))
        assertEquals(Route.Onboarding, opened.app.route.value)
    }

    @Test
    fun `FR-I18N-01 a refusal about something the form does not show is said in general words`() = screensTest {
        val opened = open()
        server.on("PUT", "/me/plan") { invalid("taperSpeed" to "invalid_value") }

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget("6")
        opened.onboarding.submit().join()

        assertEquals(text(StringKey.ProblemUnexpected), opened.onboarding.state.value.message)
    }

    @Test
    fun `without a connection it says so, keeps what was typed, and works at the second try`() = screensTest {
        val opened = open()
        server.on("PUT", "/me/plan") { networkError() }

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget("6")
        opened.onboarding.submit().join()

        assertEquals(text(StringKey.ProblemNoConnection), opened.onboarding.state.value.message)
        assertEquals("12", opened.onboarding.state.value.baseline)
        assertEquals("6", opened.onboarding.state.value.target)

        givenThePlanIsSaved(opened.me)
        opened.onboarding.submit().join()

        assertEquals(Route.Home, opened.app.route.value)
        assertEquals(2, planRequests().size)
    }

    @Test
    fun `a second click while the plan is on its way sends nothing`() = screensTest {
        val opened = open()
        val answer = Gate()
        server.on("PUT", "/me/plan") {
            answer.await()
            givenAnAccount(planOf(opened.me))
            json(meJson(planOf(opened.me)))
        }

        opened.onboarding.setBaseline("12")
        opened.onboarding.setTarget("6")
        val first = opened.onboarding.submit()
        eventually { planRequests().isNotEmpty() }
        assertTrue(opened.onboarding.state.value.busy)
        opened.onboarding.submit().join()
        answer.open()
        first.join()

        assertEquals(Route.Home, opened.app.route.value)
        assertEquals(1, planRequests().size)
    }

    @Test
    fun `FR-PLAN-01 an account that turns out to have no plan when the dashboard is asked for is led to the onboarding`() = screensTest {
        // Adapted: the dashboard comes with slice 2; it reports its `409 plan_required` to the app (accountHasNoPlan),
        // which leads to the onboarding, not to an error.
        givenSomebodyIsSignedIn(member())
        val app = app()
        app.start().join()
        assertEquals(Route.Home, app.route.value)

        app.accountHasNoPlan()

        assertEquals(Route.Onboarding, app.route.value)
    }

    @Test
    fun `the account cannot be loaded - it says so and tries again when asked`() = screensTest {
        givenSomebodyIsSignedIn()
        server.on("GET", "/me") { problem(503, "service_unavailable") }
        val app = app()

        app.start().join()

        assertEquals(Route.CannotStart(text(StringKey.ProblemServer)), app.route.value)

        givenSomebodyIsSignedIn()
        app.tryAgain().join()

        assertEquals(Route.Home, app.route.value)
    }

    @Test
    fun `the onboarding has a way out - logging out`() = screensTest {
        val opened = open()
        server.on("POST", "/auth/logout") { noContent() }
        // An account back in the onboarding (its plan gone) may have logged before: nothing of it stays here.
        logbooks.logbookFor(opened.me.id).log(LogInput(ProductType.Cigarette))

        opened.onboarding.logOut().join()

        assertEquals(Route.Login, opened.app.route.value)
        assertEquals(0, logbooks.pendingOf(opened.me.id))
        assertEquals(listOf(opened.me.id), accountData.forgotten.toList())
        assertEquals(1, server.requests("POST", "/auth/logout").size)
    }

    @Test
    fun `FR-I18N-01 speaks the language of the account, not of the device`() = screensTest {
        // Adapted: the model names the account's language; the UI applies it (per-app language: to check by hand that
        // the screens are in German then, also on a phone set to English).
        val opened = open(newcomer(locale = Language.De))

        assertEquals(Language.De, opened.app.language.value)
    }

    @Test
    fun `LEG-04 the onboarding says that the app is no medical product and gives no medical advice`() {
        // New: SRS LEG-04. The web has no such words on this branch; these were given with the task.
        assertEquals(
            "Smoke Detector is not a medical product and gives no medical advice. If you have questions about your health or about stopping, talk to a doctor.",
            AndroidStrings.of("en").strings[StringKey.OnboardingDisclaimer.resName],
        )
        assertEquals(
            "Smoke Detector ist kein Medizinprodukt und gibt keinen medizinischen Rat. Wenn du Fragen zu deiner Gesundheit oder zum Aufhören hast, sprich mit einer Ärztin oder einem Arzt.",
            AndroidStrings.of("de").strings[StringKey.OnboardingDisclaimer.resName],
        )
    }

    companion object {
        @JvmStatic
        fun wrongBaselines(): Stream<Arguments> = Stream.of(
            Arguments.of("", StringKey.FieldStartingBaselineRequired),
            Arguments.of("0", StringKey.FieldStartingBaselineOutOfRange),
            Arguments.of("81", StringKey.FieldStartingBaselineOutOfRange),
            Arguments.of("7.5", StringKey.FieldStartingBaselineOutOfRange),
            Arguments.of("ten", StringKey.FieldStartingBaselineOutOfRange),
        )

        @JvmStatic
        fun wrongTargets(): Stream<Arguments> = Stream.of(
            Arguments.of("", StringKey.FieldTargetRequired),
            Arguments.of("0", StringKey.FieldTargetTooLow),
            Arguments.of("12", StringKey.FieldTargetMustBeBelowBaseline),
            Arguments.of("15", StringKey.FieldTargetMustBeBelowBaseline),
            Arguments.of("3.5", StringKey.FieldTargetWrongType),
        )
    }
}
