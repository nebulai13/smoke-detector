package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

// Slice 3: the duels screen (SRS FR-COMP-01 to FR-COMP-05, FR-COMP-09; HLD §4.8, §6.2 "The duels screen"; the web's
// `app/useDuels.ts`, `screens/DuelsScreen.tsx` and `screens/duels/*`). Declarations only: not built yet.

/** The four lengths of a duel (`DuelPeriod`), in their order; [OneWeek] is chosen when the screen opens. */
public enum class DuelPeriod(public val days: Int, public val words: StringKey) {
    OneWeek(7, StringKey.DuelsPeriod7),
    OneMonth(30, StringKey.DuelsPeriod30),
    ThreeMonths(90, StringKey.DuelsPeriod90),
    SixMonths(180, StringKey.DuelsPeriod180),
}

/**
 * A challenge that waits for an answer: one to the user ("Challenges to you") or the user's own ("Your challenges").
 *
 * @property line [StringKey.DuelsIncoming] (name, period) for one to the user, [StringKey.DuelsOutgoing] (name) for an own.
 * @property period the period's words ([DuelPeriod.words]).
 * @property answerUntil for one to the user: [StringKey.DuelsAnswerUntil] with the [DayAndMonth] of `expiresAt` in the
 *   account's time zone (`me.timeZone`; one the device does not know counts as UTC), never the device's; `null` for an own.
 * @property actions the spoken names of the buttons, in order: [StringKey.DuelsAcceptName] and
 *   [StringKey.DuelsDeclineName] for one to the user, [StringKey.DuelsWithdrawName] for an own.
 */
public data class ChallengeView(
    val duelId: String,
    val line: Text,
    val period: Text,
    val answerUntil: Text?,
    val actions: List<Text>,
)

/**
 * A running duel (`active`). Of the friend only who is ahead and how many of the friend's days are final: never a
 * percentage, smoke-free days or check-ins of the friend (the server sends those two, the screen leaves them out).
 *
 * @property against [StringKey.DuelsAgainst] with the name.
 * @property dates [StringKey.DuelsDates] (the period's words, from, to; the end a [DayMonthAndYear], the start a
 *   [DayAndMonth] when the year is the same, else a [DayMonthAndYear]); the period's words alone while there are no dates.
 * @property standing [StringKey.DuelsAhead], [StringKey.DuelsBehind] (name), [StringKey.DuelsLevel]; without a standing
 *   [StringKey.DuelsNoDayYet] when no day of either side counts, else [StringKey.DuelsStandingLater].
 * @property own the user's own reduction: [StringKey.DuelsYouLess] or, above the baseline, [StringKey.DuelsYouMore] with
 *   the percentage without its sign; `null` while there is none.
 * @property theirCounted [StringKey.DuelsCountedOne] / [StringKey.DuelsCountedOther] (name, the friend's counted days);
 *   `null` while the friend's side is.
 * @property showDays [StringKey.DuelsShowDaysName] (name) when the days can be shown, `null` without an opponent.
 */
public data class RunningDuelView(
    val duelId: String,
    val against: Text,
    val dates: Text,
    val standing: Text,
    val own: Text?,
    val theirCounted: Text?,
    val showDays: Text?,
)

/**
 * A duel that is over (every status but `proposed` and `active`, except a challenge the user declined themself).
 *
 * @property ending what happened: [StringKey.DuelsWon], [StringKey.DuelsLost], [StringKey.DuelsDraw] (name), or their
 *   `…Anonymous` words without an opponent; [StringKey.DuelsDeclinedByThem], [StringKey.DuelsExpiredMine],
 *   [StringKey.DuelsExpiredTheirs] (or `…Anonymous`), [StringKey.DuelsCancelled], [StringKey.DuelsForfeited].
 * @property dates as [RunningDuelView.dates].
 * @property own of a completed duel: as [RunningDuelView.own].
 * @property theirs of a completed duel with an opponent: [StringKey.DuelsTheyLess] / [StringKey.DuelsTheyMore] (name,
 *   percentage without its sign); `null` otherwise.
 * @property xp [StringKey.DuelsXp] with an [Amount] when the XP are above zero; `null` for 0 (a reward of 0 is not
 *   celebrated, FR-COMP-03).
 * @property showDays of a completed duel with an opponent: as [RunningDuelView.showDays].
 */
public data class FinishedDuelView(
    val duelId: String,
    val ending: Text,
    val dates: Text,
    val own: Text?,
    val theirs: Text?,
    val xp: Text?,
    val showDays: Text?,
)

/** One day of a duel as levels, never a number. */
public data class DuelDayRow(val day: Int, val mine: Text, val theirs: Text)

/**
 * The days of a duel, shown on request (`POST /duels/show`).
 *
 * @property caption [StringKey.DuelsDaysTable] (name); the columns are "Day", "You" and [opponent].
 * @property rows one per day: [StringKey.DuelsDayLevelSmokeFree], [StringKey.DuelsDayLevelWellUnder],
 *   [StringKey.DuelsDayLevelUnder], [StringKey.DuelsDayLevelNotUnder]; an own day that does not count yet
 *   [StringKey.DuelsStillOpen], a day of the friend that is not final [StringKey.DuelsNotFinal].
 */
public data class DuelDaysView(val caption: Text, val opponent: String, val rows: List<DuelDayRow>)

