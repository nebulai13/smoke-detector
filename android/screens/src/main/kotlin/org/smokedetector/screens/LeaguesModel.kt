package org.smokedetector.screens

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import java.time.temporal.IsoFields
import java.util.Locale

// Slice 3: the leagues screen (SRS FR-COMP-06 to FR-COMP-08; HLD §4.9, §6.2 "The leagues screen"; the web's
// `app/useLeague.ts`, `app/periods.ts`, `screens/LeaguesScreen.tsx` and `screens/leagues/*`).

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
) {
    /** Keys, numbers of entries and flags only (NFR-06): no name. */
    override fun toString(): String = "StandingRow(you=$you, name=${name != null}, rank=$rank, facts=${facts.size}, result=$result)"
}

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
) {
    /** Keys, numbers of rows and flags only (NFR-06): no name and no figure of anybody. */
    override fun toString(): String =
        "LeaguesState(kind=$kind, period=$period, loading=$loading, loadError=$loadError, announcement=$announcement, " +
            "note=$note, award=$award, rows=${rows.size}, alone=$alone, canGoBefore=$canGoBefore, canGoCurrent=$canGoCurrent)"
}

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
    scope: CoroutineScope,
) {
    // How it keeps its state: one question at a time, the newest ([newest], raised under [lock] by every question);
    // an answer or a failure is shown only when its question is still the newest. The state is built from the answer at
    // once: of a running league no rank and no percentage of a friend are kept, even when the server sent them. The work
    // runs in [own], a child job of the caller's scope that [close] cancels. Nothing escapes and nothing stays "loading":
    // an exception nobody expected, and a request that ends with neither an answer nor an error (the core dropped it),
    // show "something unexpected" with "Try again" for the question that is the newest.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val own = CoroutineScope(scope.coroutineContext + job + nothingEscapes(null))
    private val api = services.apiFor(me.id)

    // Guarded by `lock`.
    private var alive = true
    private var started = false
    private var newest = 0L
    // The start of the league shown, for "The one before"; `null` when no league of a period type is shown.
    private var shownStartsOn: String? = null

    private val _state = MutableStateFlow(LeaguesState())

    public val state: StateFlow<LeaguesState> = _state.asStateFlow()

    /** Asks for the week's league. Called once, when the screen is shown. */
    public fun start(): Job {
        if (synchronized(lock) { started.also { started = true } }) return doneJob()

        return ask(LeagueKind.Week, "current")
    }

    /** The screen is gone: nothing more is asked, no answer changes the state. */
    public fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }

    /** A toggle: the current period of [kind]. */
    public fun show(kind: LeagueKind): Job = ask(kind, if (kind.type == null) null else "current")

    /** "The one before". */
    public fun before(): Job {
        val (kind, period) = synchronized(lock) {
            val now = _state.value
            val type = now.kind.type ?: return doneJob()
            val startsOn = shownStartsOn?.takeIf { now.canGoBefore } ?: return doneJob()
            now.kind to (periodBefore(type, startsOn) ?: return doneJob())
        }

        return ask(kind, period)
    }

    /** "The current one". */
    public fun current(): Job {
        val kind = synchronized(lock) { _state.value.kind }

        return ask(kind, if (kind.type == null) null else "current")
    }

    /** "Try again": the same question again. */
    public fun retry(): Job {
        val (kind, period) = synchronized(lock) { _state.value.kind to _state.value.period }

        return ask(kind, period)
    }

    /** Asks for [period] of [kind] (`null`: the XP of the week); the toggle and "Loading" follow at once. */
    private fun ask(kind: LeagueKind, period: String?): Job {
        val number = synchronized(lock) {
            if (!alive) return doneJob()
            shownStartsOn = null
            _state.value = LeaguesState(kind = kind, period = period, loading = true)
            ++newest
        }

        return own.launch(nothingEscapes(number)) {
            // Whatever ends this coroutine, the question it asked does not stay "loading".
            try {
                answer(number, kind, period)
            } finally {
                unexpected(number)
            }
        }
    }

    /** What catches an exception nobody expected in the work for question [number] (`null`: the newest). */
    private fun nothingEscapes(number: Long?) = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("LeaguesModel", error)
        unexpected(number)
    }

    /**
     * The newest question still "loading" (the one numbered [number], or whichever is the newest for `null`): its
     * request ended with neither an answer nor an error, or something unexpected went wrong. "Something unexpected",
     * with "Try again".
     */
    private fun unexpected(number: Long?) {
        synchronized(lock) {
            val now = _state.value
            if (!alive || (number != null && number != newest) || !now.loading) return
            _state.value = LeaguesState(kind = now.kind, period = now.period, loading = false, loadError = words(StringKey.ProblemUnexpected))
        }
    }

    /** Asks the server, and shows the answer or the failure when [number] is still the newest question. */
    private suspend fun answer(number: Long, kind: LeagueKind, period: String?) {
        val type = kind.type
        val answer = attempt {
            if (type == null) {
                xpState(api.get("/leagues/xp").decodeAs(XpLeague.serializer()))
            } else {
                try {
                    leagueState(kind, period ?: "current", api.get("/leagues", query = mapOf("type" to type, "period" to (period ?: "current"))).decodeAs(League.serializer()))
                } catch (e: ApiProblem) {
                    // A period that has not begun for the user: an answer, not a failure.
                    if (e.type != "league_not_found") throw e
                    Shown(LeaguesState(kind = kind, period = period, loading = false, announcement = words(StringKey.LeaguesNotFound), canGoCurrent = period != "current"), null)
                }
            }
        } ?: return
        synchronized(lock) {
            // An older question's answer, or failure, that arrives late is thrown away.
            if (!alive || number != newest) return
            answer.fold(
                onSuccess = { shown ->
                    shownStartsOn = shown.startsOn
                    _state.value = shown.state
                },
                onFailure = { _state.value = LeaguesState(kind = kind, period = period, loading = false, loadError = explainLeagues(it)) },
            )
        }
    }

    /** What the screen shows of an answer, and the start of a league of a period type (for "The one before"). */
    private class Shown(val state: LeaguesState, val startsOn: String?)

    private companion object {
        fun announcementOf(startsOn: String, endsOn: String): Text? =
            periodEnds(startsOn, endsOn)?.let { (from, to) -> words(StringKey.LeaguesDates, from, to) }

        fun leagueState(kind: LeagueKind, period: String, league: League): Shown {
            val rows = league.entries.map { entry -> rowOf(league.final, entry) }
            val award = league.award?.takeIf { league.final }?.let { award ->
                if (award.xp > 0) {
                    words(StringKey.LeaguesAward, Ordinal(award.rank), award.participants, Amount(award.xp))
                } else {
                    words(StringKey.LeaguesAwardNoXp, Ordinal(award.rank), award.participants)
                }
            }
            val state = LeaguesState(
                kind = kind,
                period = period,
                loading = false,
                announcement = announcementOf(league.startsOn, league.endsOn),
                // "Still running" only of the period asked for as `current`: what was asked, not the device's clock.
                note = when {
                    league.final -> null
                    period == "current" -> words(StringKey.LeaguesRunning)
                    else -> words(StringKey.LeaguesOverNotFinal)
                },
                award = award,
                rows = rows,
                alone = league.entries.all { it.you },
                canGoBefore = localDate(league.startsOn) != null,
                canGoCurrent = period != "current",
            )

            return Shown(state, league.startsOn)
        }

        /** One row: while the league runs, of a friend only ahead, level or behind (never a rank or a percentage). */
        fun rowOf(final: Boolean, entry: LeagueEntry): StandingRow {
            val counted = entry.countedDays
            val facts = if (counted == null) {
                emptyList()
            } else {
                listOfNotNull(
                    entry.smokeFreeDays?.let { Text.Plural(PluralKey.LeaguesSmokeFree, it) },
                    entry.checkIns?.let { Text.Plural(PluralKey.LeaguesCheckIns, it) },
                    Text.Plural(PluralKey.LeaguesCounted, counted),
                )
            }
            val showsFigures = final || entry.you
            val percent = entry.reductionPercent?.takeIf { showsFigures }?.let(::reduction)
            val result = when {
                // A final league is made of stored results: without one there is no rank; a rank without a percentage is
                // a result over fewer days than a percentage needs.
                final -> if (entry.rank == null) words(StringKey.LeaguesNoDayCounted) else percent ?: words(StringKey.LeaguesTooFewDays)
                entry.you -> percent ?: words(StringKey.LeaguesNoDayYet)
                else -> when (entry.standing) {
                    "ahead" -> words(StringKey.LeaguesAhead)
                    "level" -> words(StringKey.LeaguesLevel)
                    "behind" -> words(StringKey.LeaguesBehind)
                    else -> if (counted == null) words(StringKey.LeaguesNoDayYet) else words(StringKey.LeaguesNotCompared)
                }
            }

            return StandingRow(
                you = entry.you,
                name = if (entry.you) null else entry.user.displayName,
                rank = entry.rank?.takeIf { showsFigures }?.let { words(StringKey.LeaguesRank, it) },
                facts = facts,
                result = result,
            )
        }

        fun xpState(xp: XpLeague): Shown = Shown(
            LeaguesState(
                kind = LeagueKind.Xp,
                period = null,
                loading = false,
                announcement = announcementOf(xp.startsOn, xp.endsOn),
                note = words(StringKey.LeaguesXpNote),
                rows = xp.entries.map { entry ->
                    StandingRow(entry.you, if (entry.you) null else entry.user.displayName, words(StringKey.LeaguesRank, entry.rank), emptyList(), words(StringKey.LeaguesXp, Amount(entry.xp)))
                },
                alone = xp.entries.all { it.you },
            ),
            null,
        )

        /** "50 % less", "8 % more": never a minus sign. */
        fun reduction(percent: Int): Text =
            if (percent < 0) words(StringKey.LeaguesMore, -percent) else words(StringKey.LeaguesLess, percent)

        /**
         * The key of the period before the one that starts on [startsOn]: the period of the day before it (the ISO week
         * with its ISO year, `YYYY-MM`, `YYYY-Qn`, `YYYY-Hn`), from the date alone. `null` for a type or a date this
         * version cannot read.
         */
        fun periodBefore(type: String, startsOn: String): String? {
            val day = localDate(startsOn)?.minusDays(1) ?: return null

            return when (type) {
                "week" -> "%04d-W%02d".format(Locale.ROOT, day.get(IsoFields.WEEK_BASED_YEAR), day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
                "month" -> "%04d-%02d".format(Locale.ROOT, day.year, day.monthValue)
                "quarter" -> "%04d-Q%d".format(Locale.ROOT, day.year, (day.monthValue - 1) / 3 + 1)
                "half_year" -> "%04d-H%d".format(Locale.ROOT, day.year, if (day.monthValue <= 6) 1 else 2)
                else -> null
            }
        }
    }
}
