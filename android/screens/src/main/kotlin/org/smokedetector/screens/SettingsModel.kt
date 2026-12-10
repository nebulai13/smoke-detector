package org.smokedetector.screens

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.logging.ProductType
import java.time.ZoneId

// Slice 4: the settings screen (SRS FR-ACC-07, FR-ACC-09, FR-PLAN-01, FR-PLAN-03, FR-GAME-09, FR-SOC-01, FR-NOTIF-03;
// HLD §4.11, §4.15, §6.2 "The settings screen"; the web's `app/useSettings.ts`, `screens/SettingsScreen.tsx`,
// `screens/settings/*`, and `PlanSection.tsx` with `app/plan.ts` of the branch `dev/web-leftovers`).
//
// Seven regions, each with a model of its own: each is saved by itself with its own button and its own lane (one
// request at a time per region), and says what the server answered: nothing is shown as saved that the server did not
// take. A region that cannot be loaded shows no form (a form over settings never loaded would show defaults as if they
// were the user's, and saving it would overwrite them). Every request is for the signed-in user, through
// `services.apiFor(me.id)`; no id is in any URL. The account deletion is in DeleteAccountModel.kt, notifications on
// this device in NotificationsModel.kt.

/** The device's time zone (`ZoneId.systemDefault().id` in :app): offered in the profile when it differs. */
public fun interface DeviceZone {
    public fun id(): String
}

/**
 * A [Text] argument for a number with at most one decimal place, which the UI writes for the language it speaks
 * ("7.4" in English, "7,4" in German; "7" for 7.0): the baseline (`Intl.NumberFormat(locale, {maximumFractionDigits:
 * 1})` of the web).
 */
public data class OneDecimal(val value: Double)

/**
 * The whole settings screen: [Route.Settings]. Made by [AppModel.settings]. [start] loads what the regions load
 * ([privacy], [notifications], [push]); [profile] and [plan] are the account the app holds (no request). [close]
 * closes every region.
 */
public class SettingsModel internal constructor(
    services: Services,
    me: Me,
    app: AppModel,
    device: DeviceMemory,
    pushDevice: PushDevice?,
    deviceZone: DeviceZone,
    scope: CoroutineScope,
    appScope: CoroutineScope,
) {
    // Each region keeps its own state under its own monitor and runs its work in a child job of [scope]. A saved profile
    // or plan goes to the app first ([AppModel.accountSaved], outside every region's lock), and then to the other region
    // that shows the account ([ProfileModel.follow], [PlanSettingsModel.follow]). A save that was sent is not cut by
    // [close]: its answer still reaches the app (the closed region shows nothing of it). The deletion runs in the app's scope
    // ([appScope]): an answer that arrives after the screen went still cleans the device and ends the session.
    public val profile: ProfileModel = ProfileModel(services, me, deviceZone, scope) { saved -> if (app.accountSaved(saved)) plan.follow(saved) }
    public val plan: PlanSettingsModel = PlanSettingsModel(services, me, scope) { saved -> if (app.accountSaved(saved)) profile.follow(saved) }
    public val privacy: PrivacyModel = PrivacyModel(services, me, scope)
    public val notifications: NotificationSettingsModel = NotificationSettingsModel(services, me, scope)

    /** Notifications on this device (FR-NOTIF-01), after [notifications]. */
    public val push: NotificationsModel = NotificationsModel(pushDevice, me, scope)
    public val data: DataExportModel = DataExportModel(services, me, scope)

    /** Last. */
    public val delete: DeleteAccountModel = DeleteAccountModel(services, me, app, device, pushDevice, appScope)

    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val own = CoroutineScope(scope.coroutineContext + job + CoroutineExceptionHandler { _, error -> ScreensLog.caught("SettingsModel", error) })
    private val lock = Any()
    private var started = false

    /** Loads the regions that load something, each by itself. The job ends when each has answered. */
    public fun start(): Job {
        if (synchronized(lock) { started.also { started = true } }) return doneJob()

        return own.launch {
            joinAll(launch { privacy.load() }, launch { notifications.load() }, launch { push.load() })
        }
    }

    /** The screen is gone: nothing more is sent or asked by any region, no answer changes a state. */
    public fun close() {
        job.cancel()
        profile.close()
        plan.close()
        privacy.close()
        notifications.close()
        push.close()
        data.close()
    }
}

/**
 * What every region of the settings shares: its state under one monitor, its work in a child job of the screen's scope
 * that [close] cancels. Nothing but the state is changed under the monitor (no request, no store, no other model).
 * [unexpected] is the state after something that is not a failure of a request went wrong in the region's work.
 */
internal class Region<S>(scope: CoroutineScope, initial: S, private val where: String, private val unexpected: (S) -> S) {
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    val own: CoroutineScope = CoroutineScope(scope.coroutineContext + job + CoroutineExceptionHandler { _, error ->
        ScreensLog.caught(where, error)
        change(unexpected)
    })
    private var alive = true
    private val _state = MutableStateFlow(initial)

    val state: StateFlow<S> = _state.asStateFlow()

    /** Changes the state in one step, unless the region is gone. `false` when it is gone. */
    fun change(update: (S) -> S): Boolean = synchronized(lock) {
        if (!alive) return false
        _state.value = update(_state.value)
        true
    }

    /** Reads and changes in one step; [update] answers the new state with a result, or `null` to change nothing. */
    fun <T> decide(update: (S) -> Pair<S, T?>?): T? = synchronized(lock) {
        if (!alive) return null
        val (next, result) = update(_state.value) ?: return null
        _state.value = next
        result
    }

    fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }
}

// --- Profile ---

/**
 * The region "Profile" ([StringKey.SettingsProfileTitle]): the account the app holds, as a form.
 *
 * @property displayName what is in the field "Display name" (exactly as typed). @property nameError
 *   [StringKey.SettingsProfileNameRequired] for an empty name (nothing is sent), or the words of the server's refusal
 *   (`fieldWords("displayName", code)`); cleared when the field changes.
 * @property avatar the `AvatarKey` chosen; @property avatars the 12 presets of the contract in order (`avatar-01` …
 *   `avatar-12`), named "Avatar 1" … ([StringKey.SettingsProfileAvatarNumber]): there is no artwork yet.
 * @property language the language chosen; each is named in its own words ([StringKey.SettingsLanguageEn],
 *   [StringKey.SettingsLanguageDe]).
 * @property timeZone the zone chosen; @property zones the zones offered: the IANA zones the device knows
 *   (`ZoneId.getAvailableZoneIds()`, sorted), with the account's own and the device's added when they are not among
 *   them, so that a zone the server knows under another name is still shown as it is.
 * @property deviceZoneOffer [StringKey.SettingsProfileUseDeviceZone] with the device's zone, when it differs from
 *   [timeZone]: the button "Use this device's time zone (…)" ([ProfileModel.useDeviceZone]); `null` when they are the
 *   same.
 * @property zoneError the words of a refused zone ([StringKey.FieldTimeZoneInvalidValue]).
 * @property email the address of the account, shown as text with [StringKey.SettingsProfileEmailHint] ("It cannot be
 *   changed here."): there is no field for it.
 * @property status [StringKey.SettingsProfileSaved] or [StringKey.SettingsProfileUnchanged] after "Save profile".
 * @property message an alert: the words of a problem.
 * @property working "Save profile" is on its way.
 */
public data class ProfileState(
    val displayName: String = "",
    val nameError: Text? = null,
    val avatar: String = "",
    val avatars: List<String> = emptyList(),
    val language: Language = Language.En,
    val timeZone: String = "",
    val zones: List<String> = emptyList(),
    val deviceZoneOffer: Text? = null,
    val zoneError: Text? = null,
    val email: String = "",
    val status: Text? = null,
    val message: Text? = null,
    val working: Boolean = false,
) {
    /** Without the name and the address: a state that is printed (a log, a crash report) tells neither. */
    override fun toString(): String =
        "ProfileState(nameError=$nameError, avatar=$avatar, language=$language, timeZone=$timeZone, " +
            "zoneError=$zoneError, status=$status, message=$message, working=$working)"
}

/**
 * "Save profile" ([save]) sends `PATCH /me` with only the members that differ from the account the app holds
 * (`displayName` exactly as typed: the server trims it; `avatar`, `locale`, `timeZone`); with none it sends nothing and
 * says [StringKey.SettingsProfileUnchanged]. An empty name is caught before. After a success the form shows the account
 * the server answered with ([StringKey.SettingsProfileSaved]), and the app takes that account
 * ([AppModel.account], [AppModel.language]): a changed language switches the app only then, after the server took
 * it, and a changed zone is the account's from then on. After a failure the choice stays, and the next "Save profile"
 * sends it again; the app keeps the account it had.
 */
