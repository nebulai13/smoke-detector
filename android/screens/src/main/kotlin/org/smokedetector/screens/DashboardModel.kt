package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.api.WrongAccountError
import org.smokedetector.core.logging.Day
import org.smokedetector.core.logging.DayStatus
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.logging.RejectReason
import org.smokedetector.core.logging.Rejected
import org.smokedetector.core.logging.SyncStatus
import org.smokedetector.core.logging.SyncTriggers
import org.smokedetector.core.logging.startAutoSync
import java.time.LocalDate

// Slice 2: the dashboard (SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06, FR-SOC-03, NFR-03, NFR-09; HLD §6.2 "The dashboard:
// counting", "The check-in", "Nudges on the dashboard", "The progress", "Logging out with logs waiting"; the web's
// `app/useToday.ts`, `screens/DashboardScreen.tsx` and `screens/dashboard/*`).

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
) {
    /**
     * Keys and type names only (NFR-06): no count of the day, no name of a friend, no number of the progress. The texts
     * print their keys ([Text.toString]); the day, the progress and the lists are said only by whether they are there.
     */
    override fun toString(): String =
        "DashboardState(today=${today != null}, count=$count, countWords=$countWords, loadError=$loadError, product=$product, " +
            "productsOpen=$productsOpen, canLog=$canLog, waiting=$waiting, canUndo=$canUndo, rejections=${rejections.size}, " +
            "nudges=${nudges.size}, canCheckIn=$canCheckIn, checkedIn=$checkedIn, checkingIn=$checkingIn, " +
            "celebration=${celebration != null}, openDays=${openDays.size}, progress=${progress != null}, message=$message, " +
            "loggingOut=$loggingOut, logoutQuestion=$logoutQuestion)"
}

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
    scope: CoroutineScope,
    private val triggers: SyncTriggers,
) {
    // How it keeps its state while several coroutines act at once:
    // - Everything it knows is in the fields below, changed only under [lock], a plain monitor (no suspension inside),
    //   and every change ends with [publish], which builds the whole [DashboardState] from the fields in one step. So a
    //   new day and the nudges it drops are one change of the state, never two.
    // - Its work runs in [own], a child job of the caller's scope: [close] cancels it, and [alive] makes sure an answer
    //   still on its way (the logbook's run lives in the logbook's own scope) changes nothing afterwards.
    // - The syncs of the dashboard take turns on [syncing], so that "the outbox is empty after this run" is said about
    //   this run alone. The core's auto sync calls the same function.
    private val lock = Any()
    private val job = SupervisorJob(scope.coroutineContext[Job])

    // Nothing escapes the model (a logbook that throws where nobody expected it, an answer that cannot be read): it is
    // said on the screen as "something unexpected", never thrown to the thread.
    private val nothingEscapes = CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("DashboardModel", error)
        change { message = words(StringKey.ProblemUnexpected) }
    }
    private val own = CoroutineScope(scope.coroutineContext + job + nothingEscapes)
    private val syncing = Mutex()
    private val api = services.apiFor(me.id)

    // Guarded by `lock`.
    private var alive = true
    private var serverDay: Day? = null
    // Raised with every day taken over, so that an older answer does not replace a newer one; [progressStamp] the same
    // for the progress (a check-in's answer is newer than a reload asked before it).
    private var stamp = 0L
    private var progressStamp = 0L
    // The date whose two earlier days were loaded; `null` until they were (a failure is asked again at the next reload).
    private var earlierFor: String? = null
    private var loadedOnce = false
    private var loadError: Text? = null
    private var progress: Progress? = null
    private var pending = 0
    private var rejections: List<Rejected> = emptyList()
    private var earlier: List<Day> = emptyList()
    private var nudges: List<PublicUser> = emptyList()
    private var nudgesAsked = 0L
    private val unsettled = LinkedHashMap<String, Unsettled>()
    private var nextKey = 0L
    private var lastLog: LastLog? = null
    private var product: ProductType = me.plan?.defaultProduct ?: ProductType.Cigarette
    private var productsOpen = false
    private var message: Text? = null
    private var checkingIn = false
    private var celebration: Celebration? = null
    private var loggingOut = false
    private var leaving = false
    private var logoutQuestion: Text? = null
    private var stopAutoSync: (() -> Unit)? = null
    private var started = false

    /** A change of the count that the server's day does not hold yet. [written]: it is in the outbox (or gone from it). */
    private class Unsettled(val delta: Int, var written: Boolean = false)

    /** The log of this visit that "Undo" takes back. */
    private class LastLog(val key: String, val id: String, val count: Int)

    private val _state = MutableStateFlow(DashboardState(product = product))

    public val state: StateFlow<DashboardState> = _state.asStateFlow()

    /** Loads the dashboard and starts sending the outbox. Called once, when the screen is shown. */
    public fun start(): Job {
        if (synchronized(lock) { started.also { started = true } }) return Job().apply { complete() }

        return own.launch {
            val remembered = try {
                lastProduct.read(me.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (remembered != null) change { product = remembered }
            // Coming to the front: another device may have logged, a friend may have nudged. Listening before anything
            // is asked, so that nothing is missed; in the model's scope, not in this start's (it never ends by itself).
            own.launch(start = CoroutineStart.UNDISPATCHED) {
                triggers.cameToFront.collect {
                    launch { loadDashboard() }
                    launch { loadNudges() }
                }
            }
            // The core's auto sync: at once (its first run is part of this start), when the connection comes back and
            // when the app comes to the front.
            val firstSync = CompletableDeferred<Unit>()
            val stop = startAutoSync(own, triggers, sync = {
                try {
                    syncNow()
                } finally {
                    firstSync.complete(Unit)
                }
            })
            synchronized(lock) { stopAutoSync = stop }
            coroutineScope {
                launch { loadDashboard() }
                launch { loadNudges() }
                launch { refreshRejections() }
                launch { firstSync.await() }
            }
        }
    }

    /** The screen is gone: the auto sync stops, nothing more is sent or asked, no answer changes the state. */
    public fun close() {
        val stop = synchronized(lock) {
            alive = false
            stopAutoSync
        }
        stop?.invoke()
        job.cancel()
    }

    /** The UI's signal that the date may have changed (see above): loads the day again. */
    public fun dayMayHaveChanged(): Job = own.launch { loadDashboard() }

    /** "Something else": opens the list of the other products, or closes it. */
    public fun toggleProducts() {
        change { productsOpen = !productsOpen }
    }

    /** Closes the list of the other products (the back button, or Escape on a keyboard). */
    public fun closeProducts() {
        change { productsOpen = false }
    }

    /**
     * "+1": logs one of [product] (`null`: the big button's). A product chosen from the list closes the list and is the
     * big button's from then on, for this account on this device.
     */
    public fun log(product: ProductType? = null): Job {
        // Counted at once (optimistic), before anything is stored or sent.
        val (key, chosen) = synchronized(lock) {
            if (!alive || loggingOut || leaving) return Job().apply { complete() }
            val chosen = product ?: this.product
            this.product = chosen
            productsOpen = false
            message = null
            val key = "log-${++nextKey}"
            unsettled[key] = Unsettled(1)
            publish()
            key to chosen
        }

        // A tap is the user's: closing the screen (a switch of tab) must not lose it. The work starts even when the
        // model is closed before it is dispatched (ATOMIC), and its writes run where a close cannot cut them
        // (NonCancellable). Only a real logout undoes a write that lands late.
        return own.launch(start = CoroutineStart.ATOMIC) {
            val entry = withContext(NonCancellable) {
                try {
                    lastProduct.write(me.id, chosen)
                } catch (_: Exception) {
                    // The choice is lost: the plan's product is the big button's again next time.
                }
                // A logout came while the product was being written (the write may have landed after the device forgot
                // the account): forgotten again, and nothing is logged. The logout's clearing is never waited for.
                if (isLeaving()) {
                    forgetQuietly()
                    change { unsettled.remove(key) }
                    return@withContext null
                }
                val entry = try {
                    logbook().log(LogInput(chosen))
                } catch (e: Exception) {
                    // Not kept, so not counted: what cannot be kept is not shown as logged.
                    change {
                        unsettled.remove(key)
                        message = words(if (e is IllegalArgumentException) StringKey.ProblemUnexpected else StringKey.DashboardCannotKeepLogs)
                    }
                    return@withContext null
                }
                // A logout came while the log was being written: what it wrote is taken out again (the logbook may have
                // been emptied before the write landed).
                if (isLeaving()) {
                    quietly { logbook().remove(entry.id) }
                    forgetQuietly()
                    change { unsettled.remove(key) }
                    return@withContext null
                }
                entry
            } ?: return@launch
            // Closed meanwhile: the log is kept and waits for the next sync (the next dashboard, the background sync);
            // nothing of this closed screen changes any more.
            change {
                unsettled[key]?.written = true
                lastLog = LastLog(key, entry.id, entry.count)
            }
            // "Waiting" is said once a sync could not send it, not in the moment before the first try.
            quietSync()
        }
    }

    /** "Undo": takes back the last log of this visit. */
    public fun undo(): Job {
        val last = synchronized(lock) {
            val last = lastLog ?: return Job().apply { complete() }
            if (loggingOut || leaving) return Job().apply { complete() }
            lastLog = null
            publish()
            last
        }

        return own.launch {
            try {
                logbook().remove(last.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not taken back: the log is still there and still counted, and Undo can be tried again.
                change {
                    if (lastLog == null) lastLog = last
                    message = words(StringKey.ProblemUnexpected)
                }
                return@launch
            }
            // Taken back. Not counted by the server yet: only this visit's +1 goes. Counted already: one less on top.
            change {
                if (unsettled.remove(last.key) == null) unsettled["undo-${last.key}"] = Unsettled(-last.count, written = true)
                message = null
            }
            val waiting = try {
                logbook().pending()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                change { message = words(StringKey.ProblemUnexpected) }
                null
            }
            if (waiting != null) change { pending = waiting }
            quietSync()
        }
    }

    /** "OK" of a refused log: it is gone from the logbook's rejections. */
    public fun dismiss(id: String): Job = own.launch {
        try {
            val book = logbook()
            book.dismissRejection(id)
            refreshRejections(book)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            change { message = words(StringKey.ProblemUnexpected) }
        }
    }

    /** "Try again" after [DashboardState.loadError]: sends what waits, then asks for the dashboard. */
    public fun retry(): Job {
        val since = synchronized(lock) {
            loadError = null
            publish()
            stamp
        }

        // What waits goes first: the day its answer brings is not replaced by the dashboard asked after it.
        return own.launch {
            quietSync()
            loadDashboard(since)
        }
    }

    /** "Done for today" ([date] the server's today) or "Check in …" of an open day. */
    public fun checkIn(date: String): Job {
        synchronized(lock) {
            if (checkingIn || !alive || loggingOut || leaving) return Job().apply { complete() }
            checkingIn = true
            message = null
            publish()
        }

        return own.launch {
            try {
                checkInNow(date)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checkInFailed(date, e)
            } finally {
                change { checkingIn = false }
            }
        }
    }

    /** "Log out" (see above). */
    public fun logOut(): Job {
        synchronized(lock) {
            if (loggingOut || leaving) return Job().apply { complete() }
            loggingOut = true
            publish()
        }

        return own.launch {
            try {
                val waiting = try {
                    quietSync()
                    logbook().pending()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The logbook cannot even be opened: nothing can be sent, nothing is lost by logging out.
                    0
                }
                if (waiting > 0) {
                    change { logoutQuestion = Text.Plural(PluralKey.LogoutLost, waiting) }
                    return@launch
                }
                leave()
            } finally {
                change { loggingOut = false }
            }
        }
    }

    /** "Stay logged in" (and the back button) of the question: it closes, the logs keep waiting. */
    public fun stayLoggedIn() {
        change { logoutQuestion = null }
    }

    /** "Log out anyway": the logs that wait are lost with the logbook ([SignedInArea.logOut]). */
    public fun logOutAnyway(): Job {
        change { logoutQuestion = null }

        return own.launch { leave() }
    }

    // --- loading ---

    /** `since`: the stamp from which a day taken meanwhile is newer than this answer (default: when it is asked). */
    private suspend fun loadDashboard(since: Long? = null) {
        val (at, progressAt) = synchronized(lock) { (since ?: stamp) to progressStamp }
        val dashboard = try {
            contractJson.decodeFromJsonElement(Dashboard.serializer(), api.get("/me/dashboard") ?: throw unexpected())
                .also { if (!isDate(it.today.date)) throw unexpected() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when {
                e is ApiProblem && e.type == "plan_required" -> if (isAlive()) onPlanRequired()
                // Once the dashboard is shown, a reload that fails (in the background) changes nothing. Before, the
                // problem is said with "Try again", also for a token that is another account's (it may be this account's
                // again by then).
                else -> change { if (!loadedOnce) loadError = explain(if (e is IllegalArgumentException) unexpected() else e).message }
            }
            return
        }
        var dates: Pair<String?, String>? = null
        var earlierMissing: String? = null
        change {
            // An older answer never replaces what a newer one (a check-in) brought.
            if (progressStamp == progressAt) progress = dashboard.progress
            if (stamp == at) dates = takeDay(dashboard.today)
            // Loaded only when the screen has a day now: an answer dropped as older is not "loaded", so a reload after it
            // that fails still says so with "Try again" instead of leaving an empty screen.
            if (serverDay != null) {
                loadedOnce = true
                loadError = null
            }
            earlierMissing = serverDay?.date?.takeIf { earlierFor != it && dates == null }
        }
        dates?.let { (before, now) -> dateChanged(before, now) }
        // The earlier days of the same date that could not be loaded before are asked again.
        earlierMissing?.let { loadEarlier(it) }
    }

    /**
     * Takes [day] as the server's today. Must be called holding [lock]. A new date drops the nudges in the same change
     * (they belong to the day they were asked for). Returns the dates before and now when the date changed.
     */
    private fun takeDay(day: Day): Pair<String?, String>? {
        val before = serverDay?.date
        serverDay = day
        stamp += 1
        if (before == day.date) return null
        // Everything of the day before goes in the same change: its earlier days, its nudges, its celebration, "Undo"
        // (it would take back a log of another day) and the optimistic +1s (the logs that wait belong to their day).
        earlier = emptyList()
        earlierFor = null
        if (before != null) {
            nudges = emptyList()
            // An answer still on its way may be of the day before: only a question asked from now on counts.
            nudgesAsked += 1
            celebration = null
            lastLog = null
            unsettled.clear()
        }
        return before to day.date
    }

    /** A new date of the server's today: its two earlier days, and (for a date after the first) its nudges. */
    private suspend fun dateChanged(before: String?, now: String) = coroutineScope {
        launch { loadEarlier(now) }
        if (before != null) launch { loadNudges() }
    }

    /** The two days before the server's today, by the date string alone (never the device's clock). Silent on failure. */
    private suspend fun loadEarlier(today: String) {
        val date = LocalDate.parse(today)
        val list = quietly {
            contractJson.decodeFromJsonElement(
                DayList.serializer(),
                api.get("/days", query = linkedMapOf("from" to date.minusDays(2).toString(), "to" to date.minusDays(1).toString())) ?: return,
            )
        } ?: return
        // A day the UI could not write is not shown; that something is wrong is said.
        if (list.days.any { !isDate(it.date) }) {
            change { message = words(StringKey.ProblemUnexpected) }
            return
        }
        change {
            if (serverDay?.date == today) {
                earlier = list.days
                earlierFor = today
            }
        }
    }

    /** Who nudged the user today. Silent on failure: a nudge is a hint, and the dashboard works without it. */
    private suspend fun loadNudges() {
        val number = synchronized(lock) { ++nudgesAsked }
        val answer = quietly { contractJson.decodeFromJsonElement(Nudges.serializer(), api.get("/nudges") ?: return) } ?: return
        change { if (number == nudgesAsked) nudges = answer.nudges.map { it.user } }
    }

    private suspend fun refreshRejections(book: Logbook? = null) {
        val refused = quietly { (book ?: logbook()).rejections() } ?: return
        change {
            rejections = refused
            if (lastLog?.let { last -> refused.any { it.id == last.id } } == true) lastLog = null
        }
    }

    // --- sending ---

    private suspend fun quietSync() {
        try {
            syncNow()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The logs wait in the outbox, and "N logs waiting" says so: the next trigger tries again.
        }
    }

    /** Sends the outbox, then shows what the server answered (see the class). One at a time. */
    private suspend fun syncNow(): Unit = syncing.withLock {
        val book = logbook()
        // Items that wait now and are gone afterwards without this run sending them were sent by another logbook of
        // this account (the background worker later): the server's day changed all the same.
        val before = book.pending()
        var day: Day? = null
        var sent = false
        var refused = false
        var settled = false
        try {
            for (round in 1..MAX_ROUNDS) {
                if (!isAlive()) return@withLock
                val outcome = book.sync()
                val done = outcome.accepted + outcome.rejected.size
                sent = sent || done > 0
                refused = refused || outcome.rejected.isNotEmpty()
                // Only the day the dashboard knows as today: without it, a day of the answer may be an old one (logs of
                // yesterday sent after midnight), and nothing is guessed.
                val date = synchronized(lock) { serverDay?.date }
                day = (if (date == null) null else outcome.days.firstOrNull { it.date == date }) ?: day
                // Written before the outbox is counted: if it is empty then, these are all in the server's count.
                val written = synchronized(lock) { unsettled.filterValues { it.written }.keys.toList() }
                val waiting = book.pending()
                change {
                    pending = waiting
                    // More written changes than items that wait: the oldest have left the outbox (counted by the server,
                    // or refused), so they are no longer added on top: a reload after a partial sync counts them once.
                    written.take(maxOf(0, written.size - waiting)).forEach { unsettled.remove(it) }
                }
                // More than one batch, or a log that was corrected while its batch was on its way.
                if (outcome.status == SyncStatus.Synced && waiting > 0 && done > 0 && round < MAX_ROUNDS) continue
                if (outcome.status == SyncStatus.Synced && waiting == 0) {
                    settled = true
                    change { written.forEach { unsettled.remove(it) } }
                }
                break
            }
        } catch (e: Exception) {
            val waiting = try {
                book.pending()
            } catch (_: Exception) {
                null
            }
            if (waiting != null) change { pending = waiting }
            throw e
        } finally {
            withContext(NonCancellable) { refreshRejections(book) }
        }
        if (!isAlive()) return@withLock
        // The day of the answer for today is the server's count of what it took, also when the outbox is not empty yet
        // (a first batch taken, a second without a connection): showing it never shows less than the truth. The
        // optimistic changes still on top are only those of items that still wait (the reconciliation of each round).
        val taken = day
        if (taken != null && !refused) {
            var dates: Pair<String?, String>? = null
            change { dates = takeDay(taken) }
            dates?.let { (was, now) -> dateChanged(was, now) }
        } else if (settled && (sent || before > 0)) {
            // The server's day changed with what was sent: a reload asked before now (the one of the start, say) is
            // older than this one and must not replace it, whichever answer arrives first.
            change { stamp += 1 }
            loadDashboard()
        }
    }

    // --- the check-in ---

    private suspend fun checkInNow(date: String) {
        // What waits first: the check-in confirms the count, which must hold every log (FR-LOG-04).
        syncNow()
        if (logbook().pending() > 0) throw NetworkError()
        val at = synchronized(lock) { stamp }
        val result = contractJson.decodeFromJsonElement(
            CheckInResult.serializer(),
            api.post("/days/{date}/check-in", pathParams = mapOf("date" to date)) ?: throw unexpected(),
        )
        var dates: Pair<String?, String>? = null
        change {
            progress = result.progress
            progressStamp += 1
            val current = serverDay
            if (current?.date == result.day.date) {
                // A newer day (a sync that brought a log meanwhile) is not replaced; it is checked in all the same.
                if (stamp == at) dates = takeDay(result.day) else serverDay = current.copy(checkedIn = current.checkedIn || result.day.checkedIn)
            }
            earlier = earlier.map { if (it.date == result.day.date) result.day else it }
            celebration = celebrate(date, result.events)
        }
        dates?.let { (was, now) -> dateChanged(was, now) }
    }

    private fun checkInFailed(date: String, error: Exception) {
        val type = (error as? ApiProblem)?.type
        when (type) {
            // The server has no plan for this account: the onboarding, not an error.
            "plan_required" -> if (isAlive()) onPlanRequired()
            "day_finalized" -> {
                // Final meanwhile: it cannot be checked in any more, so it is not "still open" either.
                change {
                    message = words(StringKey.DashboardDayClosed)
                    earlier = earlier.filter { it.date != date }
                }
                own.launch { loadDashboard() }
            }
            // Trying again cannot help.
            "day_in_future", "day_before_start" -> change { message = words(StringKey.DashboardCannotCheckIn) }
            else -> change { message = explain(if (error is IllegalArgumentException) unexpected() else error).message }
        }
    }

    /** The celebration of a check-in of [date]. Must be called holding [lock] (it reads the open days as they are now). */
    private fun celebrate(date: String, events: List<DayEvent>): Celebration {
        val known = events.mapNotNull { event -> DayEventType.entries.firstOrNull { it.wire == event.type }?.let { it to (event.value ?: 0) } }
        val lines = known.mapTo(ArrayList()) { (type, value) -> eventWords(type, value) }
        // The streak ended because a later day is still open: say which one, and that checking it in keeps the streak.
        if (known.none { it.first == DayEventType.StreakExtended }) {
            val later = openDays().map { it.date }.filter { it > date }.minOrNull()
            if (later != null) {
                lines += if (later == yesterdayOf(serverDay?.date)) {
                    words(StringKey.DashboardStreakEndedYesterday)
                } else {
                    words(StringKey.DashboardStreakEndedDay, DayAndMonth(later))
                }
            }
        }

        return Celebration(date, known.map { it.first }, lines)
    }

    private fun eventWords(type: DayEventType, value: Int): Text = when (type) {
        DayEventType.CheckedIn -> words(StringKey.EventCheckedIn)
        DayEventType.UnderLimitDay -> Text.Plural(PluralKey.EventUnderLimitDay, value)
        DayEventType.SmokeFreeDay -> words(StringKey.EventSmokeFreeDay)
        DayEventType.StreakExtended -> Text.Plural(PluralKey.EventStreakExtended, value)
        DayEventType.StreakMilestone -> Text.Plural(PluralKey.EventStreakMilestone, value)
        DayEventType.FreezeEarned -> words(StringKey.EventFreezeEarned)
        DayEventType.FreezeUsed -> words(StringKey.EventFreezeUsed)
        DayEventType.StreakBroken -> words(StringKey.EventStreakBroken)
        DayEventType.LevelUp -> words(StringKey.EventLevelUp, value)
    }

    // --- logging out ---

    /** A real logout is under way. Closing the screen (a switch of tab) is not one: it forgets nothing. */
    private fun isLeaving(): Boolean = synchronized(lock) { leaving }

    /** Forgets what the device keeps for the account (also the product logged last). Never throws. */
    private suspend fun forgetQuietly() {
        quietly { device.accountData.forget(me.id) }
    }

    private suspend fun leave() {
        // From here on nothing more is logged: the logbook is being emptied.
        change { leaving = true }
        area.logOut().join()
    }

    // --- the state ---

    private suspend fun logbook(): Logbook = device.logbooks.logbookFor(me.id)

    private fun isAlive(): Boolean = synchronized(lock) { alive }

    /** Changes the fields and publishes the state, in one step; nothing changes once the dashboard is closed. */
    private inline fun change(block: () -> Unit) {
        synchronized(lock) {
            if (!alive) return
            block()
            publish()
        }
    }

    /** The days before today that are open and not checked in, oldest first. Must be called holding [lock]. */
    private fun openDays(): List<Day> {
        val today = serverDay?.date ?: return emptyList()
        val before = LocalDate.parse(today)
        // Only the two days before the server's today, whatever else an answer holds.
        val candidates = setOf(before.minusDays(1).toString(), before.minusDays(2).toString())
        return earlier
            .filter { it.status == DayStatus.Provisional && !it.checkedIn && it.date in candidates }
            .sortedBy { it.date }
    }

    /** Builds the whole state from the fields. Must be called holding [lock]. */
    private fun publish() {
        val server = serverDay
        val delta = unsettled.values.sumOf { it.delta }
        val today = server?.let { it.copy(count = maxOf(0, it.count + delta), remaining = maxOf(0, it.limit - it.count - delta)) }
        val yesterday = yesterdayOf(server?.date)
        _state.value = DashboardState(
            today = today,
            count = today?.let { words(StringKey.DashboardCount, it.count, it.limit) },
            countWords = today?.let { countWords(it) },
            loadError = loadError,
            product = product,
            productsOpen = productsOpen,
            otherProducts = if (productsOpen) ProductType.entries.filter { it != product } else emptyList(),
            canLog = !loggingOut && !leaving,
            waiting = if (pending > 0) Text.Plural(PluralKey.DashboardWaiting, pending) else null,
            canUndo = lastLog != null,
            rejections = rejections.map { RejectionNote(it.id, words(rejectionKey(it.reason))) },
            // A nudge is about today's check-in: none once the day shown is checked in, whatever an answer said.
            nudges = if (today == null || today.checkedIn || loadError != null) emptyList() else nudges.map { words(StringKey.DashboardNudgedBy, it.displayName) },
            canCheckIn = today != null && !today.checkedIn && loadError == null,
            checkedIn = today?.checkedIn == true,
            checkingIn = checkingIn,
            celebration = celebration,
            openDays = openDays().map { day ->
                if (day.date == yesterday) {
                    OpenDay(day.date, true, words(StringKey.DashboardOpenYesterday, day.count, day.limit), words(StringKey.DashboardCheckInYesterday))
                } else {
                    OpenDay(
                        day.date,
                        false,
                        words(StringKey.DashboardOpenDay, DayAndMonth(day.date), day.count, day.limit),
                        words(StringKey.DashboardCheckInDay, DayAndMonth(day.date)),
                    )
                }
            },
            progress = progress?.let { view(it) },
            message = message,
            loggingOut = loggingOut || leaving,
            logoutQuestion = logoutQuestion,
        )
    }

    private companion object {
        /** How often one sync goes round again while the outbox empties. */
        const val MAX_ROUNDS = 10

        fun countWords(today: Day): Text = when {
            today.count < today.limit -> Text.Plural(PluralKey.DashboardLeft, today.limit - today.count)
            today.count == today.limit -> words(if (today.limit == 0) StringKey.DashboardSmokeFree else StringKey.DashboardAtLimit)
            // Neutral, never an alarm (FR-LOG-06).
            else -> words(StringKey.DashboardOver)
        }

        fun view(progress: Progress) = ProgressView(
            checkInStreak = Text.Plural(PluralKey.ProgressDays, progress.checkInStreak.current),
            underLimitStreak = Text.Plural(PluralKey.ProgressDays, progress.underLimitStreak.current),
            freezes = progress.freezes,
            level = progress.level.number,
            xp = progress.xp,
            xpIntoLevel = progress.level.xpIntoLevel,
            xpForNextLevel = progress.level.xpForNextLevel,
            note = if (progress.provisional) words(StringKey.ProgressProvisional) else null,
        )

        fun rejectionKey(reason: RejectReason): StringKey = when (reason) {
            RejectReason.DayFinalized -> StringKey.RejectionDayFinalized
            RejectReason.InFuture -> StringKey.RejectionInFuture
            RejectReason.BeforeStart -> StringKey.RejectionBeforeStart
            RejectReason.DayFull -> StringKey.RejectionDayFull
            RejectReason.NotYours -> StringKey.RejectionNotYours
            RejectReason.Unknown -> StringKey.RejectionUnknown
        }

        /** The day before [date], from the server's date string alone. */
        fun yesterdayOf(date: String?): String? = date?.let { LocalDate.parse(it).minusDays(1).toString() }

        fun unexpected() = ApiProblem(200, "unexpected_response", "Unexpected response")

        /** A local day as the contract writes it, `YYYY-MM-DD`, that is a real date. */
        fun isDate(text: String): Boolean = try {
            LocalDate.parse(text)
            true
        } catch (_: java.time.format.DateTimeParseException) {
            false
        }

        /** Runs a request whose failure is silent (the nudges, the earlier days, the rejections). */
        inline fun <T> quietly(block: () -> T): T? = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
