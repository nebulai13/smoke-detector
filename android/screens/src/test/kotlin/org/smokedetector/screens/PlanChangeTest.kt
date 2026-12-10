package org.smokedetector.screens

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.logging.ProductType
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.fullMeJson
import org.smokedetector.screens.testing.givenSettings
import org.smokedetector.screens.testing.givenTheAccount
import org.smokedetector.screens.testing.invalid
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.parse
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.say
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.settingsOf
import org.smokedetector.screens.testing.text

// Changing the plan after the onboarding (SRS FR-PLAN-01, FR-PLAN-03, FR-GAME-09; HLD §6.2; contract `PUT /me/plan`),
// ported from web/src/app/plan-change.test.tsx of the branch dev/web-leftovers (with PlanSection.tsx and app/plan.ts of
// that branch): one test for each test there, in the same order, on `PlanSettingsModel` with the fake server. The
// goal, the target, the pace and the product can be changed; the baseline cannot (it follows the weekly update).
//
// Adapted: the region's fields are its state; "the field's description says …" is `targetError` and its words; "away
// and back" is a settings screen made again from the account the app holds; "in German" also checks the baseline
// written for the language ("7,4": a `OneDecimal`). The words of `settings.plan.*` are app-only until that branch is
// merged (android/README.md, slice 4).

class PlanChangeTest {
    private fun plan(
        goalMode: GoalMode = GoalMode.Reduce,
        target: Int = 4,
        taperSpeed: TaperSpeed = TaperSpeed.Normal,
        product: ProductType = ProductType.Cigarette,
        baseline: Double = 7.4,
        dailyLimit: Int = 5,
        lastSessionBefore: String? = null,
        pendingFrom: String? = null,
    ) = CurrentPlan(goalMode, target, taperSpeed, product, "2026-11-20", lastSessionBefore, baseline, dailyLimit, pendingFrom)

    private class Screen(val app: AppModel, val settings: SettingsModel, val me: Me) {
        val model: PlanSettingsModel get() = settings.plan
        val state: PlanSettingsState get() = settings.plan.state.value
    }

    private suspend fun Device.open(me: Me = member().copy(plan = plan())): Screen {
        val app = app()
        givenSomebodyIsSignedIn(me)
        givenTheAccount(me)
        app.start().join()
        assertEquals(Route.Home, app.route.value)
        server.givenSettings()

        return Screen(app, settingsOf(app), me)
    }

    /** The server takes the plan and answers with the account as it is then; [answer] changes what it says. */
    private fun Device.givenThePlanIsSaved(me: Me, answer: (CurrentPlan) -> CurrentPlan = { it }) {
        server.on("PUT", "/me/plan") { request ->
            val body = request.json!!.jsonObject
            val sent = me.plan!!.copy(
                goalMode = if (body["goalMode"]!!.jsonPrimitive.content == "quit") GoalMode.Quit else GoalMode.Reduce,
                target = body["target"]!!.jsonPrimitive.int,
                taperSpeed = TaperSpeed.entries.single { it.name.lowercase() == body["taperSpeed"]!!.jsonPrimitive.content },
                defaultProduct = ProductType.entries.single { org.smokedetector.screens.testing.productWire(it) == body["defaultProduct"]!!.jsonPrimitive.content },
            )
            json(fullMeJson(me.copy(plan = answer(sent))))
        }
    }

    private fun Device.sent(): List<JsonObject?> = server.requests("PUT", "/me/plan").map { it.json as JsonObject? }

    @Test
    fun `FR-PLAN-01 the settings show the plan as it is, and the baseline as something that follows the logs`() = screensTest {
        val screen = open(member().copy(plan = plan(taperSpeed = TaperSpeed.Gentle, product = ProductType.Vape, baseline = 7.4, dailyLimit = 6)))

        val state = screen.state
        assertEquals(GoalMode.Reduce, state.goalMode)
        assertTrue(state.askTarget)
        assertEquals("4", state.target)
        assertEquals(TaperSpeed.Gentle, state.taperSpeed)
        assertEquals(ProductType.Vape, state.product)
        // The baseline and the limit of today are shown, not asked: nobody types a baseline after the onboarding.
        assertEquals(text(StringKey.SettingsPlanBaseline, OneDecimal(7.4)), state.baseline)
        assertEquals("Your baseline now: 7.4 a day. It follows what you log, week by week.", say(state.baseline))
        assertEquals("Your limit today: 6.", say(state.limit))
        assertNull(state.pending)
    }

