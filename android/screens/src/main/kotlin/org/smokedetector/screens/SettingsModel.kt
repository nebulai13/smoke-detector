package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services
import org.smokedetector.core.logging.ProductType

// Slice 4: the settings screen (SRS FR-ACC-07, FR-ACC-09, FR-PLAN-01, FR-PLAN-03, FR-GAME-09, FR-SOC-01, FR-NOTIF-03;
// HLD §4.11, §4.15, §6.2 "The settings screen"; the web's `app/useSettings.ts`, `screens/SettingsScreen.tsx`,
// `screens/settings/*`, and `PlanSection.tsx` with `app/plan.ts` of the branch `dev/web-leftovers`). Declarations only:
// not built yet.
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
public class SettingsModel internal constructor() {
    public val profile: ProfileModel get() = TODO("not built yet")
    public val plan: PlanSettingsModel get() = TODO("not built yet")
    public val privacy: PrivacyModel get() = TODO("not built yet")
    public val notifications: NotificationSettingsModel get() = TODO("not built yet")

    /** Notifications on this device (FR-NOTIF-01), after [notifications]. */
    public val push: NotificationsModel get() = TODO("not built yet")
    public val data: DataExportModel get() = TODO("not built yet")

    /** Last. */
    public val delete: DeleteAccountModel get() = TODO("not built yet")

    /** Loads the regions that load something, each by itself. The job ends when each has answered. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is sent or asked by any region, no answer changes a state. */
    public fun close(): Unit = TODO("not built yet")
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
public class ProfileModel internal constructor() {
    public val state: StateFlow<ProfileState> get() = TODO("not built yet")

    public fun typeName(text: String): Unit = TODO("not built yet")

    public fun chooseAvatar(avatar: String): Unit = TODO("not built yet")

    public fun chooseLanguage(language: Language): Unit = TODO("not built yet")

    public fun chooseZone(zone: String): Unit = TODO("not built yet")

    /** "Use this device's time zone": chooses [DeviceZone.id] (the UI moves the focus to the zone's field). */
    public fun useDeviceZone(): Unit = TODO("not built yet")

    public fun save(): Job = TODO("not built yet")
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
public class PlanSettingsModel internal constructor() {
    public val state: StateFlow<PlanSettingsState> get() = TODO("not built yet")

    public fun chooseGoal(goal: GoalMode): Unit = TODO("not built yet")

    public fun typeTarget(text: String): Unit = TODO("not built yet")

    public fun choosePace(pace: TaperSpeed): Unit = TODO("not built yet")

    public fun chooseProduct(product: ProductType): Unit = TODO("not built yet")

    public fun save(): Job = TODO("not built yet")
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
public class PrivacyModel internal constructor() {
    public val state: StateFlow<PrivacyState> get() = TODO("not built yet")

    public fun chooseSharing(sharing: MilestoneSharing): Unit = TODO("not built yet")

    public fun showInFeed(on: Boolean): Unit = TODO("not built yet")

    public fun save(): Job = TODO("not built yet")

    public fun retry(): Job = TODO("not built yet")
}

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
public class NotificationSettingsModel internal constructor() {
    public val state: StateFlow<NotificationSettingsState> get() = TODO("not built yet")

    public fun turn(kind: NotificationKind, on: Boolean): Unit = TODO("not built yet")

    public fun chooseReminderTime(time: String): Unit = TODO("not built yet")

    public fun chooseQuietFrom(time: String): Unit = TODO("not built yet")

    public fun chooseQuietUntil(time: String): Unit = TODO("not built yet")

    public fun save(): Job = TODO("not built yet")

    public fun retry(): Job = TODO("not built yet")
}

// --- Your data ---

/**
 * The export, ready to be handed over: the bytes of the JSON document the server sent (`GET /me/export`, FR-ACC-07),
 * [fileName] `smoke-detector-data.json`, [mimeType] `application/json`. Not a data class: printed, it tells the size
 * only, never a byte of the data.
 *
 * **What the UI must do with it** (NFR-03: the export is never kept on the device): write [bytes] to a file in a
 * folder of `cacheDir` that a `FileProvider` serves, hand its `content://` URI to the share sheet (`ACTION_SEND` with
 * `FLAG_GRANT_READ_URI_PERMISSION`, `EXTRA_STREAM`, type [mimeType]), call [DataExportModel.handedOver], and delete the
 * file when the share sheet comes back (and, in case the app died meanwhile, every file of that folder at the next
 * start). Or, without any file of the app's own: `ACTION_CREATE_DOCUMENT` and [bytes] written to the URI the user chose.
 * Nothing of it is logged, put in a notification, or kept in a `SavedStateHandle`.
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
 * @property export the export to hand over, once: set when the server's answer arrived, gone after
 *   [DataExportModel.handedOver], [DataExportModel.handOverFailed] or [DataExportModel.close]. The model keeps no other
 *   copy.
 * @property status [StringKey.SettingsDataHandedOver] after it was handed over.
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

/** `GET /me/export` with the account's API (`services.apiFor(me.id)`), on the button only. */
public class DataExportModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<DataState> get() = TODO("not built yet")

    /** "Download my data". */
    public fun download(): Job = TODO("not built yet")

    /** The UI handed [DataState.export] to the share sheet (or wrote it where the user chose): it is dropped here. */
    public fun handedOver(): Unit = TODO("not built yet")

    /** The UI could not hand it over (the cache is full): it is dropped, and the alert says something unexpected. */
    public fun handOverFailed(): Unit = TODO("not built yet")

    /** The region is gone: an export not handed over yet is dropped, an answer still on its way is thrown away. */
    public fun close(): Unit = TODO("not built yet")
}