public class ProfileModel internal constructor(
    private val services: Services,
    me: Me,
    private val deviceZone: DeviceZone,
    scope: CoroutineScope,
    private val saved: (Me) -> Unit,
) {
    private val region = Region(scope, formOf(me, deviceZone.id()), "ProfileModel") { it.copy(working = false, message = words(StringKey.ProblemUnexpected)) }

    // The account the form compares with (the app's, as this region last saw it). Read and written only inside the
    // region's `change`/`decide` (its monitor), except the id, which never changes.
    private var held: Me = me
    private val userId = me.id

    public val state: StateFlow<ProfileState> = region.state

    public fun typeName(text: String) {
        change { it.copy(displayName = text, nameError = null) }
    }

    public fun chooseAvatar(avatar: String) {
        change { it.copy(avatar = avatar) }
    }

    public fun chooseLanguage(language: Language) {
        change { it.copy(language = language) }
    }

    public fun chooseZone(zone: String) {
        val device = deviceZone.id()
        change { withZone(it, zone, device) }
    }

    /** "Use this device's time zone": chooses [DeviceZone.id] (the UI moves the focus to the zone's field). */
    public fun useDeviceZone() {
        val device = deviceZone.id()
        change { withZone(it, device, device) }
    }

    public fun save(): Job {
        val request = decide { now ->
            if (now.working) return@decide null
            if (now.displayName.trim().isEmpty()) {
                return@decide now.copy(nameError = words(StringKey.SettingsProfileNameRequired), status = null, message = null) to null
            }
            val body = changesOf(now, held)
            if (body.isEmpty()) {
                return@decide now.copy(status = words(StringKey.SettingsProfileUnchanged), message = null) to null
            }
            now.copy(working = true, status = null, message = null) to body
        } ?: return doneJob()

        // A save is the user's: closing the screen (back before the answer) must not lose it. The work starts even when the
        // region is closed before it is dispatched (ATOMIC), and the request and the handing over to the app run where a
        // close cannot cut them (NonCancellable); the closed region shows nothing of it.
        return region.own.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) {
                val answer = attempt { services.apiFor(userId).patch("/me", request).decodeAs(Me.serializer()) }
                if (answer == null) {
                    change { it.copy(working = false) }
                    return@withContext
                }
                answer.fold(
                    onSuccess = { me ->
                        val device = deviceZone.id()
                        change {
                            held = me
                            formOf(me, device).copy(status = words(StringKey.SettingsProfileSaved))
                        }
                        // The app takes the account (outside the region's lock), also when the screen is gone; the plan
                        // follows it.
                        saved(me)
                    },
                onFailure = { error ->
                    val explained = explain(error, setOf("displayName", "timeZone"))
                        change {
                            it.copy(
                                working = false,
                                nameError = fieldOf(error, "displayName") ?: it.nameError,
                                zoneError = fieldOf(error, "timeZone") ?: it.zoneError,
                                message = explained.message,
                            )
                        }
                    },
                )
            }
        }
    }

    /**
     * The account the app holds changed elsewhere in the screen (a saved plan): what the form compares with, and every
     * field the form has not edited follows it (a later save does not send an old name back). An edited field stays.
     */
    internal fun follow(me: Me) {
        val device = deviceZone.id()
        change { now ->
            val before = held
            held = me
            var next = now
            if (now.displayName == before.displayName) next = next.copy(displayName = me.displayName)
            if (now.avatar == before.avatar) next = next.copy(avatar = me.avatar)
            if (now.language == before.locale) next = next.copy(language = me.locale)
            if (now.timeZone == before.timeZone && me.timeZone != now.timeZone) next = withZone(next, me.timeZone, device)
            next.copy(email = me.email)
        }
    }

    internal fun close() = region.close()

    private fun change(update: (ProfileState) -> ProfileState): Boolean = region.change(update)

    private fun <T> decide(update: (ProfileState) -> Pair<ProfileState, T?>?): T? = region.decide(update)

    private companion object {
        val AVATARS: List<String> = (1..12).map { "avatar-" + it.toString().padStart(2, '0') }

        fun formOf(me: Me, device: String): ProfileState = ProfileState(
            displayName = me.displayName,
            avatar = me.avatar,
            avatars = AVATARS,
            language = me.locale,
            timeZone = me.timeZone,
            zones = zonesWith(me.timeZone, device),
            deviceZoneOffer = offerOf(me.timeZone, device),
            email = me.email,
        )

        fun withZone(state: ProfileState, zone: String, device: String): ProfileState =
            state.copy(timeZone = zone, zoneError = null, deviceZoneOffer = offerOf(zone, device), zones = if (zone in state.zones) state.zones else (state.zones + zone).sorted())

        fun offerOf(zone: String, device: String): Text? = if (device.isNotEmpty() && device != zone) words(StringKey.SettingsProfileUseDeviceZone, device) else null

        /** The zones this device knows, sorted, with the account's and the device's own added when they are not among them. */
        fun zonesWith(own: String, device: String): List<String> =
            (ZoneId.getAvailableZoneIds() + own + device).filter { it.isNotEmpty() }.toSortedSet().toList()

        /** Only the members that differ from the account the app holds; the name exactly as typed. */
        fun changesOf(form: ProfileState, held: Me): JsonObject = buildJsonObject {
            if (form.displayName != held.displayName) put("displayName", form.displayName)
            if (form.avatar != held.avatar) put("avatar", form.avatar)
            if (form.language != held.locale) put("locale", contractJson.encodeToJsonElement(Language.serializer(), form.language))
            if (form.timeZone != held.timeZone) put("timeZone", form.timeZone)
        }

        /** The words of the server's refusal of [field], `null` when it said nothing about it. */
        fun fieldOf(error: Throwable, field: String): Text? {
            val refused = (error as? ApiProblem)?.takeIf { it.status == 422 }?.errors?.firstOrNull { it.field == field } ?: return null

            return when (field) {
                "timeZone" -> words(if (refused.code == "invalid_value") StringKey.FieldTimeZoneInvalidValue else StringKey.FieldOther)
                else -> fieldWords(field, refused.code)
            }
        }
    }
}

// --- Your plan ---

/**
 * The region "Your plan" ([StringKey.SettingsPlanTitle]; FR-PLAN-01, FR-PLAN-03): the goal, the target, the pace and the
 * product of the account's plan, with the fields and checks of the onboarding (their words: [StringKey.OnboardingGoal],
 * [StringKey.OnboardingReduce], [StringKey.OnboardingQuit], [StringKey.OnboardingTarget], [StringKey.OnboardingPace],
 * [StringKey.OnboardingGentle], …, [StringKey.OnboardingProduct]). The baseline is shown, never asked: it follows the
 * weekly update.
 *
 * @property askTarget the field "How many a day do you want to get to?" is shown: only for "Smoke less" (quitting asks
 *   for no number; a number typed before is not sent).
 * @property target what is in that field, as typed.
 * @property targetError [StringKey.FieldTargetRequired], [StringKey.FieldTargetWrongType], [StringKey.FieldTargetTooLow],
 *   [StringKey.FieldTargetMustBeBelowBaseline] (checked before anything is sent), or the words of the server's refusal at
 *   the field; cleared when the target or the goal changes.
 * @property baseline [StringKey.SettingsPlanBaseline] with a [OneDecimal] ("Your baseline now: 7.4 a day. It follows
 *   what you log, week by week.").
 * @property limit [StringKey.SettingsPlanLimit] with today's limit ("Your limit today: 6.").
 * @property pending [StringKey.SettingsPlanPending] with a [DayMonthAndYear] of `pendingFrom` when the plan has one
 *   ("Your change counts from 3 December 2026. …"), `null` otherwise.
 * @property status [StringKey.SettingsPlanSaved] ("Plan saved. Nothing you reached is reset.") or
 *   [StringKey.SettingsPlanUnchanged].
 * @property message an alert: the words of a problem.
 */
