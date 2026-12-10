package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

// Slice 3: the leagues screen (SRS FR-COMP-06 to FR-COMP-08; HLD §4.9, §6.2 "The leagues screen"; the web's
// `app/useLeague.ts`, `app/periods.ts`, `screens/LeaguesScreen.tsx` and `screens/leagues/*`). Declarations only: not
// built yet.

/**
 * The toggles of the leagues screen, in their order ([StringKey.LeaguesWeek], …, [StringKey.LeaguesXpOfWeek]). [type] is
 * the `LeaguePeriodType` asked for, `null` for the XP of the week (`GET /leagues/xp`).
 */
public enum class LeagueKind(public val type: String?, public val words: StringKey) {
    Week("week", StringKey.LeaguesWeek),
    Month("month", StringKey.LeaguesMonth),
    Quarter("quarter", StringKey.LeaguesQuarter),
    HalfYear("half_year", StringKey.LeaguesHalfYear),
    Xp(null, StringKey.LeaguesXpOfWeek),
}

/**
 * One row of "Standings", in the server's order. Each row ends with what it says about the person ([result]).
 *
 * @property you the user's own entry (the UI marks it as the current one, and names it [StringKey.LeaguesYou]).
 * @property name the friend's display name; `null` for the user's own entry.
 * @property rank [StringKey.LeaguesRank] ("2."): in a final league of everybody with one; while a league runs of the
 *   user's own entry only, never of a friend (even if the server sent one); in the XP of the week of everybody.
 * @property facts what the server sends of everybody with a day that counts, in this order: [PluralKey.LeaguesSmokeFree],
 *   [PluralKey.LeaguesCheckIns], [PluralKey.LeaguesCounted] (each only when sent; the UI joins them with " · "); empty
 *   without a counted day, and in the XP of the week.
 * @property result running, a friend: [StringKey.LeaguesAhead], [StringKey.LeaguesLevel], [StringKey.LeaguesBehind];
 *   without a standing [StringKey.LeaguesNoDayYet] (no counted day) or [StringKey.LeaguesNotCompared]; never a
 *   percentage. Running, the user: [StringKey.LeaguesLess] / [StringKey.LeaguesMore] (the percentage without its sign),
 *   or [StringKey.LeaguesNoDayYet]. Final: the percentage when sent, else [StringKey.LeaguesTooFewDays] for a ranked
 *   entry and [StringKey.LeaguesNoDayCounted] for one without a rank. The XP of the week: [StringKey.LeaguesXp] with an
 *   [Amount].
 */
public data class StandingRow(
    val you: Boolean,
    val name: String?,
    val rank: Text?,
    val facts: List<Text>,
    val result: Text,
)

/**
 * The leagues screen's state. Static words (the title, the toggles' names and their group "Which league", "Standings",
 * "The one before", "The current one", "Add friends") are the UI's.
 *
 * @property kind the toggle that is pressed: it follows the newest choice at once.
 * @property period what is asked for: `current`, or the key of a period (`2026-W46`, `2026-10`, `2026-Q3`, `2026-H1`);
 *   `null` for the XP of the week.
 * @property loading the answer to [kind] and [period] is on its way: "Loading", and no league (not the one before).
 * @property loadError it failed: the words of the problem ([StringKey.LeaguesProblemPlanRequired] for
 *   `plan_required`), with "Try again" ([LeaguesModel.retry], which asks the same again).
 * @property announcement what the live region under the toggles says (one region, the same across changes, NFR-09): the
 *   dates, [StringKey.LeaguesDates] (from, to: the end a [DayMonthAndYear], the start a [DayAndMonth] when the year is the
 *   same, else a [DayMonthAndYear]; in UTC), or [StringKey.LeaguesNotFound] for `league_not_found` (no failure); `null`
 *   while loading and after a failure.
 * @property note [StringKey.LeaguesRunning] for a league that is not final asked for as `current`,
 *   [StringKey.LeaguesOverNotFinal] for one that is not final asked for by its key (never by the device's clock),
 *   [StringKey.LeaguesXpNote] for the XP of the week; `null` otherwise.
 * @property award of a final league with an award: [StringKey.LeaguesAward] ([Ordinal], participants, [Amount]) or
 *   [StringKey.LeaguesAwardNoXp] ([Ordinal], participants) for 0 XP.
 * @property rows the standings; empty while loading, after a failure, and for `league_not_found`.
 * @property alone the user's own entry is the only one: "Nobody to compare with yet." ([StringKey.LeaguesAlone]) and
 *   "Add friends" ([AppModel.openMain] with [MainTab.Friends]).
 * @property canGoBefore "The one before" is offered: a league of a period type is shown (not the XP, not "no league").
 * @property canGoCurrent "The current one" is offered: a period other than `current` is asked for.
 */
public data class LeaguesState(
    val kind: LeagueKind = LeagueKind.Week,
    val period: String? = "current",
    val loading: Boolean = true,
    val loadError: Text? = null,
    val announcement: Text? = null,
    val note: Text? = null,
    val award: Text? = null,
    val rows: List<StandingRow> = emptyList(),
    val alone: Boolean = false,
    val canGoBefore: Boolean = false,
    val canGoCurrent: Boolean = false,
)

/**
 * The leagues screen of one account: [Route.Leagues]. Made by [AppModel.leagues], owned by the UI while it shows it.
 *
 * One league at a time, the one asked for last. [start] asks `GET /leagues?type=week&period=current`. [show] asks the
 * current period of another kind (`GET /leagues/xp` for [LeagueKind.Xp]); [before] the period before the one shown, by
 * its key, worked out from its `startsOn` and the type alone (the period that holds the day before `startsOn`: the ISO
 * week with its ISO year, `2027-01-04` gives `2026-W53`; `YYYY-MM`; `YYYY-Qn`; `YYYY-Hn`), never from the device's clock
 * or zone; [current] the current one again. Only the answer to the newest question is shown: an older one that arrives
 * late, answer or failure, is thrown away. `type` and `period` say nothing about a person: no id is in a URL.
 *
 * Every action returns the job of its request; it ends when the answer (or the failure) is shown or thrown away.
 */
public class LeaguesModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<LeaguesState>
        get() = TODO("not built yet")

    /** Asks for the week's league. Called once, when the screen is shown. */
    public fun start(): Job = TODO("not built yet")

    /** The screen is gone: nothing more is asked, no answer changes the state. */
    public fun close(): Unit = TODO("not built yet")

    /** A toggle: the current period of [kind]. */
    public fun show(kind: LeagueKind): Job = TODO("not built yet")

    /** "The one before". */
    public fun before(): Job = TODO("not built yet")

    /** "The current one". */
    public fun current(): Job = TODO("not built yet")

    /** "Try again": the same question again. */
    public fun retry(): Job = TODO("not built yet")
}
