package org.smokedetector.screens

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import kotlin.coroutines.EmptyCoroutineContext

// Slice 3: the duels screen (SRS FR-COMP-01 to FR-COMP-05, FR-COMP-09; HLD §4.8, §6.2 "The duels screen"; the web's
// `app/useDuels.ts`, `screens/DuelsScreen.tsx` and `screens/duels/*`).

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
) {
    /** Keys and numbers of entries only (NFR-06): no id and no name. */
    override fun toString(): String = "ChallengeView(line=$line, period=$period, answerUntil=$answerUntil, actions=${actions.size})"
}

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
) {
    /** Keys only (NFR-06): no id and no name. */
    override fun toString(): String =
        "RunningDuelView(against=$against, dates=$dates, standing=$standing, own=$own, theirCounted=$theirCounted, showDays=$showDays)"
}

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
) {
    /** Keys only (NFR-06): no id and no name. */
    override fun toString(): String =
        "FinishedDuelView(ending=$ending, dates=$dates, own=$own, theirs=$theirs, xp=$xp, showDays=$showDays)"
}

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
public data class DuelDaysView(val caption: Text, val opponent: String, val rows: List<DuelDayRow>) {
    /** The caption's key and the number of days only (NFR-06): no name. */
    override fun toString(): String = "DuelDaysView(caption=$caption, rows=${rows.size})"
}

/** A friend the user can challenge. */
public data class Challengeable(val userId: String, val name: String) {
    /** Neither the id nor the name (NFR-06). */
    override fun toString(): String = "Challengeable"
}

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
) {
    /** Numbers of entries, keys and flags only (NFR-06): no id and no name. */
    override fun toString(): String =
        "NewDuelView(friends=${friends.size}, opponentId=${opponentId != null}, period=$period, noFriends=$noFriends)"
}

/** The change on its way: one at a time for the whole screen. Showing the days is a read and not one of them. */
public sealed interface DuelsAction {
    public data object Load : DuelsAction

    public data object Challenge : DuelsAction

    // Each prints its type name only, never the id (NFR-06).

    public data class Accept(val duelId: String) : DuelsAction {
        override fun toString(): String = "Accept"
    }

    public data class Decline(val duelId: String) : DuelsAction {
        override fun toString(): String = "Decline"
    }

    public data class Withdraw(val duelId: String) : DuelsAction {
        override fun toString(): String = "Withdraw"
    }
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

    /** Keys, numbers of entries and flags only (NFR-06): no name, no figure, no id. */
    override fun toString(): String =
        "DuelsState(loaded=$loaded, loadError=$loadError, none=$none, incoming=${incoming.size}, outgoing=${outgoing.size}, " +
            "running=${running.size}, finished=${finished.size}, newDuel=${newDuel != null}, days=${days.size}, " +
            "loadingDays=${loadingDays.size}, message=$message, status=$status, working=${working?.javaClass?.simpleName})"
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
 * stale list is loaded again, in the lane). Whenever the rows are loaded again, each table still open is loaded anew (the
 * one shown stays meanwhile; one that cannot be loaded closes), and the table of a duel that is gone (or whose days cannot
 * be shown any more) closes with the new rows.
 *
 * Every action returns the job that does it. [start] ends when the lists are loaded (or failed); a change when its
 * answer and the load it asks for are done; [toggleDays] when the table is open, closed or its failure said.
 */