public data class PlanSettingsState(
    val goalMode: GoalMode = GoalMode.Reduce,
    val askTarget: Boolean = true,
    val target: String = "",
    val targetError: Text? = null,
    val taperSpeed: TaperSpeed = TaperSpeed.Normal,
    val product: ProductType = ProductType.Cigarette,
    val baseline: Text? = null,
    val limit: Text? = null,
    val pending: Text? = null,
    val status: Text? = null,
    val message: Text? = null,
    val working: Boolean = false,
)

/**
 * "Save the plan" ([save]): `PUT /me/plan` with `goalMode`, `target` (0 for "Quit completely"), `taperSpeed`,
 * `defaultProduct` and, when the plan has one, `lastSessionBefore` as it is (a request that leaves it out takes it
 * away), never `startingBaseline`. The target must be a whole number of at least 1, and below the current baseline when
 * the goal or the target changes (the server checks it only then: a baseline that fell below a kept target does not
 * stop a change of the pace or the product); " 04 " is the target 4 kept. The same choice as the plan sends nothing
 * and says [StringKey.SettingsPlanUnchanged]. After a success the form, the baseline, the limit and [pending] show the
 * plan the server answered with, and the app takes that account ([AppModel.account]): the plan is the account's
 * everywhere, and a settings screen opened again shows it. Nothing is reset by a change.
 *
 * The form follows the account the app holds: when it changes elsewhere (the profile's answer carries a plan another
 * device changed), the form shows the new plan's choice instead of what it showed before, so that saving cannot undo
 * the other change without a word.
 */
public class PlanSettingsModel internal constructor(
    private val services: Services,
    me: Me,
    scope: CoroutineScope,
    private val saved: (Me) -> Unit,
) {
    private val region = Region(scope, formOf(me.plan), "PlanSettingsModel") { it.copy(working = false, message = words(StringKey.ProblemUnexpected)) }

    // The account whose plan the form shows (the app's, as this region last saw it). Read and written only inside the
    // region's `change`/`decide` (its monitor), except the id, which never changes.
    private var held: Me = me
    private val userId = me.id

    public val state: StateFlow<PlanSettingsState> = region.state

    public fun chooseGoal(goal: GoalMode) {
        change { it.copy(goalMode = goal, askTarget = goal == GoalMode.Reduce, targetError = null) }
    }

    public fun typeTarget(text: String) {
        change { it.copy(target = text, targetError = null) }
    }

    public fun choosePace(pace: TaperSpeed) {
        change { it.copy(taperSpeed = pace) }
    }

    public fun chooseProduct(product: ProductType) {
        change { it.copy(product = product) }
    }

    public fun save(): Job {
        val request = decide { now ->
            if (now.working) return@decide null
            val plan = held.plan ?: return@decide now.copy(message = words(StringKey.ProblemUnexpected), status = null) to null
            when (val checked = checkChange(now, plan)) {
                is Checked.Refused -> now.copy(targetError = checked.words, status = null, message = null) to null
                is Checked.Unchanged -> now.copy(status = words(StringKey.SettingsPlanUnchanged), message = null) to null
                is Checked.Request -> now.copy(working = true, status = null, message = null) to checked.body
            }
        } ?: return doneJob()

        // As the profile's: a close does not cut a save that was sent, and its answer still reaches the app.
        return region.own.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) {
                val answer = attempt { services.apiFor(userId).put("/me/plan", request).decodeAs(Me.serializer()) }
                if (answer == null) {
                    change { it.copy(working = false) }
                    return@withContext
                }
                answer.fold(
                    onSuccess = { me ->
                        change {
                            held = me
                            formOf(me.plan).copy(status = words(StringKey.SettingsPlanSaved))
                        }
                        saved(me)
                    },
                    onFailure = { error ->
                        val explained = explain(error, setOf("target"))
                        change { it.copy(working = false, targetError = explained.fields["target"] ?: it.targetError, message = explained.message) }
                    },
                )
            }
        }
    }

    /**
     * The account the app holds changed elsewhere in the screen (a saved profile whose answer carries the plan): a plan
     * whose choice (goal, target, pace or product) is not the one the form was made from replaces the form's choice, so
     * that saving cannot undo it. A plan whose derived numbers only moved (the baseline, the limit, the day a change
     * counts from) keeps the form's unsaved edits; the numbers shown follow it.
     */
    internal fun follow(me: Me) {
        change { now ->
            val before = held.plan
            held = me
            val after = me.plan
            when {
                after == before -> now
                after != null && before != null && sameChoice(after, before) -> {
                    val fresh = formOf(after)
                    now.copy(baseline = fresh.baseline, limit = fresh.limit, pending = fresh.pending)
                }
                else -> formOf(after).copy(status = now.status, message = now.message, working = now.working)
            }
        }
    }

    internal fun close() = region.close()

    private fun change(update: (PlanSettingsState) -> PlanSettingsState): Boolean = region.change(update)

    private fun <T> decide(update: (PlanSettingsState) -> Pair<PlanSettingsState, T?>?): T? = region.decide(update)

    private sealed interface Checked {
        class Refused(val words: Text) : Checked

        data object Unchanged : Checked

        class Request(val body: JsonObject) : Checked
    }

    private companion object {
        /** The same choice of the user's: goal, target, pace and product. */
        fun sameChoice(a: CurrentPlan, b: CurrentPlan): Boolean =
            a.goalMode == b.goalMode && a.target == b.target && a.taperSpeed == b.taperSpeed && a.defaultProduct == b.defaultProduct

        fun formOf(plan: CurrentPlan?): PlanSettingsState {
            if (plan == null) return PlanSettingsState()

            return PlanSettingsState(
                goalMode = plan.goalMode,
                askTarget = plan.goalMode == GoalMode.Reduce,
                target = if (plan.goalMode == GoalMode.Reduce) plan.target.toString() else "",
                taperSpeed = plan.taperSpeed,
                product = plan.defaultProduct,
                baseline = words(StringKey.SettingsPlanBaseline, OneDecimal(plan.baseline)),
                limit = words(StringKey.SettingsPlanLimit, plan.dailyLimit),
                pending = plan.pendingFrom?.let { words(StringKey.SettingsPlanPending, DayMonthAndYear(it)) },
            )
        }

        /**
         * The web's `checkPlanChange`: the target must be a whole number of at least 1, and below the current baseline
         * only when the goal or the target changes (compared as a number: " 04 " is the target 4 kept). The same choice
         * as the plan sends nothing.
         */
        fun checkChange(form: PlanSettingsState, plan: CurrentPlan): Checked {
            val typed = wholeNumber(form.target)
            val kept = form.goalMode == plan.goalMode && (form.goalMode == GoalMode.Quit || typed == plan.target.toLong())
            val target: Long = if (form.goalMode == GoalMode.Quit) {
                0L
            } else {
                when {
                    form.target.isBlank() -> return Checked.Refused(words(StringKey.FieldTargetRequired))
                    typed == null -> return Checked.Refused(words(StringKey.FieldTargetWrongType))
                    typed < 1 -> return Checked.Refused(words(StringKey.FieldTargetTooLow))
                    !kept && typed >= plan.baseline -> return Checked.Refused(words(StringKey.FieldTargetMustBeBelowBaseline))
                    else -> typed
                }
            }
            if (form.goalMode == plan.goalMode && target == plan.target.toLong() && form.taperSpeed == plan.taperSpeed && form.product == plan.defaultProduct) {
                return Checked.Unchanged
            }
            val body = buildJsonObject {
                put("goalMode", contractJson.encodeToJsonElement(GoalMode.serializer(), form.goalMode))
                put("target", target.toInt())
                put("taperSpeed", contractJson.encodeToJsonElement(TaperSpeed.serializer(), form.taperSpeed))
                put("defaultProduct", contractJson.encodeToJsonElement(ProductType.serializer(), form.product))
                // As the plan has it: a request that leaves it out takes it away. Never `startingBaseline`.
                plan.lastSessionBefore?.let { put("lastSessionBefore", it) }
            }

            return Checked.Request(body)
        }
    }
}

