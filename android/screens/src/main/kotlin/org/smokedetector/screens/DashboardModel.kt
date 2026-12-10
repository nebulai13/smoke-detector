package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services
import org.smokedetector.core.logging.Day
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.logging.SyncTriggers

// Slice 2: the dashboard (SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06, FR-SOC-03, NFR-03, NFR-09; HLD §6.2 "The dashboard:
// counting", "The check-in", "Nudges on the dashboard", "The progress", "Logging out with logs waiting"; the web's
// `app/useToday.ts`, `screens/DashboardScreen.tsx` and `screens/dashboard/*`). Declarations only: not built yet.

/**
 * A [Text] argument for a local day of the user (`YYYY-MM-DD`, the server's date): the UI writes it with the day and the
 * month in the language it speaks, without a year, in UTC: "30 November" in English (the British order) and
 * "30. November" in German (the web's `dayAndMonth`). Never the device's clock or zone.
 */
public data class DayAndMonth(val date: String)

/** What a check-in gives to celebrate (`DayEventType` of the contract), the types this version knows. */
public enum class DayEventType(public val wire: String) {
    CheckedIn("checked_in"),
    UnderLimitDay("under_limit_day"),
    SmokeFreeDay("smoke_free_day"),
    StreakExtended("streak_extended"),
    StreakMilestone("streak_milestone"),
    FreezeEarned("freeze_earned"),
    FreezeUsed("freeze_used"),
    StreakBroken("streak_broken"),
    LevelUp("level_up"),
}

/**
 * The answer of the last check-in, for the status "Checked in" ([StringKey.DashboardCelebration], a live region).
 *
 * @property date the day that was checked in.
 * @property events the events this version knows, in the order of the answer (the order to play them): the UI plays the
 *   sound and the haptics of each (FR-GAME-06, simplified with reduced motion); a type it does not know is left out.
 * @property lines the words of [events], one line each, in the same order: [StringKey.EventCheckedIn],
 *   [PluralKey.EventUnderLimitDay], [StringKey.EventSmokeFreeDay], [PluralKey.EventStreakExtended],
 *   [PluralKey.EventStreakMilestone], [StringKey.EventFreezeEarned], [StringKey.EventFreezeUsed],
 *   [StringKey.EventStreakBroken], [StringKey.EventLevelUp] (with the event's value). When the answer has no
 *   [DayEventType.StreakExtended] and a day after [date] is open and not checked in (the earliest of them, as
 *   [DashboardState.openDays] has it now), one more line at the end: [StringKey.DashboardStreakEndedYesterday] when that
 *   day is the day before the server's today, else [StringKey.DashboardStreakEndedDay] with its [DayAndMonth].
 */
public data class Celebration(val date: String, val events: List<DayEventType>, val lines: List<Text>)

/**
 * A day before today that is open (`provisional`) and not checked in, offered under "Still open"
 * ([StringKey.DashboardOpenTitle]).
 *
 * @property yesterday the day before the server's today (worked out from the server's date string alone).
 * @property text [StringKey.DashboardOpenYesterday] (count, limit) for yesterday, [StringKey.DashboardOpenDay]
 *   ([DayAndMonth], count, limit) otherwise.
 * @property checkInLabel [StringKey.DashboardCheckInYesterday], or [StringKey.DashboardCheckInDay] with its [DayAndMonth].
 */
public data class OpenDay(val date: String, val yesterday: Boolean, val text: Text, val checkInLabel: Text)

/** A log the server refused (FR-LOG-07), with the words for its reason, until it is dismissed with "OK". */
public data class RejectionNote(val id: String, val text: Text)

/**
 * The progress as the server has it (FR-GAME-06). The numbers are the UI's to format for its language ("12,500" /
 * "12.500"); the bar "XP to the next level" goes from 0 to [xpForNextLevel] and stands at [xpIntoLevel].
 *
 * @property checkInStreak [PluralKey.ProgressDays] with the current check-in streak.
 * @property underLimitStreak [PluralKey.ProgressDays] with the current under-limit streak.
 * @property note [StringKey.ProgressProvisional] while the numbers are `provisional`, `null` otherwise.
 */
public data class ProgressView(
    val checkInStreak: Text,
    val underLimitStreak: Text,
    val freezes: Int,
    val level: Int,
    val xp: Int,
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    val note: Text?,
)