    @Test
    fun `FR-PLAN-01 a change is sent without a baseline, and the screen shows the plan the server answered with`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me) { it.copy(dailyLimit = 4) }

        screen.model.typeTarget("3")
        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.chooseProduct(ProductType.Shisha)
        screen.model.save().join()

        assertEquals("Plan saved. Nothing you reached is reset.", say(screen.state.status))
        assertEquals(listOf(parse("""{"goalMode":"reduce","target":3,"taperSpeed":"fast","defaultProduct":"shisha"}""")), sent())
        assertEquals("Your limit today: 4.", say(screen.state.limit))
    }

    @Test
    fun `FR-PLAN-03 switching to quitting sends target 0 and asks for no number`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me)

        screen.model.chooseGoal(GoalMode.Quit)
        assertFalse(screen.state.askTarget)
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(listOf(parse("""{"goalMode":"quit","target":0,"taperSpeed":"normal","defaultProduct":"cigarette"}""")), sent())
        assertEquals(GoalMode.Quit, screen.state.goalMode)
    }

    @Test
    fun `FR-GAME-09 the day of the last session before joining is sent along as it was - leaving it out would take it away`() = screensTest {
        val me = member().copy(plan = plan(lastSessionBefore = "2026-11-01"))
        val screen = open(me)
        givenThePlanIsSaved(me)

        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(
            listOf(parse("""{"goalMode":"reduce","target":4,"taperSpeed":"fast","defaultProduct":"cigarette","lastSessionBefore":"2026-11-01"}""")),
            sent(),
        )
    }

    @Test
    fun `FR-PLAN-01 a target that is not below the baseline is said at the field before anything is sent`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me)

        // The baseline is 7.4: 8 is not below it, 7 is.
        screen.model.typeTarget("8")
        screen.model.save().join()

        assertEquals(text(StringKey.FieldTargetMustBeBelowBaseline), screen.state.targetError)
        assertEquals("This must be less than you smoke now.", say(screen.state.targetError))
        assertEquals(emptyList<JsonObject?>(), sent())
    }

    @Test
    fun `FR-PLAN-01 what the server refuses is said at its field, and the plan stays as it was`() = screensTest {
        val screen = open()
        server.on("PUT", "/me/plan") { invalid("target" to "must_be_below_baseline") }

        screen.model.typeTarget("7")
        screen.model.save().join()

        assertEquals(text(StringKey.FieldTargetMustBeBelowBaseline), screen.state.targetError)
        assertNull(screen.state.status)
        assertEquals(4, screen.app.account.value?.plan?.target)
    }

    @Test
    fun `FR-PLAN-01 a server that cannot save says so, and nothing is shown as saved`() = screensTest {
        val screen = open()
        server.on("PUT", "/me/plan") { networkError() }

        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.save().join()

        assertEquals(text(StringKey.ProblemNoConnection), screen.state.message)
        assertNull(screen.state.status)
    }

    @Test
    fun `FR-PLAN-01 a baseline that fell below the target that is kept does not stop a change of the pace`() = screensTest {
        // Asked for by an audit on 2026-12-10. The weekly update took the baseline to 3.2, below the target of 4 from
        // before. The server judges a target only when the goal or the target changes: so does the screen.
        val me = member().copy(plan = plan(target = 4, baseline = 3.2, dailyLimit = 4))
        val screen = open(me)
        givenThePlanIsSaved(me)

        screen.model.choosePace(TaperSpeed.Gentle)
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(listOf(parse("""{"goalMode":"reduce","target":4,"taperSpeed":"gentle","defaultProduct":"cigarette"}""")), sent())
    }

    @Test
    fun `FR-PLAN-01 the same target typed another way is still the same target`() = screensTest {
        val me = member().copy(plan = plan(target = 4, baseline = 3.2, dailyLimit = 4))
        val screen = open(me)
        givenThePlanIsSaved(me)

        screen.model.typeTarget(" 04 ")
        screen.model.choosePace(TaperSpeed.Gentle)
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(listOf(parse("""{"goalMode":"reduce","target":4,"taperSpeed":"gentle","defaultProduct":"cigarette"}""")), sent())
    }

    @Test
    fun `FR-PLAN-03 back from quitting to smoking less asks for a number below the baseline`() = screensTest {
        val me = member().copy(plan = plan(goalMode = GoalMode.Quit, target = 0))
        val screen = open(me)
        givenThePlanIsSaved(me)
        assertFalse(screen.state.askTarget)

        screen.model.chooseGoal(GoalMode.Reduce)
        assertTrue(screen.state.askTarget)
        screen.model.save().join()
        assertEquals(text(StringKey.FieldTargetRequired), screen.state.targetError)
        assertEquals(emptyList<JsonObject?>(), sent())

        screen.model.typeTarget("5")
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(listOf(parse("""{"goalMode":"reduce","target":5,"taperSpeed":"normal","defaultProduct":"cigarette"}""")), sent())
    }

    @Test
    fun `FR-PLAN-01 saving with nothing changed sends nothing and says so`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me)

        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanUnchanged), screen.state.status)
        assertEquals("Nothing was changed.", say(screen.state.status))
        assertEquals(emptyList<JsonObject?>(), sent())
    }

    @Test
    fun `FR-PLAN-01 a change that counts from a later day says from which day`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me) { it.copy(pendingFrom = "2026-12-03") }

        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.save().join()

        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        assertEquals(text(StringKey.SettingsPlanPending, DayMonthAndYear("2026-12-03")), screen.state.pending)
        assertEquals("Your change counts from 3 December 2026. Until then your limit follows the plan as it was.", say(screen.state.pending))
    }

    @Test
    fun `FR-PLAN-01 the saved plan is the account's plan everywhere in the app, not only in this part`() = screensTest {
        val screen = open()
        givenThePlanIsSaved(screen.me)
        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.chooseProduct(ProductType.Vape)
        screen.model.save().join()
        assertEquals(text(StringKey.SettingsPlanSaved), screen.state.status)
        screen.settings.close()

        // Away and back: the region is made again from the account the app holds (no request for the account is made).
        assertEquals(TaperSpeed.Fast, screen.app.account.value?.plan?.taperSpeed)
        val again = settingsOf(screen.app).plan.state.value

        assertEquals(TaperSpeed.Fast, again.taperSpeed)
        assertEquals(ProductType.Vape, again.product)
        assertEquals(1, server.requests("GET", "/me").size)
    }

    @Test
    fun `FR-PLAN-01 a plan that changed elsewhere meanwhile is what the form shows, not what it showed before`() = screensTest {
        // An audit of 2026-12-10: the form kept its first values, and saving it would have undone the other change
        // without a word.
        val me = member().copy(plan = plan())
        val screen = open(me)
        givenThePlanIsSaved(me)
        // The profile is saved in the same screen, and the server answers with a plan that another device changed.
        val changed = me.copy(displayName = "Kim B.", plan = me.plan!!.copy(taperSpeed = TaperSpeed.Gentle, target = 2))
        server.on("PATCH", "/me") { json(fullMeJson(changed)) }

        screen.settings.profile.typeName("Kim B.")
        screen.settings.profile.save().join()

        assertEquals(TaperSpeed.Gentle, screen.state.taperSpeed)
        assertEquals("2", screen.state.target)
        assertEquals(emptyList<JsonObject?>(), sent())
    }

    @Test
    fun `FR-ACC-09 in German`() = screensTest {
        val me = member(locale = Language.De).copy(plan = plan())
        val screen = open(me)
        givenThePlanIsSaved(me)

        assertTrue(say(screen.state.baseline, "de")!!.startsWith("Deine Basis jetzt: 7,4 am Tag."), say(screen.state.baseline, "de"))
        screen.model.choosePace(TaperSpeed.Fast)
        screen.model.save().join()

        assertEquals("Schnell", say(text(StringKey.OnboardingFast), "de"))
        assertEquals("Plan speichern", say(text(StringKey.SettingsPlanSave), "de"))
        assertEquals("Plan gespeichert. Nichts von dem, was du erreicht hast, wird zurückgesetzt.", say(screen.state.status, "de"))
        assertEquals(JsonPrimitive("fast"), sent().single()!!["taperSpeed"])
    }
}
