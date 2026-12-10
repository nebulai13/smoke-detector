package org.smokedetector.core.logging

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.api.Api
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.createApi
import org.smokedetector.core.session.LogInRequest
import org.smokedetector.core.session.createSession
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.Gate
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.Received
import org.smokedetector.core.testing.eventually
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.hang
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.networkError
import org.smokedetector.core.testing.parse
import org.smokedetector.core.testing.problem
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.sessionAnswer
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Offline-first logging (HLD §5.1, §6.1; FR-LOG-01 to -03, -07, NFR-03), ported from
// web/src/core/logging/logbook.test.ts, one test for each test there and in the same order: a log is stored on the
// device first and sent when there is a connection. Nothing the user logged is lost, and nothing is sent twice in a
// way that could count twice.
//
// IndexedDB becomes the LogbookStore (InMemoryLogbookStore here, Room in the app later). "The app starts again" is a
// new logbook over the same store; "two tabs" are two logbooks over the same store (the app in front and a background
// worker).

private const val NOW = "2026-11-17T12:00:00Z"
private const val DAY = """{"date":"2026-11-17","count":1,"limit":9,"remaining":8,"checkedIn":false,"status":"provisional"}"""
private val DAY_MODEL = Day("2026-11-17", count = 1, limit = 9, remaining = 8, checkedIn = false, status = DayStatus.Provisional)

private fun id(number: Int) = "00000000-0000-4000-8000-${number.toString().padStart(12, '0')}"

/** The items of one `POST /logs/sync`, as JSON objects. */
private fun itemsOf(request: Received): List<JsonObject> = request.json!!.jsonObject["items"]!!.jsonArray.map { it.jsonObject }

private fun JsonObject.id(): String = this["id"]!!.jsonPrimitive.content

private fun JsonObject.isDeletion(): Boolean = this["deleted"]?.jsonPrimitive?.booleanOrNull == true

/** The answer of a server that accepts every item. */
private fun acceptAll(items: List<JsonObject>, days: String = "[$DAY]"): MockResponse =
    json("""{"results":${JsonArray(items.map { item -> parse("""{"id":"${item.id()}","status":"accepted"}""") })},"days":$days}""")

/** A log item as the contract writes it. */
private fun item(number: Int, smokedAt: String, productType: String, count: Int): JsonElement = buildJsonObject {
    put("id", id(number))
    put("smokedAt", smokedAt)
    put("productType", productType)
    put("count", count)
}

private fun deletion(number: Int): JsonElement = buildJsonObject {
    put("id", id(number))
    put("deleted", true)
}

private fun instant(text: String): Instant = Instant.parse(text)

class LogbookTest {
    private val server = FakeServer()

    /** The batches the server got, each as the list of its items. */
    private val batches = CopyOnWriteArrayList<List<JsonElement>>()

    @AfterEach
    fun closeServer() = server.close()

    private inner class Given(val logbook: Logbook, val store: LogbookStore, val api: Api) {
        @Volatile
        var now: Instant = instant(NOW)

        fun travelTo(instant: String) {
            now = instant(instant)
        }
    }

    /** Anna's API, signed in. */
    private suspend fun signedInApi(timeoutMs: Long? = null): Api {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = createSession(server.base, MemoryTokenStore(), MemoryDeviceFlags())
        session.logIn(LogInRequest("anna@example.org", "pw"))

        return if (timeoutMs == null) createApi(server.base, session) else createApi(server.base, session, timeoutMs = timeoutMs)
    }

    /**
     * A logbook on an empty store, whose ids are "…0001", "…0002", … and whose clock stands still. [answer] answers
     * each `POST /logs/sync` (default: everything accepted).
     */
    private suspend fun givenALogbook(answer: ((List<JsonObject>) -> MockResponse)? = null): Given {
        server.on("POST", "/logs/sync") { request ->
            val items = itemsOf(request)
            batches += items
            answer?.invoke(items) ?: acceptAll(items)
        }
        val api = signedInApi()
        val store = InMemoryLogbookStore()
        val nextId = AtomicInteger()
        lateinit var given: Given
        val logbook = createLogbook(api, store, now = { given.now }, newId = { id(nextId.incrementAndGet()) })
        given = Given(logbook, store, api)

        return given
    }