// --- What friends see ---

/**
 * `MilestoneSharing` of the contract, in the order of the radio group, each with its words ([label]) and what friends
 * see with it ([hint]).
 */
public enum class MilestoneSharing(public val wire: String, public val label: StringKey, public val hint: StringKey) {
    FromTwoWeeks("from_two_weeks", StringKey.SettingsPrivacyFromTwoWeeks, StringKey.SettingsPrivacyFromTwoWeeksHint),
    Private("private", StringKey.SettingsPrivacyPrivate, StringKey.SettingsPrivacyPrivateHint),
    All("all", StringKey.SettingsPrivacyAll, StringKey.SettingsPrivacyAllHint),
}

/**
 * The region "What friends see" ([StringKey.SettingsPrivacyTitle]; FR-GAME-09, FR-SOC-01), loaded with
 * `GET /me/settings`. It changes what other people see, so it is exact.
 *
 * @property loadError the words of the problem, said after [StringKey.SettingsFailed] with "Try again"
 *   ([PrivacyModel.retry]); no form is shown then.
 * @property sharing the choice of the radio group "Your health milestones"; `null` for a stored value this version does
 *   not know (never replaced by a guess that the next "Save" would store).
 * @property unknownNote [StringKey.SettingsPrivacyUnknown] while the stored value is one this version does not know and
 *   nothing was chosen; gone as soon as a choice is made.
 * @property showInFeed the switch "Show my achievements in my friends' feed" ([StringKey.SettingsPrivacyFeed]), read out
 *   with what "off" means ([StringKey.SettingsPrivacyFeedHint], its description for TalkBack).
 * @property status [StringKey.SettingsPrivacySaved] ("Saved. It counts from now on.") after the server took it.
 * @property message an alert: [StringKey.SettingsPrivacyChoose] when "Save" was asked without a choice (gone as soon as
 *   one is made), or [StringKey.SettingsNotSaved] after a failure ("Not saved: what was set before still counts."),
 *   which stays until something is saved.
 * @property reason the words of the problem after [StringKey.SettingsNotSaved].
 */
public data class PrivacyState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val sharing: MilestoneSharing? = null,
    val unknownNote: Text? = null,
    val showInFeed: Boolean = true,
    val status: Text? = null,
    val message: Text? = null,
    val reason: Text? = null,
    val working: Boolean = false,
)

/**
 * "Save" ([save]) sends both members with `PUT /me/settings` exactly as chosen (a client that does not know the switch
 * must not turn it off by leaving it out), and shows what the server answered. Without a choice it sends nothing.
 */
