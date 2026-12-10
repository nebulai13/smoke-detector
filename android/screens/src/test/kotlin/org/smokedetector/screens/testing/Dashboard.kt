package org.smokedetector.screens.testing

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.smokedetector.core.logging.Day
import org.smokedetector.core.logging.DayStatus
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.logging.SyncTriggers
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DashboardModel
import org.smokedetector.screens.DayAndMonth
import org.smokedetector.screens.LastProductStore
import org.smokedetector.screens.Me
import org.smokedetector.screens.Progress
import org.smokedetector.screens.ProgressLevel
import org.smokedetector.screens.PublicUser
import org.smokedetector.screens.Route
import org.smokedetector.screens.Streak
import org.smokedetector.screens.Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Slice 2: what the dashboard tests share (the web's `src/test/app.tsx` for the dashboard: `day`, `progress`, the
// account's dashboard, days and nudges, and the `givenLogsAreAccepted` of web/src/app/dashboard.test.tsx).

/** The local day the fake server calls today. Not the device's date: the dashboard must take the server's word. */
const val TODAY = "2026-12-02"
const val YESTERDAY = "2026-12-01"
const val TWO_DAYS_AGO = "2026-11-30"

/** `Day` of the contract; three of five today, open, not checked in. */
fun day(
    date: String = TODAY,
    count: Int = 3,
    limit: Int = 5,
    remaining: Int = 2,
    checkedIn: Boolean = false,
    status: DayStatus = DayStatus.Provisional,
): Day = Day(date, count, limit, remaining, checkedIn, status)

/** `Progress` of the contract: streaks of 3 and 2 days, one freeze, level 2 with 140 XP (40 of 150 to the next). */
fun progress(
    checkInStreak: Streak = Streak(3, 9),
    underLimitStreak: Streak = Streak(2, 4),
    freezes: Int = 1,
    xp: Int = 140,
    level: ProgressLevel = ProgressLevel(2, 40, 150),
    provisional: Boolean = false,
): Progress = Progress(checkInStreak, underLimitStreak, freezes, xp, level, provisional)

/** `Day` as the server writes it (by hand, so that the tests check the decoding too). */
fun dayJson(day: Day): JsonObject = buildJsonObject {
    put("date", day.date)
    put("count", day.count)
    put("limit", day.limit)
    put("remaining", day.remaining)
    put("checkedIn", day.checkedIn)
    put("status", if (day.status == DayStatus.Final) "final" else "provisional")
}

/** `Progress` as the server writes it. */
fun progressJson(progress: Progress): JsonObject = buildJsonObject {
    putJsonObject("checkInStreak") {
        put("current", progress.checkInStreak.current)
        put("longest", progress.checkInStreak.longest)
    }
    putJsonObject("underLimitStreak") {
        put("current", progress.underLimitStreak.current)
        put("longest", progress.underLimitStreak.longest)
    }
    put("freezes", progress.freezes)
    put("xp", progress.xp)
    putJsonObject("level") {
        put("number", progress.level.number)
        put("xpIntoLevel", progress.level.xpIntoLevel)
        put("xpForNextLevel", progress.level.xpForNextLevel)
    }
    put("provisional", progress.provisional)
}

/** A `DayEvent` as the server writes it: `"checked_in"`, or `"streak_extended" to 4`. */
fun event(type: String, value: Int? = null): JsonObject = buildJsonObject {
    put("type", type)
    if (value != null) put("value", value)
}

/** `CheckInResult` as the server writes it. */
fun checkInAnswer(day: Day, events: List<JsonObject>, progress: Progress = progress()): MockResponse = json(
    buildJsonObject {
        put("day", dayJson(day))
        put("events", JsonArray(events))
        put("progress", progressJson(progress))
    },
)

/** `PublicUser` of a friend. */
fun person(number: Int, displayName: String): PublicUser =
    PublicUser("0193b000-0000-7000-8000-${number.toString().padStart(12, '0')}", displayName, "avatar-02")

val BOB = person(2, "Bob")
val CAROL = person(3, "Carol")

/** The date of a check-in request (`/api/v1/days/2026-12-02/check-in`). */
fun Received.checkInDate(): String = path.removePrefix(FakeServer.API_ROOT + "/days/").removeSuffix("/check-in")

/**
 * The account's dashboard, days and nudges on the fake server (the web's `SignedIn`). What `GET /me/dashboard` answers
 * can be changed ([setDashboard]); a `plan_required` for an account without a plan, as the server does.
 */
class AccountServer(val me: Me) {
    @Volatile var today: Day = day()
    @Volatile var progress: Progress = progress()
    @Volatile var earlierDays: List<Day> = emptyList()
    @Volatile var nudges: List<PublicUser> = emptyList()

    /** `GET /nudges` fails with 503 while this is set. */
    @Volatile var nudgesFail: Boolean = false

    /** How often the dashboard was asked for. */
    val dashboardRequests = AtomicInteger()

    /** The query of every `GET /days`, e.g. `from=2026-11-30&to=2026-12-01`. */
    val daysAsked = CopyOnWriteArrayList<String>()

    fun setDashboard(today: Day, progress: Progress = progress()) {
        this.today = today
        this.progress = progress
    }
}

/** Every log item a sync brought, in order, with the `Authorization` it came with. */
class SyncServer {
    val items = CopyOnWriteArrayList<JsonObject>()
    val authorizations = CopyOnWriteArrayList<String?>()
    val requests = AtomicInteger()
}

/** A trigger of the auto sync, as :app reports it. */
class Triggers(override val connectionBack: MutableSharedFlow<Unit>) : SyncTriggers {
    override val cameToFront = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
}

/** The product each account logged last, in memory (DataStore in the app). */
class MemoryLastProducts : LastProductStore {
    val products = ConcurrentHashMap<String, ProductType>()

    override suspend fun read(userId: String): ProductType? = products[userId]

    override suspend fun write(userId: String, product: ProductType) {
        products[userId] = product
    }
}

/** An app with its dashboard open. */
class Opened(val app: AppModel, val dashboard: DashboardModel, val account: AccountServer) {
    val state get() = dashboard.state.value
}

/** One device with the dashboard's own fakes besides [Device]'s. */
class Home(val device: Device) {
    val server: FakeServer get() = device.server
    val triggers = Triggers(device.connectionBack)
    val lastProducts = MemoryLastProducts()

    /** `GET /me/dashboard`, `GET /days` and `GET /nudges` answer for [me] (to whoever has a session). */
    fun givenADashboard(
        me: Me = member(),
        today: Day = day(),
        progress: Progress = progress(),
        earlierDays: List<Day> = emptyList(),
        nudges: List<PublicUser> = emptyList(),
    ): AccountServer {
        val account = AccountServer(me).apply {
            this.today = today
            this.progress = progress
            this.earlierDays = earlierDays
            this.nudges = nudges
        }
        device.givenAnAccount(me)
        server.on("GET", "/me/dashboard") {
            account.dashboardRequests.incrementAndGet()
            if (!me.onboardingComplete) {
                problem(409, "plan_required")
            } else {
                json(buildJsonObject {
                    put("today", dayJson(account.today))
                    put("progress", progressJson(account.progress))
                })
            }
        }
        server.on("GET", "/days") { request ->
            account.daysAsked += request.query ?: ""
            json(buildJsonObject { put("days", JsonArray(account.earlierDays.map(::dayJson))) })
        }
        server.on("GET", "/nudges") {
            if (account.nudgesFail) {
                problem(503, "service_unavailable")
            } else {
                json(buildJsonObject {
                    putJsonArray("nudges") {
                        account.nudges.forEach { user ->
                            add(buildJsonObject {
                                putJsonObject("user") {
                                    put("userId", user.userId)
                                    put("displayName", user.displayName)
                                    put("avatar", user.avatar)
                                }
                            })
                        }
                    }
                })
            }
        }

        return account
    }

    /** Somebody is signed in (a refresh token on the device, renewed for [me]) and their dashboard answers. */
    fun givenSomebodyWithADashboard(
        me: Me = member(),
        today: Day = day(),
        progress: Progress = progress(),
        earlierDays: List<Day> = emptyList(),
        nudges: List<PublicUser> = emptyList(),
    ): AccountServer {
        device.givenSomebodyIsSignedIn(me)

        return givenADashboard(me, today, progress, earlierDays, nudges)
    }

    /**
     * `POST /logs/sync` accepts everything and keeps count like the server: a log adds its count to [account]'s today, a
     * deletion takes the log's count away again (nothing, when the log never arrived), and the dashboard answers with
     * the same day from then on. [gate]: each answer waits until it is opened. [onRequest]: called as a request arrives.
     */
    fun givenLogsAreAccepted(account: AccountServer, gate: Gate? = null, onRequest: () -> Unit = {}): SyncServer {
        val sync = SyncServer()
        val stored = ConcurrentHashMap<String, Int>()
        server.on("POST", "/logs/sync") { request ->
            onRequest()
            gate?.await()
            sync.requests.incrementAndGet()
            val items = request.json!!.jsonObject["items"] as JsonArray
            synchronized(stored) {
                var today = account.today
                for (element in items) {
                    val item = element.jsonObject
                    val id = (item["id"] as JsonPrimitive).content
                    val deleted = (item["deleted"] as? JsonPrimitive)?.content == "true"
                    val count = (item["count"] as? JsonPrimitive)?.content?.toInt() ?: 0
                    val change = if (deleted) -(stored[id] ?: 0) else count - (stored[id] ?: 0)
                    stored[id] = if (deleted) 0 else count
                    val total = today.count + change
                    today = today.copy(count = total, remaining = maxOf(0, today.limit - total))
                    sync.items += item
                    sync.authorizations += request.header("Authorization")
                }
                account.today = today
                json(buildJsonObject {
                    putJsonArray("results") {
                        items.forEach { item ->
                            add(buildJsonObject {
                                put("id", item.jsonObject["id"]!!)
                                put("status", "accepted")
                            })
                        }
                    }
                    put("days", buildJsonArray { add(dayJson(today)) })
                })
            }
        }

        return sync
    }

    /** `POST /logs/sync` refuses every item with [reason] and says nothing about a day. */
    fun givenLogsAreRefused(reason: String): SyncServer {
        val sync = SyncServer()
        server.on("POST", "/logs/sync") { request ->
            val items = request.json!!.jsonObject["items"] as JsonArray
            items.forEach { sync.items += it.jsonObject }
            json(buildJsonObject {
                putJsonArray("results") {
                    items.forEach { item ->
                        add(buildJsonObject {
                            put("id", item.jsonObject["id"]!!)
                            put("status", "rejected")
                            put("reason", reason)
                        })
                    }
                }
                putJsonArray("days") {}
            })
        }

        return sync
    }

    /** The logs cannot be sent: the connection breaks. */
    fun givenNoConnectionForLogs() {
        server.on("POST", "/logs/sync") { networkError() }
    }

    /**
     * Starts [app] (signed in, at [Route.Home]) and opens its dashboard, waiting until the first load has settled. The
     * same device can open the app again ("the next time the app is opened"): close the dashboard before.
     */
    suspend fun openApp(account: AccountServer, app: AppModel = device.app()): Opened {
        app.start().join()
        assertEquals(Route.Home, app.route.value)
        val dashboard = app.dashboard(device.scope, triggers, lastProducts)
        dashboard.start().join()

        return Opened(app, dashboard, account)
    }

    /** Somebody with a dashboard is signed in, and the app opens at it. */
    suspend fun open(
        me: Me = member(),
        today: Day = day(),
        progress: Progress = progress(),
        earlierDays: List<Day> = emptyList(),
        nudges: List<PublicUser> = emptyList(),
    ): Opened = openApp(givenSomebodyWithADashboard(me, today, progress, earlierDays, nudges))
}

/** A dashboard test: one device against a fake server, in real time (see [screensTest]). */
fun dashboardTest(block: suspend Home.() -> Unit) = screensTest { Home(this).block() }

/**
 * The words the UI would show for [text] in [language], from :app's strings.xml (the plural rule of English and
 * German: `one` for 1). A [DayAndMonth] argument is written as the UI must write it: "30 November", "30. November".
 */
fun words(text: Text?, language: String = "en"): String? {
    if (text == null) return null
    val xml = AndroidStrings.of(language)

    fun argument(value: Any): Any = when (value) {
        is Text -> words(value, language)!!
        is DayAndMonth -> LocalDate.parse(value.date).format(
            if (language == "de") DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN) else DateTimeFormatter.ofPattern("d MMMM", Locale.UK),
        )
        else -> value
    }

    return when (text) {
        is Text.Str -> {
            val pattern = xml.strings[text.key.resName] ?: error("No string ${text.key.resName} in $language")
            if (text.args.isEmpty()) pattern else String.format(Locale.ROOT, pattern, *text.args.map(::argument).toTypedArray())
        }
        is Text.Plural -> {
            val items = xml.plurals[text.key.resName] ?: error("No plurals ${text.key.resName} in $language")
            String.format(Locale.ROOT, items[if (text.count == 1) "one" else "other"]!!, text.count)
        }
    }
}