/**
 * The dashboard's state. Static words (the heading "Today", "Today's count", "Something else", "Done for today", "Your
 * progress" and its labels, "Still open", "Nudges", "OK", the question's title and buttons) are the UI's.
 *
 * @property today the server's day with the logs of this visit that it does not count yet on top (count at least 0,
 *   remaining at least 0); `null` until the dashboard has answered once.
 * @property count [StringKey.DashboardCount] (count, limit) of [today]: one live region, read out as a whole when it
 *   changes. `null` while [today] is.
 * @property countWords [PluralKey.DashboardLeft] below the limit; at the limit [StringKey.DashboardAtLimit], or
 *   [StringKey.DashboardSmokeFree] for a limit of 0; over it [StringKey.DashboardOver] (neutral, never an alarm, no
 *   negative sound: FR-LOG-06).
 * @property loadError the dashboard could not be loaded and never was in this visit (the words of the problem); the UI
 *   shows it with "Try again" ([DashboardModel.retry]). Logging stays; the check-in and the nudges do not.
 * @property product the product of the big "+1" button ([StringKey.DashboardLog] with its name).
 * @property productsOpen the list behind "Something else" is open.
 * @property otherProducts while [productsOpen]: every other product of the contract, in its order; empty otherwise.
 * @property canLog the log buttons work: `false` from the moment a logout is under way.
 * @property waiting [PluralKey.DashboardWaiting] with the items in the outbox, once a sync could not send them (a polite
 *   live region, never an alert); `null` when nothing waits.
 * @property canUndo "Undo" ([StringKey.DashboardUndo]) is shown: there is a log of this visit to take back.
 * @property rejections the logs the server refused, kept in the logbook until each is dismissed.
 * @property nudges [StringKey.DashboardNudgedBy] per friend who nudged the user today, the first one first; empty once
 *   [today] is checked in, while it is not known, and after a load error.
 * @property canCheckIn "Done for today" is offered: [today] is known, not checked in, and there is no [loadError].
 * @property checkedIn [today] is checked in: "Checked in for today." ([StringKey.DashboardCheckedIn]) instead.
 * @property checkingIn a check-in is on its way (its buttons, also those of [openDays], busy).
 * @property celebration the answer of the last check-in of this visit; `null` before one.
 * @property openDays the two days before the server's today that are open and not checked in, oldest first.
 * @property progress `null` until the dashboard has answered once.
 * @property message an alert: [StringKey.DashboardDayClosed], [StringKey.DashboardCannotCheckIn],
 *   [StringKey.DashboardCannotKeepLogs], or the words of a problem ([StringKey.ProblemNoConnection], …).
 * @property loggingOut a logout is under way ("Log out" busy).
 * @property logoutQuestion while the question "Log out anyway?" is open: [PluralKey.LogoutLost] with the logs that would
 *   be lost; its answers are [DashboardModel.stayLoggedIn] (the safe one, also the back button) and
 *   [DashboardModel.logOutAnyway].
 */
public data class DashboardState(
    val today: Day? = null,
    val count: Text? = null,
    val countWords: Text? = null,
    val loadError: Text? = null,
    val product: ProductType = ProductType.Cigarette,
    val productsOpen: Boolean = false,
    val otherProducts: List<ProductType> = emptyList(),
    val canLog: Boolean = true,
    val waiting: Text? = null,
    val canUndo: Boolean = false,
    val rejections: List<RejectionNote> = emptyList(),
    val nudges: List<Text> = emptyList(),
    val canCheckIn: Boolean = false,
    val checkedIn: Boolean = false,
    val checkingIn: Boolean = false,
    val celebration: Celebration? = null,
    val openDays: List<OpenDay> = emptyList(),
    val progress: ProgressView? = null,
    val message: Text? = null,
    val loggingOut: Boolean = false,
    val logoutQuestion: Text? = null,
)

/**
 * The product each account logged last on this device (the web's `products.ts`, kept in `localStorage` there):
 * DataStore in :app. Per account, so on a shared phone one account's product is not the next one's. A logout forgets it
 * through [AccountDeviceData.forget] (the app's implementation of that forgets this store's entry too).
 */
public interface LastProductStore {
    /** `null` when nothing is kept for the account. A store that cannot be read counts as nothing kept. */
    public suspend fun read(userId: String): ProductType?

    /** A store that cannot be written loses the choice: the plan's product is the big button again next time. */
    public suspend fun write(userId: String, product: ProductType)
}