public class PrivacyModel internal constructor(
    private val services: Services,
    me: Me,
    scope: CoroutineScope,
) {
    private val region = Region(scope, PrivacyState(), "PrivacyModel") { it.copy(working = false, message = words(StringKey.ProblemUnexpected)) }
    private val userId = me.id

    public val state: StateFlow<PrivacyState> = region.state

    public fun chooseSharing(sharing: MilestoneSharing) {
        region.change { now ->
            now.copy(
                sharing = sharing,
                unknownNote = null,
                message = now.message.takeUnless { it == words(StringKey.SettingsPrivacyChoose) },
            )
        }
    }

    public fun showInFeed(on: Boolean) {
        region.change { it.copy(showInFeed = on) }
    }

    public fun save(): Job {
        val body = region.decide { now ->
            if (!now.loaded || now.working) return@decide null
            val sharing = now.sharing ?: return@decide now.copy(message = words(StringKey.SettingsPrivacyChoose), reason = null, status = null) to null
            // Both members, exactly as chosen: a client that leaves the switch out must not turn it off.
            val body = buildJsonObject {
                put("milestoneSharing", sharing.wire)
                put("showInFriendsFeed", now.showInFeed)
            }
            now.copy(working = true, status = null) to body
        } ?: return doneJob()

        return region.own.launch {
            val answer = attempt { services.apiFor(userId).put("/me/settings", body).decodeAs(PrivacySettings.serializer()) }
            if (answer == null) {
                region.change { it.copy(working = false) }
                return@launch
            }
            answer.fold(
                onSuccess = { saved ->
                    region.change { formOf(saved).copy(status = words(StringKey.SettingsPrivacySaved)) }
                },
                onFailure = { error ->
                    // Not saved: what was set before still counts; the choice stays for the next try.
                    region.change { it.copy(working = false, status = null, message = words(StringKey.SettingsNotSaved), reason = reasonOf(error)) }
                },
            )
        }
    }

    public fun retry(): Job {
        if (region.decide { now -> if (now.working) null else now.copy(working = true) to true } == null) return doneJob()

        return region.own.launch { load() }
    }

    /** `GET /me/settings`. A failure shows no form (no defaults that saving would store as the user's). */
    internal suspend fun load() {
        val answer = attempt { services.apiFor(userId).get("/me/settings").decodeAs(PrivacySettings.serializer()) }
        if (answer == null) {
            region.change { it.copy(working = false) }
            return
        }
        answer.fold(
            onSuccess = { loaded -> region.change { formOf(loaded) } },
            onFailure = { error -> region.change { PrivacyState(loadError = reasonOf(error)) } },
        )
    }

    internal fun close() = region.close()

    private companion object {
        fun formOf(settings: PrivacySettings): PrivacyState {
            // A stored value this version does not know is never replaced by a guess.
            val sharing = MilestoneSharing.entries.firstOrNull { it.wire == settings.milestoneSharing }

            return PrivacyState(
                loaded = true,
                sharing = sharing,
                unknownNote = if (sharing == null) words(StringKey.SettingsPrivacyUnknown) else null,
                showInFeed = settings.showInFriendsFeed,
            )
        }
    }
}

/** `Settings` of the contract (`GET`/`PUT /me/settings`), as the server wrote it. */
@Serializable
private class PrivacySettings(val milestoneSharing: String, val showInFriendsFeed: Boolean)

/** The words of a failure for a region's alert. */
private fun reasonOf(error: Throwable): Text = explain(error).message ?: words(StringKey.ProblemUnexpected)

// --- Notifications (the settings of the account) ---

/** The kinds of notification of `NotificationSettings`, in the order of the contract, each with its switch's words. */
public enum class NotificationKind(public val wire: String, public val label: StringKey) {
    CheckInReminder("checkInReminder", StringKey.SettingsNotificationsCheckInReminder),
    StreakAtRisk("streakAtRisk", StringKey.SettingsNotificationsStreakAtRisk),
    Duels("duels", StringKey.SettingsNotificationsDuels),
    Leagues("leagues", StringKey.SettingsNotificationsLeagues),
    Reactions("reactions", StringKey.SettingsNotificationsReactions),
    Nudges("nudges", StringKey.SettingsNotificationsNudges),
    Badges("badges", StringKey.SettingsNotificationsBadges),
}

/**
 * The region "Notifications" ([StringKey.SettingsNotificationsTitle]; FR-NOTIF-03), loaded with
 * `GET /me/notification-settings`. The choices hold for every device of the account. Under the times, always,
 * [StringKey.SettingsNotificationsQuietNote] (the UI's).
 *
 * @property on each kind in the order of [NotificationKind], on or off.
 * @property reminderTime "Reminder time" ([StringKey.SettingsNotificationsReminderTime]), `HH:MM`.
 * @property quietFrom "Quiet from", @property quietUntil "Quiet until" (local times of the account).
 * @property times what the three time pickers offer: the 96 quarter hours (`00:00`, `00:15`, … `23:45`, the contract's
 *   steps), with a time set elsewhere that is not a quarter hour added as it is.
 * @property noQuietHours [StringKey.SettingsNotificationsNoQuietHours] while [quietFrom] and [quietUntil] are the same
 *   time ("The same time twice: no quiet hours."), `null` otherwise.
 * @property fieldErrors the words of a refused time, by the contract's member (`reminderTime`, `quietHours.from`,
 *   `quietHours.until`).
 * @property status [StringKey.SettingsNotificationsSaved]. @property message [StringKey.SettingsNotSaved] after a failure,
 *   with [reason] the words of the problem.
 */
public data class NotificationSettingsState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val on: Map<NotificationKind, Boolean> = emptyMap(),
    val reminderTime: String = "",
    val quietFrom: String = "",
    val quietUntil: String = "",
    val times: List<String> = emptyList(),
    val noQuietHours: Text? = null,
    val fieldErrors: Map<String, Text> = emptyMap(),
    val status: Text? = null,
    val message: Text? = null,
    val reason: Text? = null,
    val working: Boolean = false,
)