public class DuelsModel internal constructor(
    private val services: Services,
    private val me: Me,
    scope: CoroutineScope,
) {
    // How it keeps its state (as the friends screen): its fields under [lock], a plain monitor, the whole state built
    // from them in one step ([publish]); its work in [own], a child job of the caller's scope that [close] cancels. An
    // answer is mapped at once to the views the screen shows ([Row]): of a running duel nothing of the friend but who is
    // ahead and the friend's counted days is kept, and no time of a duel but the day until which a challenge to the user
    // can be answered.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val nothingEscapes = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("DuelsModel", error)
        change { message = words(StringKey.ProblemUnexpected) }
    }
    private val own = CoroutineScope(scope.coroutineContext + job + nothingEscapes)

    // What catches an exception nobody expected in the work of a load (the start, "Try again"): logged, and a first load
    // that is still "Loading" says "something unexpected" with "Try again" (as the leagues).
    private val loadEscapes = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("DuelsModel", error)
        change { stillLoadingFailed(null) }
    }
    private val api = services.apiFor(me.id)

    // Guarded by `lock`.
    private var alive = true
    private var started = false
    private var loaded = false
    private var loadError: Text? = null
    private var rows: List<Row> = emptyList()
    private var friends: List<Challengeable> = emptyList()
    private var chosen: String? = null
    private var period = DuelPeriod.OneWeek
    private var days: Map<String, DuelDaysView> = emptyMap()
    private var loadingDays: Set<String> = emptySet()
    // The number of the newest request of the days of each duel: an older answer that arrives late is thrown away.
    private var daysAsked: Map<String, Long> = emptyMap()
    private var daysCount = 0L
    private var message: Text? = null
    private var status: Text? = null
    private var working: DuelsAction? = null
    private var newest = 0L
    private var changes = 0L

    /** Which list a duel is in. */
    private enum class Place { Incoming, Outgoing, Running, Finished }

    /**
     * A duel as the screen shows it: [view] is a [ChallengeView], [RunningDuelView] or [FinishedDuelView]; [name] the
     * opponent's name or [StringKey.DuelsFormerFriend] (for the statuses); [opponent] the name for the days' table,
     * `null` when the days cannot be shown.
     */
    private class Row(val duelId: String, val place: Place, val view: Any, val name: Any, val opponent: String?)

    private val _state = MutableStateFlow(DuelsState())

    public val state: StateFlow<DuelsState> = _state.asStateFlow()

    /** Loads the duels and the friends. Called once, when the screen is shown. */
    public fun start(): Job {
        if (synchronized(lock) { started.also { started = true } }) return doneJob()

        return own.launch(loadEscapes) { load() }
    }

    /** The screen is gone: nothing more is sent or asked, no answer changes the state. */
    public fun close() {
        synchronized(lock) { alive = false }
        job.cancel()
    }

    /** "Try again" after [DuelsState.loadError]. */
    public fun retry(): Job = act(DuelsAction.Load, quiet = true, handler = loadEscapes) { load() }

    /** "Whom do you challenge?" */
    public fun chooseOpponent(userId: String) {
        change { chosen = userId }
    }

    /** "For how long?" */
    public fun choosePeriod(period: DuelPeriod) {
        change { this.period = period }
    }

    /** "Challenge": the friend and the period chosen. Without a friend nothing is sent. */
    public fun challenge(): Job {
        val (friend, periodDays) = synchronized(lock) { (opponent() ?: return doneJob()) to period.days }

        return act(DuelsAction.Challenge) {
            val body = buildJsonObject {
                put("opponentId", friend.userId)
                put("periodDays", periodDays)
            }
            val answer = attempt { api.post("/duels", body) } ?: return@act
            answer.fold(
                onSuccess = {
                    change { status = words(StringKey.DuelsChallenged, friend.name) }
                    load()
                },
                onFailure = { refused(it) },
            )
        }
    }

    public fun accept(duelId: String): Job {
        val name = rowIn(Place.Incoming, duelId)?.name ?: return doneJob()

        return act(DuelsAction.Accept(duelId)) {
            val answer = attempt { api.post("/duels/accept", duelBody(duelId)).decodeAs(Duel.serializer()) } ?: return@act
            answer.fold(
                onSuccess = { active ->
                    val row = rowOf(active)
                    update {
                        rows = rows.mapNotNull { if (it.duelId == active.id) row else it }
                        status = active.startsOn?.let { words(StringKey.DuelsAccepted, name, DayAndMonth(it)) }
                            ?: words(StringKey.DuelsAcceptedNoDate, name)
                    }
                    load()
                },
                onFailure = { refused(it) },
            )
        }
    }

    public fun decline(duelId: String): Job {
        val name = rowIn(Place.Incoming, duelId)?.name ?: return doneJob()

        return closeDuel(DuelsAction.Decline(duelId), "/duels/decline", duelId, words(StringKey.DuelsDeclined, name))
    }

    /** "Take back" of an own challenge. */
    public fun withdraw(duelId: String): Job {
        val name = rowIn(Place.Outgoing, duelId)?.name ?: return doneJob()

        return closeDuel(DuelsAction.Withdraw(duelId), "/duels/cancel", duelId, words(StringKey.DuelsWithdrawn, name))
    }

    /** "Show the days": opens the table of the duel, or closes it. */
    public fun toggleDays(duelId: String): Job {
        val (opponent, asked) = synchronized(lock) {
            if (!alive || duelId in loadingDays) return doneJob()
            if (duelId in days) {
                days = days - duelId
                publish()
                return doneJob()
            }
            val opponent = rows.firstOrNull { it.duelId == duelId }?.opponent ?: return doneJob()
            loadingDays = loadingDays + duelId
            message = null
            publish()
            opponent to askDays(duelId)
        }

        // A read, outside the lane of changes.
        return own.launch {
            try {
                val answer = attempt { daysOf(duelId, opponent) }
                val error = answer?.exceptionOrNull()
                val table = answer?.getOrNull()
                change {
                    // Thrown away when the duel went with a new load of the rows meanwhile.
                    if (daysAsked[duelId] == asked) {
                        if (table != null) days = days + (duelId to table)
                        if (error != null) message = explainDuels(error)
                    }
                }
                // Lists that were out of date are loaded again, in the lane (not while a change is on its way).
                if (error != null && isStaleDuels(error)) act(DuelsAction.Load, quiet = true) { load() }
            } finally {
                synchronized(lock) {
                    loadingDays = loadingDays - duelId
                    if (alive) publish()
                }
            }
        }
    }

    // --- the work ---

    /** `POST /duels/show`: the days as levels, never a number; nothing else of the answer is kept. */
    private suspend fun daysOf(duelId: String, opponent: String): DuelDaysView {
        val detail = api.post("/duels/show", duelBody(duelId)).decodeAs(DuelDetail.serializer())

        return DuelDaysView(
            caption = words(StringKey.DuelsDaysTable, opponent),
            opponent = opponent,
            rows = detail.days.map { day ->
                DuelDayRow(day.day, levelOf(day.mine) ?: words(StringKey.DuelsStillOpen), levelOf(day.theirs) ?: words(StringKey.DuelsNotFinal))
            },
        )
    }

    /**
     * After the rows were loaded again: each open table of days is loaded anew (it stays as it is meanwhile, and a table
     * that cannot be loaded is closed: never the old one for good). The tables of duels that are gone, or whose days
     * cannot be shown any more, were closed with the new rows already.
     */
    private fun reloadDays(open: Map<String, Pair<String, Long>>) {
        for ((duelId, asked) in open) {
            own.launch {
                val table = attempt { daysOf(duelId, asked.first) }?.getOrNull()
                change {
                    // The table was closed, or asked again, meanwhile: that decides.
                    if (daysAsked[duelId] != asked.second || duelId !in days) return@change
                    days = if (table != null) days + (duelId to table) else days - duelId
                }
            }
        }
    }

    /** `GET /duels` and `GET /friends` together; only the newest answer is shown. */
    private suspend fun load() {
        val (number, changesBefore) = synchronized(lock) { ++newest to changes }
        // Whatever ends it (the core dropped the answer, something nobody expected), the newest load does not leave the
        // screen "Loading".
        try {
            loadNumbered(number, changesBefore)
        } finally {
            change { stillLoadingFailed(number) }
        }
    }

    /**
     * Holding [lock]: the screen is still "Loading" (never loaded, no load error) after the load numbered [number] (or
     * the newest, for `null`) ended: "something unexpected", with "Try again".
     */
    private fun stillLoadingFailed(number: Long?) {
        if ((number == null || number == newest) && !loaded && loadError == null) loadError = words(StringKey.ProblemUnexpected)
    }

    private suspend fun loadNumbered(number: Long, changesBefore: Long) {
        val answer = attempt {
            coroutineScope {
                val duels = async { api.get("/duels").decodeAs(DuelList.serializer()) }
                val overview = async { api.get("/friends").decodeAs(FriendOverview.serializer()) }
                // Mapped at once to what the screen shows.
                val rows = duels.await().duels.mapNotNull { rowOf(it) }
                val friends = overview.await().friends.map { Challengeable(it.user.userId, it.user.displayName) }.sortedByName { it.name }
                rows to friends
            }
        } ?: return
        var reload: Map<String, Pair<String, Long>> = emptyMap()
        change {
            if (number != newest) return
            answer.fold(
                onSuccess = { (newRows, newFriends) ->
                    if (changesBefore == changes) {
                        rows = newRows
                        friends = newFriends
                        loaded = true
                        reload = freshDays()
                    }
                    loadError = null
                },
                onFailure = { loadError = explain(it).message ?: words(StringKey.ProblemUnexpected) },
            )
        }
        reloadDays(reload)
    }

    /** Declining and taking back answer 204: the duel goes from the lists, and the status says what happened. */
    private fun closeDuel(action: DuelsAction, path: String, duelId: String, said: Text): Job = act(action) {
        val answer = attempt { api.post(path, duelBody(duelId)) } ?: return@act
        answer.fold(
            onSuccess = {
                update {
                    rows = rows.filter { it.duelId != duelId }
                    status = said
                }
            },
            onFailure = { refused(it) },
        )
    }

    /** A refusal in the words of the app; lists that were out of date are loaded again. */
    private suspend fun refused(error: Throwable) {
        change { message = explainDuels(error) }
        if (isStaleDuels(error)) load()
    }

    /** One change at a time, for the whole screen (see [FriendsModel]). */
    private fun act(action: DuelsAction, quiet: Boolean = false, handler: CoroutineExceptionHandler? = null, task: suspend () -> Unit): Job {
        synchronized(lock) {
            if (!alive || working != null) return doneJob()
            working = action
            if (!quiet) {
                message = null
                status = null
            }
            publish()
        }

        return own.launch(handler ?: EmptyCoroutineContext) {
            try {
                task()
            } finally {
                synchronized(lock) {
                    working = null
                    if (alive) publish()
                }
            }
        }
    }

    private fun rowIn(place: Place, duelId: String): Row? = synchronized(lock) { rows.firstOrNull { it.duelId == duelId && it.place == place } }

    /** A duel as the screen shows it; `null` for one it does not list (declined by the user, or of a kind it does not know). */
    private fun rowOf(duel: Duel): Row? {
        val period = DuelPeriod.entries.firstOrNull { it.days == duel.periodDays } ?: return null
        val periodWords = words(period.words)
        val opponent = duel.opponent?.displayName
        val name: Any = opponent ?: words(StringKey.DuelsFormerFriend)
        val dates = datesOf(periodWords, duel.startsOn, duel.endsOn)

        return when (duel.status) {
            "proposed" -> if (duel.challenger) {
                Row(duel.id, Place.Outgoing, ChallengeView(duel.id, words(StringKey.DuelsOutgoing, name), periodWords, null, listOf(words(StringKey.DuelsWithdrawName, name))), name, null)
            } else {
                val until = localDayAt(duel.expiresAt, me.timeZone)?.let { words(StringKey.DuelsAnswerUntil, DayAndMonth(it)) }
                val actions = listOf(words(StringKey.DuelsAcceptName, name), words(StringKey.DuelsDeclineName, name))
                Row(duel.id, Place.Incoming, ChallengeView(duel.id, words(StringKey.DuelsIncoming, name, periodWords), periodWords, until, actions), name, null)
            }
            "active" -> {
                val standing = when (duel.standing) {
                    "ahead" -> words(StringKey.DuelsAhead)
                    "behind" -> words(StringKey.DuelsBehind, name)
                    "level" -> words(StringKey.DuelsLevel)
                    else -> if ((duel.mine?.countedDays ?: 0) + (duel.theirs?.countedDays ?: 0) == 0) words(StringKey.DuelsNoDayYet) else words(StringKey.DuelsStandingLater)
                }
                // Of the friend only the counted days: never a percentage, smoke-free days or check-ins.
                val counted = duel.theirs?.countedDays?.let { words(if (it == 1) StringKey.DuelsCountedOne else StringKey.DuelsCountedOther, name, it) }
                val view = RunningDuelView(
                    duelId = duel.id,
                    against = words(StringKey.DuelsAgainst, name),
                    dates = dates,
                    standing = standing,
                    own = duel.mine?.reductionPercent?.let(::ownReduction),
                    theirCounted = counted,
                    showDays = opponent?.let { words(StringKey.DuelsShowDaysName, it) },
                )
                Row(duel.id, Place.Running, view, name, opponent)
            }
            // What the user declined themself is nothing to list.
            "declined" -> when {
                !duel.challenger -> null
                opponent == null -> finished(duel, name, null, dates, words(StringKey.DuelsDeclinedAnonymous))
                else -> finished(duel, name, opponent, dates, words(StringKey.DuelsDeclinedByThem, opponent))
            }
            "expired" -> finished(
                duel, name, opponent, dates,
                when {
                    duel.challenger && opponent == null -> words(StringKey.DuelsExpiredMineAnonymous)
                    duel.challenger -> words(StringKey.DuelsExpiredMine, opponent!!)
                    opponent == null -> words(StringKey.DuelsExpiredTheirsAnonymous)
                    else -> words(StringKey.DuelsExpiredTheirs, opponent)
                },
            )
            "cancelled" -> finished(duel, name, opponent, dates, words(StringKey.DuelsCancelled))
            "forfeited" -> finished(duel, name, opponent, dates, words(StringKey.DuelsForfeited))
            "completed" -> {
                val ending = when (duel.outcome) {
                    "won" -> if (opponent == null) words(StringKey.DuelsWonAnonymous) else words(StringKey.DuelsWon, opponent)
                    "lost" -> if (opponent == null) words(StringKey.DuelsLostAnonymous) else words(StringKey.DuelsLost, opponent)
                    else -> if (opponent == null) words(StringKey.DuelsDrawAnonymous) else words(StringKey.DuelsDraw, opponent)
                }
                finished(duel, name, opponent, dates, ending)
            }
            // A status this version does not know is left out.
            else -> null
        }
    }

    /** A duel that is over; only a decided one has results, XP and its days. */
    private fun finished(duel: Duel, name: Any, opponent: String?, dates: Text, ending: Text): Row {
        val decided = duel.status == "completed"
        val theirs = duel.theirs?.reductionPercent
        val xp = duel.xp ?: 0
        val view = FinishedDuelView(
            duelId = duel.id,
            ending = ending,
            dates = dates,
            own = if (decided) duel.mine?.reductionPercent?.let(::ownReduction) else null,
            theirs = if (decided && opponent != null && theirs != null) theirReduction(opponent, theirs) else null,
            // A reward of 0 is not celebrated (FR-COMP-03).
            xp = if (decided && xp > 0) words(StringKey.DuelsXp, Amount(xp)) else null,
            showDays = if (decided && opponent != null) words(StringKey.DuelsShowDaysName, opponent) else null,
        )

        return Row(duel.id, Place.Finished, view, name, if (decided) opponent else null)
    }

    // --- the state; every function below is called holding [lock] ---

    /** A new request of the days of [duelId]: its number. */
    private fun askDays(duelId: String): Long {
        val number = ++daysCount
        daysAsked = daysAsked + (duelId to number)

        return number
    }

    /**
     * The rows were just replaced: the tables of duels that are gone (or whose days cannot be shown any more) close, and
     * each table still open is asked anew (by opponent's name and number, for [reloadDays]).
     */
    private fun freshDays(): Map<String, Pair<String, Long>> {
        val opponents = rows.mapNotNull { row -> row.opponent?.let { row.duelId to it } }.toMap()
        days = days.filterKeys { it in opponents }
        daysAsked = daysAsked.filterKeys { it in opponents }

        return days.keys.associateWith { (opponents.getValue(it) to askDays(it)) }
    }

    /** The friend chosen, or the first one (also when the one chosen is not a friend any more). */
    private fun opponent(): Challengeable? = friends.firstOrNull { it.userId == chosen } ?: friends.firstOrNull()

    private inline fun update(block: () -> Unit) = change {
        if (loaded) changes += 1
        block()
    }

    private inline fun change(block: () -> Unit) {
        synchronized(lock) {
            if (!alive) return
            block()
            publish()
        }
    }

    private fun publish() {
        @Suppress("UNCHECKED_CAST")
        fun <T> viewsIn(place: Place): List<T> = rows.filter { it.place == place }.map { it.view as T }
        val shown = rows.isNotEmpty()
        _state.value = DuelsState(
            loaded = loaded,
            loadError = loadError,
            none = if (loaded && !shown) words(StringKey.DuelsNone) else null,
            incoming = viewsIn(Place.Incoming),
            outgoing = viewsIn(Place.Outgoing),
            running = viewsIn(Place.Running),
            finished = viewsIn(Place.Finished),
            newDuel = if (loaded) NewDuelView(friends, opponent()?.userId, period, if (friends.isEmpty()) words(StringKey.DuelsNoFriends) else null) else null,
            days = days,
            loadingDays = loadingDays,
            message = message,
            status = status,
            working = working,
        )
    }

    private companion object {
        /** "1 week, 30 November to 6 December 2026", or the period alone before the duel has dates. */
        fun datesOf(period: Text, startsOn: String?, endsOn: String?): Text {
            val ends = if (startsOn == null || endsOn == null) null else periodEnds(startsOn, endsOn)

            return if (ends == null) period else words(StringKey.DuelsDates, period, ends.first, ends.second)
        }

        /** "You: 40 % less", "You: 12 % more": never a minus sign. */
        fun ownReduction(percent: Int): Text =
            if (percent < 0) words(StringKey.DuelsYouMore, -percent) else words(StringKey.DuelsYouLess, percent)

        fun theirReduction(name: String, percent: Int): Text =
            if (percent < 0) words(StringKey.DuelsTheyMore, name, -percent) else words(StringKey.DuelsTheyLess, name, percent)

        /** A day's level (`DuelDayLevel`); `null` while it does not count, and for a level this version does not know. */
        fun levelOf(level: String?): Text? = when (level) {
            "smoke_free" -> words(StringKey.DuelsDayLevelSmokeFree)
            "well_under" -> words(StringKey.DuelsDayLevelWellUnder)
            "under" -> words(StringKey.DuelsDayLevelUnder)
            "not_under" -> words(StringKey.DuelsDayLevelNotUnder)
            else -> null
        }
    }
}
