package org.smokedetector.screens.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.buildJsonObject
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.smokedetector.core.Services
import org.smokedetector.core.logging.Day
import org.smokedetector.core.logging.InMemoryLogbookStore
import org.smokedetector.core.logging.Log
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.Logbook
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.logging.Rejected
import org.smokedetector.core.logging.SyncOutcome
import org.smokedetector.core.logging.createLogbook
import org.smokedetector.core.session.Session
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.AccountDeviceData
import org.smokedetector.screens.AppModel
import org.smokedetector.screens.DeviceMemory
import org.smokedetector.screens.LastAccountStore
import org.smokedetector.screens.LastProductStore
import org.smokedetector.screens.Logbooks
import org.smokedetector.screens.Me
import org.smokedetector.screens.Progress
import org.smokedetector.screens.Route
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

// The second audit of the dashboard and the app model (2026-12-10): fakes that hold a call until the test releases it,
// or make it fail, so that the tests decide the order of events instead of sleeping.

/**
 * A logbook that does what [delegate] does, except where the test says otherwise: [removeFails] calls of `remove`
 * throw; after a `remove` every `pending` throws while [failPendingAfterRemove] is set; a `log` waits for [holdLog]
 * (after noting [logStarted]: [holdNextLog] sets both anew); [cleared] completes at the first `clear`.
 */
class ControlledLogbook(private val delegate: Logbook) : Logbook {
    @Volatile var removeFails = 0
    @Volatile var failPendingAfterRemove = false
    @Volatile private var removed = false
    @Volatile var holdLog: CompletableDeferred<Unit>? = null
    @Volatile var logStarted = CompletableDeferred<Unit>()
    val cleared = CompletableDeferred<Unit>()

    /** From now on a `log` waits until the returned deferred is completed; [logStarted] says when one does. */
    fun holdNextLog(): CompletableDeferred<Unit> {
        logStarted = CompletableDeferred()
        return CompletableDeferred<Unit>().also { holdLog = it }
    }

    override suspend fun log(input: LogInput): Log {
        logStarted.complete(Unit)
        holdLog?.await()
        return delegate.log(input)
    }

    override suspend fun correct(id: String, productType: ProductType, count: Int, smokedAt: Instant): Log =
        delegate.correct(id, productType, count, smokedAt)

    override suspend fun remove(id: String) {
        if (removeFails > 0) { removeFails--; throw StorageBroken("remove") }
        delegate.remove(id)
        removed = true
    }

    override suspend fun pending(): Int {
        if (failPendingAfterRemove && removed) throw StorageBroken("pending")
        return delegate.pending()
    }

    override suspend fun sync(): SyncOutcome = delegate.sync()

    override suspend fun rejections(): List<Rejected> = delegate.rejections()

    override suspend fun dismissRejection(id: String) = delegate.dismissRejection(id)

    override suspend fun clear() {
        delegate.clear()
        cleared.complete(Unit)
    }

    /** What really waits in the logbook, past every rule of this fake. */
    suspend fun reallyPending(): Int = delegate.pending()
}

/** The logbook of each user as a [ControlledLogbook] over a store in memory, on that user's API. */
class ControlledLogbooks(private val services: () -> Services) : Logbooks {
    private val logbooks = ConcurrentHashMap<String, ControlledLogbook>()

    fun of(userId: String): ControlledLogbook =
        logbooks.computeIfAbsent(userId) { ControlledLogbook(createLogbook(services().apiFor(it), InMemoryLogbookStore())) }

    override suspend fun logbookFor(userId: String): Logbook = of(userId)
}

/** The product logged last per account, whose writes can be held ([holdWrites], noting [writeStarted]). */
class HeldLastProducts : LastProductStore {
    val products = ConcurrentHashMap<String, ProductType>()
    @Volatile var holdWrites: CompletableDeferred<Unit>? = null
    val writeStarted = CompletableDeferred<Unit>()

    override suspend fun read(userId: String): ProductType? = products[userId]

    override suspend fun write(userId: String, product: ProductType) {
        writeStarted.complete(Unit)
        holdWrites?.await()
        products[userId] = product
    }
}

/** What the app keeps per account, as the app's implementation does: forgetting it forgets the product logged last. */
class ForgettingAccountData(private val products: HeldLastProducts) : AccountDeviceData {
    val forgotten = CompletableDeferred<String>()

    override suspend fun forget(userId: String) {
        products.products.remove(userId)
        forgotten.complete(userId)
    }
}

/** The account last signed in, whose reads can be held ([holdReads], noting [readStarted]). */
class HeldLastAccount(@Volatile var userId: String? = null) : LastAccountStore {
    @Volatile var holdReads: CompletableDeferred<Unit>? = null
    val readStarted = CompletableDeferred<Unit>()

    override suspend fun read(): String? {
        readStarted.complete(Unit)
        holdReads?.await()
        return userId
    }

    override suspend fun write(userId: String) {
        this.userId = userId
    }

    override suspend fun clear() {
        userId = null
    }
}

/** A scope whose uncaught exceptions are noted in [errors] instead of going to the thread: "nothing escapes". */
class Escapes {
    val errors = CopyOnWriteArrayList<Throwable>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> errors += error })
}

/** `Dashboard` as the server writes it. */
fun dashboardAnswer(today: Day, progress: Progress): MockResponse = json(
    buildJsonObject {
        put("today", dayJson(today))
        put("progress", progressJson(progress))
    },
)

/** An app model on this device's services with other device storage than [Device.memory]. */
fun Home.appWith(
    logbooks: Logbooks = device.logbooks,
    lastAccount: LastAccountStore = device.lastAccount,
    accountData: AccountDeviceData = device.accountData,
): AppModel = AppModel(device.services, DeviceMemory(lastAccount, logbooks, accountData), device.scope, device.connectionBack)

/** Like [Home.openApp], with the product store and the scope of the dashboard given. */
suspend fun Home.openWith(
    account: AccountServer,
    app: AppModel,
    lastProduct: LastProductStore = lastProducts,
    scope: CoroutineScope = device.scope,
): Opened {
    app.start().join()
    assertEquals(Route.Home, app.route.value)
    val dashboard = app.dashboard(scope, triggers, lastProduct)
    dashboard.start().join()

    return Opened(app, dashboard, account)
}

/**
 * The session of the app, which notes when it is asked while [AppModel]'s lock is held by the asking thread (the lock
 * order the audit found: the session calls the app's listener under its own lock, so the app must never ask the session
 * under its own).
 *
 * How it sees the lock without a hook: before each `status()`, `userId()` or `generation()` it lets another thread call
 * `planSaved` with an account that is not loaded (which takes the lock, asks, and returns without changing anything).
 * If that thread cannot get the lock within [patience] ms while the asking thread waits for it, the asking thread holds
 * the lock: a violation, noted with the name of the call.
 */
class ProbingSession(private val delegate: Session, private val patience: Long = 2_000) : Session by delegate {
    lateinit var app: AppModel
    val violations = CopyOnWriteArrayList<String>()
    private val probing = ThreadLocal.withInitial { false }
    private val stranger: Me = member()

    private fun probe(call: String) {
        if (probing.get() || !::app.isInitialized) return
        val other = thread(isDaemon = true, name = "lock probe") {
            probing.set(true)
            app.planSaved(stranger)
        }
        other.join(patience)
        if (other.isAlive) violations += "$call() asked while AppModel's lock was held"
    }

    override fun status(): SessionStatus = probe("status").let { delegate.status() }

    override fun userId(): String? = probe("userId").let { delegate.userId() }

    override fun generation(): Long = probe("generation").let { delegate.generation() }
}