/** "Save" ([save]) sends every member with `PUT /me/notification-settings` (it replaces all), and shows the answer. */
public class NotificationSettingsModel internal constructor(
    private val services: Services,
    me: Me,
    scope: CoroutineScope,
) {
    private val region = Region(scope, NotificationSettingsState(), "NotificationSettingsModel") { it.copy(working = false, message = words(StringKey.ProblemUnexpected)) }
    private val userId = me.id

    public val state: StateFlow<NotificationSettingsState> = region.state

    public fun turn(kind: NotificationKind, on: Boolean) {
        region.change { it.copy(on = it.on + (kind to on)) }
    }

    public fun chooseReminderTime(time: String) {
        region.change { withTimes(it.copy(reminderTime = time, fieldErrors = it.fieldErrors - "reminderTime")) }
    }

    public fun chooseQuietFrom(time: String) {
        region.change { withTimes(it.copy(quietFrom = time, fieldErrors = it.fieldErrors - "quietHours.from")) }
    }

    public fun chooseQuietUntil(time: String) {
        region.change { withTimes(it.copy(quietUntil = time, fieldErrors = it.fieldErrors - "quietHours.until")) }
    }

    public fun save(): Job {
        val body = region.decide { now ->
            if (!now.loaded || now.working) return@decide null
            now.copy(working = true, status = null) to bodyOf(now)
        } ?: return doneJob()

        return region.own.launch {
            val answer = attempt { services.apiFor(userId).put("/me/notification-settings", body).decodeAs(NotificationSettings.serializer()) }
            if (answer == null) {
                region.change { it.copy(working = false) }
                return@launch
            }
            answer.fold(
                onSuccess = { saved -> region.change { formOf(saved).copy(status = words(StringKey.SettingsNotificationsSaved)) } },
                onFailure = { error ->
                    val explained = explain(error, TIME_FIELDS)
                    region.change {
                        it.copy(
                            working = false,
                            status = null,
                            fieldErrors = timeErrorsOf(error),
                            message = words(StringKey.SettingsNotSaved),
                            reason = explained.message ?: words(StringKey.ProblemUnexpected),
                        )
                    }
                },
            )
        }
    }

    public fun retry(): Job {
        if (region.decide { now -> if (now.working) null else now.copy(working = true) to true } == null) return doneJob()

        return region.own.launch { load() }
    }

    /** `GET /me/notification-settings`. A failure shows no form. */
    internal suspend fun load() {
        val answer = attempt { services.apiFor(userId).get("/me/notification-settings").decodeAs(NotificationSettings.serializer()) }
        if (answer == null) {
            region.change { it.copy(working = false) }
            return
        }
        answer.fold(
            onSuccess = { loaded -> region.change { formOf(loaded) } },
            onFailure = { error -> region.change { NotificationSettingsState(loadError = reasonOf(error)) } },
        )
    }

    internal fun close() = region.close()

    private companion object {
        val TIME_FIELDS = setOf("reminderTime", "quietHours.from", "quietHours.until")

        /** The 96 quarter hours of the contract's steps. */
        val QUARTER_HOURS: List<String> = (0 until 96).map { String.format(java.util.Locale.ROOT, "%02d:%02d", it / 4, it % 4 * 15) }

        fun formOf(settings: NotificationSettings): NotificationSettingsState = withTimes(
            NotificationSettingsState(
                loaded = true,
                on = linkedMapOf(
                    NotificationKind.CheckInReminder to settings.checkInReminder,
                    NotificationKind.StreakAtRisk to settings.streakAtRisk,
                    NotificationKind.Duels to settings.duels,
                    NotificationKind.Leagues to settings.leagues,
                    NotificationKind.Reactions to settings.reactions,
                    NotificationKind.Nudges to settings.nudges,
                    NotificationKind.Badges to settings.badges,
                ),
                reminderTime = settings.reminderTime,
                quietFrom = settings.quietHours.from,
                quietUntil = settings.quietHours.until,
            ),
        )

        /** The times offered (a time set elsewhere that is no quarter hour added as it is), and the note on quiet hours. */
        fun withTimes(state: NotificationSettingsState): NotificationSettingsState {
            val extra = listOf(state.reminderTime, state.quietFrom, state.quietUntil).filter { it.isNotEmpty() && it !in QUARTER_HOURS }

            return state.copy(
                times = if (extra.isEmpty()) QUARTER_HOURS else (QUARTER_HOURS + extra).toSortedSet().toList(),
                noQuietHours = if (state.quietFrom.isNotEmpty() && state.quietFrom == state.quietUntil) words(StringKey.SettingsNotificationsNoQuietHours) else null,
            )
        }

        /** Every member: `PUT` replaces them all. */
        fun bodyOf(state: NotificationSettingsState): JsonObject = buildJsonObject {
            for (kind in NotificationKind.entries) put(kind.wire, state.on[kind] ?: true)
            put("reminderTime", state.reminderTime)
            putJsonObject("quietHours") {
                put("from", state.quietFrom)
                put("until", state.quietUntil)
            }
        }

        fun timeErrorsOf(error: Throwable): Map<String, Text> {
            val errors = (error as? ApiProblem)?.takeIf { it.status == 422 }?.errors.orEmpty()
            val shown = LinkedHashMap<String, Text>()
            for (refused in errors) {
                val key = when (refused.field) {
                    "reminderTime" -> if (refused.code == "invalid_format") StringKey.FieldReminderTimeInvalidFormat else StringKey.FieldOther
                    "quietHours.from", "quietHours.until" -> if (refused.code == "invalid_format") StringKey.FieldQuietTimeInvalidFormat else StringKey.FieldOther
                    else -> continue
                }
                shown.putIfAbsent(refused.field, words(key))
            }

            return shown
        }
    }
}