/** A friend the user can challenge. */
public data class Challengeable(val userId: String, val name: String)

/**
 * "New duel": whom ([friends] by name, [opponentId] the one chosen: the first one, also when the one chosen is not a
 * friend any more) and for how long ([period]). Without friends [noFriends] is [StringKey.DuelsNoFriends] and the UI
 * offers "To your friends" ([AppModel.openMain] with [MainTab.Friends]) instead of the form.
 */
public data class NewDuelView(
    val friends: List<Challengeable>,
    val opponentId: String?,
    val period: DuelPeriod,
    val noFriends: Text?,
)

/** The change on its way: one at a time for the whole screen. Showing the days is a read and not one of them. */
public sealed interface DuelsAction {
    public data object Load : DuelsAction

    public data object Challenge : DuelsAction

    public data class Accept(val duelId: String) : DuelsAction

    public data class Decline(val duelId: String) : DuelsAction

    public data class Withdraw(val duelId: String) : DuelsAction
}

/**
 * The duels screen's state. Static words (the title, the headings, "Open days can still change…", the labels) are the
 * UI's. Each list is shown only when it has a duel in it, in the server's order (newest first).
 *
 * @property loaded the lists were loaded once in this visit; while neither this nor [loadError]: "Loading".
 * @property loadError the last load failed (the words of the problem, with "Try again", [DuelsModel.retry]).
 * @property none [StringKey.DuelsNone] when there is no duel to list at all, `null` otherwise.
 * @property newDuel the form, `null` until loaded.
 * @property days the tables of days that are open, by duel id.
 * @property loadingDays the duels whose days are being loaded ("Show the days" busy).
 * @property message an alert: the duels' own words (`duels.problem.*`) or the words of a problem.
 * @property status the live status: [StringKey.DuelsChallenged], [StringKey.DuelsAccepted] (name, [DayAndMonth] of
 *   `startsOn`) or [StringKey.DuelsAcceptedNoDate], [StringKey.DuelsDeclined], [StringKey.DuelsWithdrawn].
 */
public data class DuelsState(
    val loaded: Boolean = false,
    val loadError: Text? = null,
    val none: Text? = null,
    val incoming: List<ChallengeView> = emptyList(),
    val outgoing: List<ChallengeView> = emptyList(),
    val running: List<RunningDuelView> = emptyList(),
    val finished: List<FinishedDuelView> = emptyList(),
    val newDuel: NewDuelView? = null,
    val days: Map<String, DuelDaysView> = emptyMap(),
    val loadingDays: Set<String> = emptySet(),
    val message: Text? = null,
    val status: Text? = null,
    val working: DuelsAction? = null,
) {
    /** A change is on its way: every other change is disabled. */
    val locked: Boolean get() = working != null
}

/**
 * The duels screen of one account: [Route.Duels]. Made by [AppModel.duels], owned by the UI while it shows the screen.
 *
 * [start] loads `GET /duels` and `GET /friends` (whom to challenge) together; only the newest load is shown. Changes go
 * one at a time ([DuelsState.working]; another action meanwhile does nothing): [challenge] (`POST /duels
 * {"opponentId", "periodDays"}`, then the duels are loaded again), [accept] (`POST /duels/accept`, the answer's duel takes
 * the place of the challenge, then the duels are loaded again), [decline] (`POST /duels/decline`) and [withdraw]
 * (`POST /duels/cancel`), whose 204 takes the duel out of the lists at once. The duel id goes in the body
 * (`{"duelId": …}`), the friend's id in the body of `POST /duels`; none is ever in a URL. `duel_exists`,
 * `duel_limit_reached`, `friend_not_found`, `duel_not_open`, `duel_not_found` have words of their own and load the duels
 * again; `plan_required` has words of its own; everything else is said in the words of the problem.
 *
 * [toggleDays] loads `POST /duels/show` and opens the table of that duel, or closes it when it is open (the next one
 * loads again). It is a read, outside the lane of changes; when it fails the words go to [DuelsState.message] (and a
 * stale list is loaded again, in the lane).
 *
 * Every action returns the job that does it. [start] ends when the lists are loaded (or failed); a change when its
 * answer and the load it asks for are done; [toggleDays] when the table is open, closed or its failure said.
 */
public class DuelsModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<DuelsState>
        get() = TODO("not built yet")

    /** Loads the duels and the friends. Called once, when the screen is shown. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close(): Unit = TODO("not built yet")

    /** "Try again" after [DuelsState.loadError]. */
    public fun retry(): Job = TODO("not built yet")

    /** "Whom do you challenge?" */
    public fun chooseOpponent(userId: String): Unit = TODO("not built yet")

    /** "For how long?" */
    public fun choosePeriod(period: DuelPeriod): Unit = TODO("not built yet")

    /** "Challenge": the friend and the period chosen. Without a friend nothing is sent. */
    public fun challenge(): Job = TODO("not built yet")

    public fun accept(duelId: String): Job = TODO("not built yet")

    public fun decline(duelId: String): Job = TODO("not built yet")

    /** "Take back" of an own challenge. */
    public fun withdraw(duelId: String): Job = TODO("not built yet")

    /** "Show the days": opens the table of the duel, or closes it. */
    public fun toggleDays(duelId: String): Job = TODO("not built yet")
}