/**
 * The dashboard of one account: [Route.Home]. Made by [AppModel.dashboard] for the account loaded, owned by the UI for
 * as long as it shows the screen ([close] when it goes).
 *
 * **Counting** (FR-LOG-01, -02, -05, -06). [start] loads `GET /me/dashboard`, `GET /nudges` and the refused logs of the
 * account's logbook, and starts the core's auto sync (`startAutoSync`) on the [SyncTriggers]: it sends the outbox at once
 * (also the logs of the offline start, which waited for this account), when the connection comes back and when the
 * app comes to the front. Coming to the front also loads the dashboard and the nudges again (another device may have
 * logged, a friend may have nudged). Every request goes through `services.apiFor(me.id)`: it never goes out with another
 * account's token, and a `WrongAccountError` changes nothing. [log] stores the log in the logbook and counts it at once,
 * on top of the server's day (optimistic), before anything is sent; then it syncs. When a sync has emptied the outbox,
 * the logs written before it are in the server's count, and the day its answer brings is shown; a sync that refused
 * logs, brought nothing about today, or found the outbox emptied otherwise, makes the dashboard be asked again. An
 * answer of the dashboard does not replace a day that a newer answer (of a sync or a check-in) brought meanwhile. A log
 * that cannot be stored (the logbook cannot be opened or written) is not counted and says
 * [StringKey.DashboardCannotKeepLogs]. The product logged is remembered for the account ([LastProductStore]); the big
 * button starts with the remembered one, else the plan's `defaultProduct`.
 *
 * **Undo** (FR-LOG-03) takes back the last log of this visit (`Logbook.remove`, then a sync): one log, one undo; a log
 * the server refused cannot be taken back.
 *
 * **The check-in** (FR-LOG-04). [checkIn] first sends what waits; if something still waits it says
 * [StringKey.ProblemNoConnection] and checks nothing in. Then `POST /days/{date}/check-in`: the answer's day and
 * progress are shown and its events in [DashboardState.celebration]. `day_finalized`: [StringKey.DashboardDayClosed],
 * the day leaves "Still open", and the dashboard is loaded again. `day_in_future`, `day_before_start`:
 * [StringKey.DashboardCannotCheckIn]. `plan_required` (also of the dashboard itself): the app's `onPlanRequired`
 * ([AppModel.accountHasNoPlan]), which leads to the onboarding. Anything else: the words of the problem.
 *
 * **The days before today.** Once the server's today is known, and whenever its date changes, `GET /days` asks for the
 * two days before it (`from` the day before yesterday, `to` yesterday, worked out from the server's date string; never
 * the device's clock or zone). A failure there is silent.
 *
 * **Nudges** (FR-SOC-03). Silent on failure. A nudge belongs to the day it was asked for: when the date of the server's
 * today changes, the nudges shown are dropped in the same change of the state and asked for again.
 *
 * **A day change while the app is open:** the UI calls [dayMayHaveChanged] on `ACTION_DATE_CHANGED`,
 * `ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED` and when the screen resumes. The device's clock decides nothing: the
 * model asks the server, and what changes is what the server's answer says.
 *
 * **Logging out with logs waiting** (NFR-03). [logOut] first tries to send what waits; when nothing waits (or the
 * logbook cannot even be opened), [SignedInArea.logOut]; otherwise it asks ([DashboardState.logoutQuestion]).
 *
 * Every action returns the job that does it; the UI may ignore it. [start] ends when the first load has settled: the
 * dashboard (an answer or a failure), the nudges, the refused logs, the first sync, and the days before today once
 * today is known. [log] and [undo] end after the sync that follows them; [checkIn] when its answer (or its message) is
 * shown; [retry] when what waited was sent and the dashboard was asked; [dayMayHaveChanged] when the dashboard, and for
 * a new date the nudges and the earlier days, were asked; [logOut] when the question is shown or the logout is done.
 */
public class DashboardModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val device: DeviceMemory,
    private val lastProduct: LastProductStore,
    private val area: SignedInArea,
    private val onPlanRequired: () -> Unit,
    private val scope: CoroutineScope,
    private val triggers: SyncTriggers,
) {
    public val state: StateFlow<DashboardState>
        get() = TODO("not built yet")

    /** Loads the dashboard and starts sending the outbox. Called once, when the screen is shown. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: the auto sync stops, nothing more is sent or asked, no answer changes the state. */
    public fun close(): Unit = TODO("not built yet")

    /** The UI's signal that the date may have changed (see above): loads the day again. */
    public fun dayMayHaveChanged(): Job = TODO("not built yet")

    /** "Something else": opens the list of the other products, or closes it. */
    public fun toggleProducts(): Unit = TODO("not built yet")

    /** Closes the list of the other products (the back button, or Escape on a keyboard). */
    public fun closeProducts(): Unit = TODO("not built yet")

    /**
     * "+1": logs one of [product] (`null`: the big button's). A product chosen from the list closes the list and is the
     * big button's from then on, for this account on this device.
     */
    public fun log(product: ProductType? = null): Job = TODO("not built yet")

    /** "Undo": takes back the last log of this visit. */
    public fun undo(): Job = TODO("not built yet")

    /** "OK" of a refused log: it is gone from the logbook's rejections. */
    public fun dismiss(id: String): Job = TODO("not built yet")

    /** "Try again" after [DashboardState.loadError]: sends what waits, then asks for the dashboard. */
    public fun retry(): Job = TODO("not built yet")

    /** "Done for today" ([date] the server's today) or "Check in …" of an open day. */
    public fun checkIn(date: String): Job = TODO("not built yet")

    /** "Log out" (see above). */
    public fun logOut(): Job = TODO("not built yet")

    /** "Stay logged in" (and the back button) of the question: it closes, the logs keep waiting. */
    public fun stayLoggedIn(): Unit = TODO("not built yet")

    /** "Log out anyway": the logs that wait are lost with the logbook ([SignedInArea.logOut]). */
    public fun logOutAnyway(): Job = TODO("not built yet")
}
