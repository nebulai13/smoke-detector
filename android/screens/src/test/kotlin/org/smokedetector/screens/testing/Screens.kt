package org.smokedetector.screens.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import org.smokedetector.core.Services
import org.smokedetector.core.createServices
import org.smokedetector.core.logging.InMemoryLogbookStore
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.createLogbook
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.CurrentPlan
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.GoalMode
import org.smokedetector.screens.Language
import org.smokedetector.screens.LastAccountStore
import org.smokedetector.screens.Logbooks
import org.smokedetector.screens.Me
import org.smokedetector.screens.PluralKey
import org.smokedetector.screens.StringKey
import org.smokedetector.screens.TaperSpeed
import org.smokedetector.screens.Text
import org.smokedetector.core.logging.ProductType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

// What the screen tests share (the web's `src/test/app.tsx`): one "device" with its storage, the services of the
// core against the fake server, and the models on a scope of their own.
//
// The models run on real dispatchers (Dispatchers.Default) and the tests wait in real time (`realTime`, `eventually`,
// or the Job an action returns), as the core's server tests do: runTest's virtual clock would fire the time limits of
// the requests at once, and `advanceUntilIdle()` would not run the work of a background scope.

/** An account that has not done the onboarding. Every call makes a user of its own. */
fun newcomer(
    id: String = UUID.randomUUID().toString(),
    displayName: String = "Kim",
    locale: Language = Language.En,
): Me = Me(
    id = id,
    email = "kim@example.org",
    displayName = displayName,
    avatar = "avatar-01",
    locale = locale,
    timeZone = "Europe/Vienna",
    onboardingComplete = false,
)

/** An account with a plan. */
fun member(id: String = UUID.randomUUID().toString(), displayName: String = "Kim", locale: Language = Language.En): Me =
    newcomer(id, displayName, locale).copy(
        onboardingComplete = true,
        plan = CurrentPlan(
            goalMode = GoalMode.Reduce,
            target = 4,
            taperSpeed = TaperSpeed.Normal,
            defaultProduct = ProductType.Cigarette,
            startDate = "2026-11-20",
            baseline = 7.4,
            dailyLimit = 5,
        ),
    )

/** `Me` as the server writes it (by hand, so that the tests check the decoding too). */
fun meJson(me: Me): JsonObject = buildJsonObject {
    put("id", me.id)
    put("email", me.email)
    put("displayName", me.displayName)
    put("avatar", me.avatar)
    put("locale", if (me.locale == Language.De) "de" else "en")
    put("timeZone", me.timeZone)
    put("onboardingComplete", me.onboardingComplete)
    val plan = me.plan
    if (plan != null) {
        putJsonObject("plan") {
            put("goalMode", if (plan.goalMode == GoalMode.Quit) "quit" else "reduce")
            put("target", plan.target)
            put("taperSpeed", plan.taperSpeed.name.lowercase())
            put("defaultProduct", "cigarette")
            put("startDate", plan.startDate)
            put("baseline", plan.baseline)
            put("dailyLimit", plan.dailyLimit)
        }
    }
}

/** The account last signed in, in memory. Notes every value it ever held. */
class MemoryLastAccount(initial: String? = null) : LastAccountStore {
    @Volatile var userId: String? = initial
    val written = CopyOnWriteArrayList<String>()

    /**
     * When set, a write waits until it is completed (after noting [writeStarted]): to make a logout or a refused renewal
     * happen while the account id is being written.
     */
    @Volatile var holdWrites: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    val writeStarted = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** The number of calls of [clear] that throw [StorageBroken] (the storage of the device fails). */
    @Volatile var clearFails = 0

    override suspend fun read(): String? = userId

    override suspend fun write(userId: String) {
        writeStarted.complete(Unit)
        holdWrites?.await()
        written += userId
        this.userId = userId
    }

    override suspend fun clear() {
        if (clearFails > 0) { clearFails--; throw StorageBroken("clear the last account") }
        userId = null
    }
}