/** `NotificationSettings` of the contract, as the server wrote it. */
@Serializable
private class NotificationSettings(
    val checkInReminder: Boolean,
    val reminderTime: String,
    val streakAtRisk: Boolean,
    val duels: Boolean,
    val leagues: Boolean,
    val reactions: Boolean,
    val nudges: Boolean,
    val badges: Boolean,
    val quietHours: QuietHours,
)

@Serializable
private class QuietHours(val from: String, val until: String)

// --- Your data ---

/**
 * The export, ready to be saved: the bytes of the JSON document exactly as the server sent them (`GET /me/export`, FR-ACC-07),
 * [fileName] `smoke-detector-data.json`, [mimeType] `application/json`. Not a data class: printed, it tells the size
 * only, never a byte of the data.
 *
 * **What the UI must do with it** (NFR-03: the app keeps no copy of the export): it is SAVED where the user picks, through
 * the system's "save as" picker (`ACTION_CREATE_DOCUMENT`, type [mimeType], the name [fileName] suggested). [bytes] are
 * written to the URI the user chose, all of them, and only then [DataExportModel.handedOver] is called. A picker that
 * was cancelled, or a write that failed, is [DataExportModel.handOverFailed]: the export stays ready to be saved again.
 * There is no share sheet and no file of the app's own (no cache file). Nothing of it is logged, put in a notification,
 * or kept in a `SavedStateHandle`.
 */
public class ExportFile(
    public val bytes: ByteArray,
    public val fileName: String = "smoke-detector-data.json",
    public val mimeType: String = "application/json",
) {
    override fun toString(): String = "ExportFile($fileName, ${bytes.size} bytes)"
}

/**
 * The region "Your data" ([StringKey.SettingsDataTitle]; FR-ACC-07), with [StringKey.SettingsDataAbout] and the button
 * [StringKey.SettingsDataDownload] (the UI's).
 *
 * @property export the export to save: set when the server's answer arrived, gone after [DataExportModel.handedOver] or
 *   [DataExportModel.close]; it stays after [DataExportModel.handOverFailed] (a cancelled picker), to be saved again
 *   without a second download. The model keeps no other copy.
 * @property status [StringKey.SettingsDataHandedOver] after it was saved.
 * @property message an alert: [PluralKey.SettingsDataLimit] with the minutes the server asks to wait (`Retry-After`,
 *   rounded up; the limit is 5 exports an hour), or the words of the problem.
 * @property working the export is on its way (the button disabled; a second tap asks for nothing).
 */
public data class DataState(
    val export: ExportFile? = null,
    val status: Text? = null,
    val message: Text? = null,
    val working: Boolean = false,
)

/**
 * `GET /me/export` with the account's API (`services.apiFor(me.id).downloadExport()`), on the button only: the export is
 * the bytes the server sent, unchanged.
 */
public class DataExportModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val scope: CoroutineScope,
) {
    // The bytes live in the state only (one copy), from the answer until they are handed over or the region goes.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val own = CoroutineScope(scope.coroutineContext + job + CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("DataExportModel", error)
        change { it.copy(working = false, message = words(StringKey.ProblemUnexpected)) }
    })
    private var alive = true
    private val _state = MutableStateFlow(DataState())

    public val state: StateFlow<DataState> = _state.asStateFlow()

    /** "Download my data". */
    public fun download(): Job {
        synchronized(lock) {
            val now = _state.value
            if (!alive || now.working) return doneJob()
            _state.value = DataState(working = true)
        }

        return own.launch {
            // The very bytes the server sent (never parsed and written out again); an answer that is no JSON object is
            // `unexpected_response` (the core's [org.smokedetector.core.api.Api.downloadExport]).
            val answer = attempt { services.apiFor(me.id).downloadExport() }
            if (answer == null) {
                change { it.copy(working = false) }
                return@launch
            }
            answer.fold(
                onSuccess = { bytes -> change { DataState(export = ExportFile(bytes)) } },
                onFailure = { error -> change { DataState(message = exportProblem(error)) } },
            )
        }
    }

    /** The UI wrote [DataState.export] to the file the user picked, all of it: it is dropped here, and the status says so. */
    public fun handedOver() {
        change { if (it.export == null) it else DataState(status = words(StringKey.SettingsDataHandedOver)) }
    }

    /**
     * The picker was cancelled, or the file could not be written: nothing was saved. The export stays ready to be saved
     * again (no second download), and nothing claims it was saved.
     */
    public fun handOverFailed() {
        change { if (it.export == null) it else it.copy(status = null, working = false) }
    }

    /** The region is gone: an export not handed over yet is dropped, an answer still on its way is thrown away. */
    public fun close() {
        synchronized(lock) {
            alive = false
            _state.value = _state.value.copy(export = null, working = false)
        }
        job.cancel()
    }

    private fun change(update: (DataState) -> DataState) = synchronized(lock) {
        if (alive) _state.value = update(_state.value)
    }

    private companion object {
        /** The limit is 5 exports an hour: the wait the server asks for, in minutes. */
        fun exportProblem(error: Throwable): Text {
            if (error is ApiProblem && (error.status == 429 || error.type == "rate_limited")) {
                val wait = error.retryAfterSeconds
                if (wait != null) return Text.Plural(PluralKey.SettingsDataLimit, minutesToWait(wait))
            }

            return reasonOf(error)
        }
    }
}