    private fun synced(accepted: Int, rejected: List<Rejected> = emptyList(), days: List<Day> = listOf(DAY_MODEL)) =
        SyncOutcome(SyncStatus.Synced, accepted, rejected, days)

    @Test
    fun `FR-LOG-02 a log is stored on the device at once, with an id of its own and the time of now`() = realTime {
        val logbook = givenALogbook().logbook

        val logged = logbook.log(LogInput(ProductType.Rolled))

        assertEquals(Log(id(1), instant(NOW), ProductType.Rolled, 1), logged)
        assertEquals(1, logbook.pending())
        // Nothing was sent yet: logging never waits for the network.
        assertEquals(emptyList<Any>(), batches)
    }

    @Test
    fun `FR-LOG-03 a log can be back-dated and can count several sessions`() = realTime {
        val logbook = givenALogbook().logbook

        val logged = logbook.log(LogInput(ProductType.Shisha, count = 3, smokedAt = instant("2026-11-16T21:30:15.250Z")))

        // A fraction of a second is dropped.
        assertEquals(Log(id(1), instant("2026-11-16T21:30:15Z"), ProductType.Shisha, 3), logged)
    }

    @Test
    fun `NFR-03 a sync sends what is pending, oldest first, and forgets what the server accepted`() = realTime {
        val given = givenALogbook()
        val logbook = given.logbook
        logbook.log(LogInput(ProductType.Cigarette))
        given.travelTo("2026-11-17T12:05:00Z")
        logbook.log(LogInput(ProductType.Vape, count = 2))

        val outcome = logbook.sync()

        assertEquals(
            listOf(listOf(item(1, "2026-11-17T12:00:00Z", "cigarette", 1), item(2, "2026-11-17T12:05:00Z", "vape", 2))),
            batches,
        )
        assertEquals(synced(accepted = 2), outcome)
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `NFR-03 with nothing pending a sync sends nothing`() = realTime {
        val logbook = givenALogbook().logbook

        assertEquals(synced(accepted = 0, days = emptyList()), logbook.sync())
        assertEquals(emptyList<Any>(), batches)
    }

    @Test
    fun `NFR-03 without a connection everything stays pending and is sent by the next sync, unchanged`() = realTime {
        val online = java.util.concurrent.atomic.AtomicBoolean(false)
        val logbook = givenALogbook { items -> if (online.get()) acceptAll(items) else networkError() }.logbook
        logbook.log(LogInput(ProductType.Cigarette))

        val offline = logbook.sync()
        online.set(true)
        val later = logbook.sync()

        assertEquals(SyncOutcome(SyncStatus.Offline, 0, emptyList(), emptyList()), offline)
        assertEquals(SyncStatus.Synced, later.status)
        assertEquals(1, later.accepted)
        // The same item with the same id both times: the server stores it once.
        assertEquals(batches[0], batches[1])
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `NFR-03 what is pending survives a restart of the app`() = realTime {
        val given = givenALogbook()
        given.logbook.log(LogInput(ProductType.Cigarette))

        // The app starts again: a new logbook (and a new session) over what the device kept.
        val again = createLogbook(signedInApi(), given.store, now = { instant(NOW) }, newId = { id(99) })

        assertEquals(1, again.pending())
        again.sync()
        assertEquals(listOf(listOf(item(1, "2026-11-17T12:00:00Z", "cigarette", 1))), batches)
    }

    @Test
    fun `FR-LOG-07 a log the server refuses leaves the outbox and is kept with its reason for the user to see`() = realTime {
        val logbook = givenALogbook { items ->
            val results = items.map { item ->
                if (item.id() == id(1)) {
                    """{"id":"${item.id()}","status":"rejected","reason":"day_finalized"}"""
                } else {
                    """{"id":"${item.id()}","status":"accepted"}"""
                }
            }
            json("""{"results":[${results.joinToString(",")}],"days":[$DAY]}""")
        }.logbook
        val refused = logbook.log(LogInput(ProductType.Pipe, count = 2, smokedAt = instant("2026-11-10T10:00:00Z")))
        logbook.log(LogInput(ProductType.Cigarette))

        val outcome = logbook.sync()

        assertEquals(synced(accepted = 1, rejected = listOf(RejectedLog(refused, RejectReason.DayFinalized))), outcome)
        // It will be refused every time: sending it again would be pointless.
        assertEquals(0, logbook.pending())
        assertEquals(listOf<Rejected>(RejectedLog(refused, RejectReason.DayFinalized)), logbook.rejections())

        logbook.dismissRejection(id(1))

        assertEquals(emptyList<Rejected>(), logbook.rejections())
    }

    @Test
    fun `FR-LOG-03 a log that was sent is deleted by sending its id as deleted`() = realTime {
        val logbook = givenALogbook().logbook
        logbook.log(LogInput(ProductType.Cigarette))
        logbook.sync()

        logbook.remove(id(1))
        logbook.sync()

        assertEquals(listOf(deletion(1)), batches[1])
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `FR-LOG-03 a log that was never sent is simply taken out of the outbox`() = realTime {
        val logbook = givenALogbook().logbook
        logbook.log(LogInput(ProductType.Cigarette))
        logbook.log(LogInput(ProductType.Vape))

        logbook.remove(id(1))
        logbook.sync()

        assertEquals(listOf(listOf(item(2, "2026-11-17T12:00:00Z", "vape", 1))), batches)
    }

    @Test
    fun `FR-LOG-03 a correction of a log replaces what is pending for its id, or is sent as a new item for it`() = realTime {
        val logbook = givenALogbook().logbook
        logbook.log(LogInput(ProductType.Cigarette))

        // Not sent yet: the pending item itself is corrected.
        logbook.correct(id(1), ProductType.Cigar, 2, instant("2026-11-17T11:00:00Z"))
        logbook.sync()
        // Sent already: the correction goes out as an item with the same id.
        logbook.correct(id(1), ProductType.Cigar, 3, instant("2026-11-17T11:00:00Z"))
        logbook.sync()

        assertEquals(
            listOf(listOf(item(1, "2026-11-17T11:00:00Z", "cigar", 2)), listOf(item(1, "2026-11-17T11:00:00Z", "cigar", 3))),
            batches,
        )
    }

    @Test
    fun `FR-LOG-02 more than 200 pending items go out in batches of 200, in order`() = realTime {
        val logbook = givenALogbook().logbook
        repeat(205) { logbook.log(LogInput(ProductType.Cigarette)) }

        val outcome = logbook.sync()

        assertEquals(listOf(200, 5), batches.map { it.size })
        assertEquals(id(1), (batches[0][0] as JsonObject).id())
        assertEquals(id(205), (batches[1][4] as JsonObject).id())
        assertEquals(SyncStatus.Synced, outcome.status)
        assertEquals(205, outcome.accepted)
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `NFR-03 two syncs at the same moment are one, nothing is sent twice`() = realTime {
        val logbook = givenALogbook { items ->
            Thread.sleep(100)
            acceptAll(items)
        }.logbook
        logbook.log(LogInput(ProductType.Cigarette))

        val first = async { logbook.sync() }
        val second = async { logbook.sync() }

        assertEquals(first.await(), second.await())
        assertEquals(1, batches.size)
    }

    @Test
    fun `NFR-03 a log made while a sync is on its way stays pending for the next one`() = realTime {
        lateinit var inFlight: Logbook
        val tapped = java.util.concurrent.atomic.AtomicBoolean(false)
        val given = givenALogbook { items ->
            // The user taps "+1" again while the request is in the air.
            if (tapped.compareAndSet(false, true)) runBlocking { inFlight.log(LogInput(ProductType.Vape)) }
            acceptAll(items)
        }
        inFlight = given.logbook
        given.logbook.log(LogInput(ProductType.Cigarette))

        given.logbook.sync()

        assertEquals(listOf(listOf(item(1, "2026-11-17T12:00:00Z", "cigarette", 1))), batches)
        assertEquals(1, given.logbook.pending())
    }

    @Test
    fun `NFR-03 a failure of the server keeps everything pending and is passed on`() = realTime {
        val logbook = givenALogbook { problem(503, "service_unavailable") }.logbook
        logbook.log(LogInput(ProductType.Cigarette))

        val failure = failure<ApiProblem> { logbook.sync() }

        assertEquals(503, failure.status)
        assertEquals(1, logbook.pending())
    }

    @Test
    fun `FR-ACC-08 clearing the logbook leaves nothing of the user on the device`() = realTime {
        val logbook = givenALogbook { items ->
            json("""{"results":[${items.joinToString(",") { """{"id":"${it.id()}","status":"rejected","reason":"in_future"}""" }}],"days":[]}""")
        }.logbook
        logbook.log(LogInput(ProductType.Cigarette))
        logbook.sync()
        logbook.log(LogInput(ProductType.Cigarette))

        logbook.clear()

        assertEquals(0, logbook.pending())
        assertEquals(emptyList<Rejected>(), logbook.rejections())
    }

    @Test
    fun `NFR-03 what the server answered before the connection broke is not thrown away`() = realTime {
        val requests = AtomicInteger()
        val logbook = givenALogbook { items -> if (requests.incrementAndGet() == 1) acceptAll(items) else networkError() }.logbook
        repeat(205) { logbook.log(LogInput(ProductType.Cigarette)) }

        val outcome = logbook.sync()

        assertEquals(SyncOutcome(SyncStatus.Offline, 200, emptyList(), listOf(DAY_MODEL)), outcome)
        assertEquals(5, logbook.pending())
    }

    @Test
    fun `NFR-03 an answer that is not what the contract says keeps everything pending`() = realTime {
        val logbook = givenALogbook { json("{}") }.logbook
        logbook.log(LogInput(ProductType.Cigarette))

        val failure = failure<ApiProblem> { logbook.sync() }

        assertEquals("unexpected_response", failure.type)
        assertEquals(1, logbook.pending())
    }

    @Test
    fun `NFR-03 a log the server could never take is refused when it is made, not when it blocks the outbox`() = realTime {
        val logbook = givenALogbook().logbook

        // Adapted: the web test also tries an invalid date (NaN) and a count of 1.5; an Instant and an Int cannot hold
        // them. The year 0 is added: the API takes the years 0001 to 9999 only.
        for (smokedAt in listOf(instant("+10000-01-01T00:00:00Z"), instant("-0001-01-01T00:00:00Z"), instant("0000-12-31T23:59:59Z"))) {
            failure<IllegalArgumentException> { logbook.log(LogInput(ProductType.Cigarette, smokedAt = smokedAt)) }
        }
        for (count in listOf(0, 51, -1)) {
            failure<IllegalArgumentException> { logbook.log(LogInput(ProductType.Cigarette, count = count)) }
        }
        failure<IllegalArgumentException> { logbook.correct(id(77), ProductType.Cigarette, 51, instant(NOW)) }

        assertEquals(0, logbook.pending())
    }

    @Test
    fun `FR-LOG-03 a log that is deleted while it is being sent does not stay on the server`() = realTime {
        // A server that applies what it gets, in the order it gets it. A deleted log stays deleted.
        val stored = ConcurrentHashMap<String, String>()
        val apply = { items: List<JsonObject> ->
            for (item in items) {
                if (item.isDeletion()) {
                    if (stored.containsKey(item.id())) stored[item.id()] = "deleted"
                } else if (stored[item.id()] != "deleted") {
                    stored[item.id()] = "live"
                }
            }
            acceptAll(items)
        }

        for (removeFirst in listOf(false, true)) {
            stored.clear()
            val logbook = givenALogbook(apply).logbook
            val log = logbook.log(LogInput(ProductType.Cigarette))

            // The user deletes the log at the very moment the outbox goes out.
            coroutineScope {
                if (removeFirst) {
                    launch(start = CoroutineStart.UNDISPATCHED) { logbook.remove(log.id) }
                    launch(start = CoroutineStart.UNDISPATCHED) { logbook.sync() }
                } else {
                    launch(start = CoroutineStart.UNDISPATCHED) { logbook.sync() }
                    launch(start = CoroutineStart.UNDISPATCHED) { logbook.remove(log.id) }
                }
            }
            logbook.sync()

            assertNotEquals("live", stored[log.id], if (removeFirst) "removed first" else "sync first")
            assertEquals(0, logbook.pending())
        }
    }

    @Test
    fun `NFR-03 two logbooks over one store take turns, so an old item cannot overtake its correction`() = realTime {
        // Adapted from "two tabs take turns": on Android the two are the app in front and a background worker, each
        // with its own logbook over the same store of the same user.
        val counts = ConcurrentHashMap<String, Int>()
        val requests = AtomicInteger()
        val slow = Gate()
        val first = givenALogbook { items ->
            if (requests.incrementAndGet() == 1) {
                // The request of the first logbook hangs in the network.
                slow.await()
            }
            for (item in items) counts[item.id()] = item["count"]?.jsonPrimitive?.intOrNull ?: 0
            acceptAll(items)
        }
        val inFront = createLogbook(signedInApi(), first.store, now = { instant(NOW) }, newId = { id(1) })
        val worker = createLogbook(signedInApi(), first.store, now = { instant(NOW) }, newId = { id(2) })
        inFront.log(LogInput(ProductType.Cigarette, count = 1))

        val sendingOld = async(Dispatchers.Default) { inFront.sync() }
        eventually { requests.get() == 1 }
        worker.correct(id(1), ProductType.Cigarette, 3, instant(NOW))
        val sendingNew = async(Dispatchers.Default) { worker.sync() }
        delay(300)
        // The second waits for the first instead of sending past it.
        assertEquals(1, requests.get())
        slow.open()
        sendingOld.await()
        sendingNew.await()

        assertEquals(2, requests.get())
        assertEquals(3, counts[id(1)])
        assertEquals(0, worker.pending())
    }

    @Test
    fun `FR-ACC-08 every user has a logbook of their own on the device`() = realTime {
        val anna = "00000000-0000-7000-8000-000000000001"
        val bob = "00000000-0000-7000-8000-000000000002"
        val ofAnna = givenALogbook().logbook
        val api = signedInApi()
        val annas = createLogbook(api, InMemoryLogbookStore(), now = { instant(NOW) }, newId = { id(1) })
        val bobs = createLogbook(api, InMemoryLogbookStore(), now = { instant(NOW) }, newId = { id(2) })

        annas.log(LogInput(ProductType.Cigarette))

        // What Anna has not sent yet is not Bob's to send, also on a shared phone.
        assertNotEquals(logbookStoreName(anna), logbookStoreName(bob))
        assertTrue(logbookStoreName(anna).contains(anna))
        assertEquals(0, bobs.pending())
        bobs.sync()
        assertEquals(emptyList<Any>(), batches)
        assertEquals(1, annas.pending())
        assertEquals(0, ofAnna.pending())
    }

    @Test
    fun `FR-LOG-03 a log this device only corrected is known to the server, so deleting it sends the deletion`() = realTime {
        val logbook = givenALogbook().logbook
        // A log from another device, shown from the server and corrected here.
        logbook.correct(id(77), ProductType.Cigarette, 2, instant(NOW))

        logbook.remove(id(77))
        logbook.sync()

        assertEquals(listOf(listOf(deletion(77))), batches)
    }

    @Test
    fun `FR-LOG-03 deleting the same log twice still sends the deletion`() = realTime {
        val logbook = givenALogbook().logbook

        // A double tap on "delete" for a log the server has.
        logbook.remove(id(77))
        logbook.remove(id(77))
        logbook.sync()

        assertEquals(listOf(listOf(deletion(77))), batches)
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `NFR-03 a sync whose request hangs gives up as offline and does not block the next sync`() = realTime {
        val hanging = java.util.concurrent.atomic.AtomicBoolean(true)
        val api = signedInApi(timeoutMs = 300)
        val sent = CopyOnWriteArrayList<List<JsonObject>>()
        server.on("POST", "/logs/sync") { request ->
            val items = itemsOf(request)
            if (hanging.get()) {
                hang()
            } else {
                sent += items
                acceptAll(items)
            }
        }
        val logbook = createLogbook(api, InMemoryLogbookStore(), now = { instant(NOW) }, newId = { id(1) })
        logbook.log(LogInput(ProductType.Cigarette))

        val stalled = logbook.sync()
        hanging.set(false)
        val later = logbook.sync()

        assertEquals(SyncOutcome(SyncStatus.Offline, 0, emptyList(), emptyList()), stalled)
        assertEquals(SyncStatus.Synced, later.status)
        assertEquals(1, later.accepted)
        assertEquals(1, sent.size)
    }

    // New on Android: the ids are UUIDv7 (the web app uses crypto.randomUUID, a v4).
    @Test
    fun `FR-LOG-02 ids are UUIDv7 made on the device`() = realTime {
        val before = System.currentTimeMillis()
        val ids = List(1000) { newLogId() }
        val after = System.currentTimeMillis()
        val byDefault = createLogbook(signedInApi(), InMemoryLogbookStore()).log(LogInput(ProductType.Cigarette))

        val uuidV7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        for (made in ids + byDefault.id) {
            assertTrue(uuidV7.matches(made), "$made is no UUIDv7")
        }
        assertEquals(ids.size, ids.toSet().size)
        for (made in ids) {
            // The first 48 bits are the time it was made, in milliseconds.
            val millis = made.replace("-", "").substring(0, 12).toLong(16)
            assertTrue(millis in before..after, "$made was not made between $before and $after")
        }
    }

    // Not in the web tests: found by the audit of the iOS port of the same core.

    @Test
    fun `FR-ACC-08 a sync after clear starts a run of its own instead of joining the one of before`() = realTime {
        // Logout while a sync is in the air, then a new login and a new log: the next sync must send that log.
        val firstAsked = Gate()
        val release = Gate()
        val requests = AtomicInteger()
        val given = givenALogbook { items ->
            if (requests.incrementAndGet() == 1) {
                firstAsked.open()
                release.await()
            }
            acceptAll(items)
        }
        val logbook = given.logbook
        logbook.log(LogInput(ProductType.Cigarette))
        val stale = async(Dispatchers.Default) { logbook.sync() }
        kotlinx.coroutines.withContext(Dispatchers.IO) { firstAsked.await() }

        logbook.clear()
        val fresh = logbook.log(LogInput(ProductType.Vape))
        val next = async(Dispatchers.Default) { logbook.sync() }
        release.open()
        stale.await()
        val outcome = next.await()

        assertEquals(SyncStatus.Synced, outcome.status)
        assertEquals(1, outcome.accepted)
        assertTrue(batches.any { batch -> batch.any { (it as JsonObject).id() == fresh.id } }, "the new log was never sent")
        assertEquals(0, logbook.pending())
    }

    @Test
    fun `FR-ACC-08 a log made after clear never goes out with the run of before`() = realTime {
        val firstAsked = Gate()
        val release = Gate()
        val requests = AtomicInteger()
        val given = givenALogbook { items ->
            if (requests.incrementAndGet() == 1) {
                firstAsked.open()
                release.await()
            }
            acceptAll(items)
        }
        val logbook = given.logbook
        // Two batches: the second would be taken after the clear.
        repeat(SYNC_BATCH_SIZE + 1) { logbook.log(LogInput(ProductType.Cigarette)) }
        val stale = async(Dispatchers.Default) { logbook.sync() }
        kotlinx.coroutines.withContext(Dispatchers.IO) { firstAsked.await() }

        logbook.clear()
        val afterClear = logbook.log(LogInput(ProductType.Vape))
        release.open()
        stale.await()

        assertEquals(1, batches.size)
        assertTrue(batches.none { batch -> batch.any { (it as JsonObject).id() == afterClear.id } })
        assertEquals(1, logbook.pending())
    }

    // What this version does not know, it tolerates as follows (decided here, HLD §6.4):
    // - an item status it does not know: that item stays pending and is sent again (the server stores by id, so this
    //   is harmless); the other items of the batch are taken as answered;
    // - a refusal reason it does not know: the item is refused with RejectReason.Unknown;
    // - a day whose status (or anything else) it cannot read: that day is left out of SyncOutcome.days;
    // - members it does not know: ignored.
    // The answer of /logs/sync holds no product type, so an unknown product type cannot reach the logbook from there.
    @Test
    fun `NFR-03 an answer with values this version does not know does not block the outbox`() = realTime {
        val answers = AtomicInteger()
        val logbook = givenALogbook { items ->
            if (answers.incrementAndGet() == 1) {
                json(
                    """{"results":[
                        {"id":"${id(1)}","status":"accepted","hint":"new member"},
                        {"id":"${id(2)}","status":"deferred"},
                        {"id":"${id(3)}","status":"rejected","reason":"too_many_friends"}
                       ],
                       "days":[
                        {"date":"2026-11-16","count":1,"limit":9,"remaining":8,"checkedIn":false,"status":"archived"},
                        $DAY
                       ],
                       "serverVersion":"2"}""",
                )
            } else {
                acceptAll(items)
            }
        }.logbook
        repeat(3) { logbook.log(LogInput(ProductType.Cigarette)) }

        val outcome = logbook.sync()

        assertEquals(SyncStatus.Synced, outcome.status)
        assertEquals(1, outcome.accepted)
        assertEquals(listOf(RejectReason.Unknown), outcome.rejected.map { it.reason })
        assertEquals(listOf(id(3)), outcome.rejected.map { it.id })
        assertEquals(listOf(DAY_MODEL), outcome.days)
        assertEquals(1, logbook.pending())

        logbook.sync()
        assertEquals(listOf(id(2)), batches[1].map { (it as JsonObject).id() })
        assertEquals(0, logbook.pending())
    }

    // Second audit of the Android core, findings 2 and 8.

    @Test
    fun `FR-ACC-08 clear through one logbook keeps the answer of the other's sync out of the cleared store`() = realTime {
        val asked = Gate()
        val release = Gate()
        val given = givenALogbook { items ->
            asked.open()
            release.await()
            json("""{"results":[${items.joinToString(",") { """{"id":"${it.id()}","status":"rejected","reason":"day_finalized"}""" }}],"days":[$DAY]}""")
        }
        val syncing = given.logbook
        // The app in front clears (logout) while the background worker's sync is in the air.
        val inFront = createLogbook(given.api, given.store, now = { instant(NOW) }, newId = { id(50) })
        syncing.log(LogInput(ProductType.Cigarette))
        val inTheAir = async(Dispatchers.Default) { runCatching { syncing.sync() } }
        kotlinx.coroutines.withContext(Dispatchers.IO) { asked.await() }

        inFront.clear()
        release.open()
        inTheAir.await().exceptionOrNull()?.let { if (it is NotImplementedError) throw it }

        assertEquals(emptyList<Rejected>(), inFront.rejections())
        assertEquals(emptyList<Rejected>(), syncing.rejections())
        assertEquals(0, inFront.pending())
    }

    @Test
    fun `FR-LOG-07 a rejection of an item removed or corrected while its batch was in the air is not kept`() = realTime {
        for (change in listOf("removed", "corrected")) {
            val asked = Gate()
            val release = Gate()
            val answers = AtomicInteger()
            val given = givenALogbook { items ->
                if (answers.incrementAndGet() == 1) {
                    asked.open()
                    release.await()
                    json("""{"results":[${items.joinToString(",") { """{"id":"${it.id()}","status":"rejected","reason":"day_finalized"}""" }}],"days":[]}""")
                } else {
                    acceptAll(items)
                }
            }
            val logbook = given.logbook
            val log = logbook.log(LogInput(ProductType.Cigarette))
            val inTheAir = async(Dispatchers.Default) { logbook.sync() }
            kotlinx.coroutines.withContext(Dispatchers.IO) { asked.await() }

            if (change == "removed") {
                logbook.remove(log.id)
            } else {
                logbook.correct(log.id, ProductType.Cigar, 2, instant(NOW))
            }
            release.open()
            val outcome = inTheAir.await()

            // The user deleted it, or sees the new version: a refusal of the old one would only confuse.
            assertEquals(emptyList<Rejected>(), outcome.rejected, change)
            assertEquals(emptyList<Rejected>(), logbook.rejections(), change)
            // The deletion or the correction is still on its way.
            assertEquals(1, logbook.pending(), change)
            batches.clear()
        }
    }
}