/** What the device keeps per account besides the logbook: here only whom it was told to forget. */
class RecordingAccountData : AccountDeviceData {
    val forgotten = CopyOnWriteArrayList<String>()

    override suspend fun forget(userId: String) {
        forgotten += userId
    }
}

/** The logbook of each user, over a store in memory per user (Room in the app), on that user's API. */
class MemoryLogbooks(private val services: () -> Services) : Logbooks {
    private val logbooks = ConcurrentHashMap<String, Logbook>()

    override suspend fun logbookFor(userId: String): Logbook =
        logbooks.computeIfAbsent(userId) { createLogbook(services().apiFor(it), InMemoryLogbookStore()) }

    suspend fun pendingOf(userId: String): Int = logbookFor(userId).pending()
}

/** One device with the app on it, against [server]. */
class Device(val server: FakeServer) {
    val tokens = MemoryTokenStore()
    val flags = MemoryDeviceFlags()
    val lastAccount = MemoryLastAccount()
    val accountData = RecordingAccountData()
    val services: Services by lazy { createServices(server.base, tokens, flags, timeoutMs = 5_000) }
    val logbooks = MemoryLogbooks { services }
    val memory = DeviceMemory(lastAccount, logbooks, accountData)

    /** The scope of the models; cancelled at the end of the test. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** "The connection is back", as :app reports it. */
    val connectionBack = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    fun app(connection: Flow<Unit> = connectionBack): AppModel = AppModel(services, memory, scope, connection)

    /** Nobody is signed in: no refresh token on the device (the start then asks the server nothing). */
    fun givenNobodyIsSignedIn() {
        tokens.token = null
    }

    /**
     * Somebody is signed in: a refresh token is stored, the server renews it for [me], and the account answers.
     */
    fun givenSomebodyIsSignedIn(me: Me = member()): Me {
        tokens.token = "refresh-1"
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(me.id), "refresh-2") }
        givenAnAccount(me)

        return me
    }

    /** `GET /me` answers [me] (to whoever has a session). Nothing else answers: the dashboard is not in this slice. */
    fun givenAnAccount(me: Me = member()): Me {
        server.on("GET", "/me") { json(meJson(me)) }

        return me
    }

    /** The start finds no connection. */
    fun givenNoConnection() {
        tokens.token = "refresh-1"
        server.on("POST", "/auth/refresh") { networkError() }
    }
}

/** A test with one device against a fake server, in real time; the models' scope is cancelled and the server closed. */
fun screensTest(block: suspend Device.() -> Unit) {
    FakeServer().use { server ->
        val device = Device(server)
        try {
            realTime { device.block() }
        } finally {
            device.scope.cancel()
        }
    }
}

/** A 422 `validation_failed` with these field errors (the web tests' `invalid`). */
fun invalid(vararg errors: Pair<String, String>): MockResponse = problem(
    422,
    "validation_failed",
    mapOf(
        "errors" to kotlinx.serialization.json.JsonArray(
            errors.map { (field, code) ->
                buildJsonObject {
                    put("field", field)
                    put("code", code)
                    put("message", "The server says: $code")
                }
            },
        ),
    ),
)

/** A problem with a `detail` for developers. */
fun problemWithDetail(status: Int, type: String, detail: String): MockResponse =
    problem(status, type, mapOf("detail" to JsonPrimitive(detail)))

/** A problem with a `Retry-After` header. */
fun problemRetryAfter(status: Int, type: String, seconds: String): MockResponse =
    problem(status, type, headers = mapOf("Retry-After" to seconds))

fun text(key: StringKey, vararg args: Any): Text = Text.Str(key, args.toList())

fun plural(key: PluralKey, count: Int): Text = Text.Plural(key, count)

/** Every request of [method] [path] (relative to the API root) the server got. */
fun FakeServer.requests(method: String, path: String): List<Received> =
    received.filter { it.method == method && it.path == FakeServer.API_ROOT + path }
