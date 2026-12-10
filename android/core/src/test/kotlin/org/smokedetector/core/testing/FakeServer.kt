package org.smokedetector.core.testing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * The fake server of the tests (what MSW is for the web tests): a MockWebServer that answers as `api/openapi.yaml`
 * says, with the handlers each test registers. A request no handler answers is answered 599 and noted, and
 * [close] fails the test for it, like `onUnhandledRequest: 'error'` of the web suite.
 *
 * Handlers run on the server's own threads, one per connection, so a handler may block (on a latch) to hold an
 * answer back while the test goes on.
 */
class FakeServer : AutoCloseable {
    private val server = MockWebServer()
    private val handlers = ConcurrentHashMap<String, Handler>()
    private val unexpected = CopyOnWriteArrayList<String>()

    /** Every request that reached a handler, in the order they arrived. */
    val received = CopyOnWriteArrayList<Received>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val received = Received(request)
                val path = received.path.removePrefix(API_ROOT)
                val handler = handlers.entries.firstOrNull { (key, _) -> matches(key, request.method ?: "", path) }?.value
                if (handler == null) {
                    unexpected += "${request.method} ${received.path}"
                    return MockResponse().setResponseCode(599)
                }
                this@FakeServer.received += received

                return handler(received)
            }
        }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
    }

    /**
     * The API root of this server: `http://127.0.0.1:<port>/api/v1`. Written out, not taken from `server.url()`, whose
     * host name is whatever the machine calls 127.0.0.1: the core takes plain http for the loopback address only.
     */
    val base: String = "http://127.0.0.1:${server.port}$API_ROOT"

    /**
     * Answers `METHOD path` (relative to the API root, `{name}` for a path parameter) with [handler], in place of the
     * handler before for the same route (as `server.use` does in the web tests).
     */
    fun on(method: String, path: String, handler: Handler) {
        handlers["$method $path"] = handler
    }

    override fun close() {
        server.shutdown()
        check(unexpected.isEmpty()) { "Requests no test expected: $unexpected" }
    }

    private fun matches(key: String, method: String, path: String): Boolean {
        val (keyMethod, keyPath) = key.split(" ", limit = 2)
        if (keyMethod != method) return false
        val pattern = Regex("^" + keyPath.split(Regex("\\{[^}]+}")).joinToString("[^/]+") { Regex.escape(it) } + "$")

        return pattern.matches(path)
    }

    companion object {
        const val API_ROOT = "/api/v1"
    }
}

typealias Handler = (Received) -> MockResponse

/** A request as the fake server got it, its body read once. */
class Received(request: RecordedRequest) {
    val method: String = request.method ?: ""

    /** The path without the query, e.g. `/api/v1/logs/sync`. */
    val path: String = request.requestUrl?.encodedPath ?: ""

    /** The query, e.g. `from=2026-11-10&to=2026-11-17`, `null` without one. */
    val query: String? = request.requestUrl?.encodedQuery

    val headers: okhttp3.Headers = request.headers
    val bodyText: String = request.body.readUtf8()

    /** The body as JSON, `null` for a request without a body. */
    val json: JsonElement? get() = if (bodyText.isEmpty()) null else Json.parseToJsonElement(bodyText)

    fun header(name: String): String? = headers[name]
}

/** A JSON answer. */
fun json(body: String, status: Int = 200, headers: Map<String, String> = emptyMap()): MockResponse =
    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body).apply {
        headers.forEach { (name, value) -> setHeader(name, value) }
    }

fun json(body: JsonElement, status: Int = 200): MockResponse = json(body.toString(), status)

/** A problem document (RFC 9457, `Problem` of the contract) with the given members besides type, title and status. */
fun problem(
    status: Int,
    type: String,
    extra: Map<String, JsonElement> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
): MockResponse {
    val body = buildJsonObject {
        put("type", type)
        put("title", type)
        put("status", status)
        extra.forEach { (name, value) -> put(name, value) }
    }

    return MockResponse().setResponseCode(status).setHeader("Content-Type", "application/problem+json").setBody(body.toString())
        .apply { headers.forEach { (name, value) -> setHeader(name, value) } }
}

/** 204 No Content. */
fun noContent(): MockResponse = MockResponse().setResponseCode(204)

/** The request arrives, and the connection breaks before any answer: what "no connection" looks like to the app. */
fun networkError(): MockResponse = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

/** The request arrives and no answer ever comes. */
fun hang(): MockResponse = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)

/** A plain-text or HTML answer, as a proxy or a captive portal sends it. */
fun html(body: String, status: Int): MockResponse =
    MockResponse().setResponseCode(status).setHeader("Content-Type", "text/html").setBody(body)

/**
 * `Session` of the contract in body mode (`refreshIn: body`): the access token, and the refresh token in the body.
 * Without [refreshToken]: what the server answers in cookie mode.
 */
fun sessionAnswer(accessToken: String, refreshToken: String? = null): MockResponse = json(
    buildJsonObject {
        put("accessToken", accessToken)
        put("tokenType", "Bearer")
        put("expiresIn", 900)
        if (refreshToken != null) put("refreshToken", refreshToken)
    },
)

/** Parses JSON text for comparing it with what was sent (member order does not matter). */
fun parse(text: String): JsonElement = Json.parseToJsonElement(text)

/** The `refreshToken` member of a request body (`RefreshTokenRequest`), `null` when there is none. */
fun Received.refreshTokenSent(): String? = ((json as? JsonObject)?.get("refreshToken") as? JsonPrimitive)?.content

/** A latch a handler can wait on, with a time limit so that a failing test cannot hang the build. */
class Gate {
    private val latch = java.util.concurrent.CountDownLatch(1)

    fun open() = latch.countDown()

    fun await() {
        check(latch.await(10, TimeUnit.SECONDS)) { "The gate was never opened." }
    }
}
