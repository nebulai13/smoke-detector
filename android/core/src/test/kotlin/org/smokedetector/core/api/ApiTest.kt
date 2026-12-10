package org.smokedetector.core.api

import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.session.LogInRequest
import org.smokedetector.core.session.Session
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.core.session.createSession
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.Gate
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.eventually
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.html
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.networkError
import org.smokedetector.core.testing.noContent
import org.smokedetector.core.testing.parse
import org.smokedetector.core.testing.problem
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.refreshTokenSent
import org.smokedetector.core.testing.sessionAnswer
import org.smokedetector.core.testing.hang
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// The access to the API (HLD §6, §6.1), ported from web/src/core/api/api.test.ts, one test for each test there and
// in the same order: every call answers with the data of a success, and throws for everything else.

private val ME = """
    {"id":"00000000-0000-7000-8000-000000000001","email":"anna@example.org","displayName":"Anna",
     "avatar":"avatar-03","locale":"de","timeZone":"Europe/Berlin","onboardingComplete":false}
""".trimIndent()

class ApiTest {
    private val server = FakeServer()
    private val tokenStore = MemoryTokenStore()

    @AfterEach
    fun closeServer() = server.close()

    private data class SignedIn(val session: Session, val api: Api)

    /** Logged in as Anna: access token `access-1`, refresh token `refresh-1`. */
    private suspend fun signedIn(timeoutMs: Long = DEFAULT_TIMEOUT_MS): SignedIn {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = createSession(server.base, tokenStore, MemoryDeviceFlags())
        session.logIn(LogInRequest("anna@example.org", "pw"))

        return SignedIn(session, createApi(server.base, session, timeoutMs = timeoutMs))
    }

    @Test
    fun `sends the access token and answers with the data`() = realTime {
        var authorization: String? = null
        server.on("GET", "/me") {
            authorization = it.header("Authorization")
            json(ME)
        }
        val api = signedIn().api

        val me = api.get("/me")

        assertEquals("Anna", me!!.jsonObject["displayName"]!!.jsonPrimitive.content)
        assertEquals("Bearer access-1", authorization)
    }

    @Test
    fun `sends a body as JSON and fills path and query parameters`() = realTime {
        val seen = CopyOnWriteArrayList<String>()
        var body: String? = null
        server.on("POST", "/logs/sync") {
            body = it.bodyText
            seen += "${it.method} ${it.path} ${it.header("Content-Type")}"
            json("""{"results":[],"days":[]}""")
        }
        server.on("POST", "/days/{date}/check-in") {
            seen += "${it.method} ${it.path}"
            problem(409, "day_in_future")
        }
        server.on("GET", "/days") {
            seen += "${it.method} ${it.path}?${it.query}"
            json("""{"days":[]}""")
        }
        val api = signedIn().api
        val items = buildJsonArray {
            add(
                buildJsonObject {
                    put("id", "00000000-0000-4000-8000-000000000001")
                    put("smokedAt", "2026-11-17T08:15:00Z")
                    put("productType", "cigarette")
                    put("count", 1)
                },
            )
        }

        val synced = api.post("/logs/sync", body = buildJsonObject { put("items", items) })
        val days = api.get("/days", query = linkedMapOf("from" to "2026-11-10", "to" to "2026-11-17"))
        val refused = failure<ApiProblem> { api.post("/days/{date}/check-in", pathParams = mapOf("date" to "2026-11-18")) }

        assertEquals(parse("""{"results":[],"days":[]}"""), synced)
        assertEquals(parse("""{"days":[]}"""), days)
        assertEquals(buildJsonObject { put("items", items) }, parse(body!!))
        assertEquals(409, refused.status)
        assertEquals("day_in_future", refused.type)
        // The media type is JSON; a charset parameter after it does no harm.
        assertEquals(
            listOf(
                "POST /api/v1/logs/sync application/json",
                "GET /api/v1/days?from=2026-11-10&to=2026-11-17",
                "POST /api/v1/days/2026-11-18/check-in",
            ),
            seen.map { it.replace("; charset=utf-8", "") },
        )
    }

    @Test
    fun `answers with nothing for a success without a body`() = realTime {
        server.on("DELETE", "/me") { noContent() }
        val api = signedIn().api

        assertNull(api.delete("/me", body = buildJsonObject { put("password", "pw") }))
    }

    @Test
    fun `throws the problem of the server with its field errors`() = realTime {
        server.on("PUT", "/me/plan") {
            problem(
                422,
                "validation_failed",
                mapOf(
                    "errors" to parse("""[{"field":"target","code":"must_be_below_baseline","message":"Must be below the current baseline."}]"""),
                ),
            )
        }
        val api = signedIn().api

        val failure = failure<ApiProblem> {
            api.put(
                "/me/plan",
                body = parse("""{"startingBaseline":12,"goalMode":"reduce","target":12,"taperSpeed":"normal","defaultProduct":"rolled"}"""),
            )
        }

        assertEquals(422, failure.status)
        assertEquals("validation_failed", failure.type)
        assertEquals(listOf(FieldError("target", "must_be_below_baseline", "Must be below the current baseline.")), failure.errors)
    }

    @Test
    fun `tells how long to wait when the server says so`() = realTime {
        server.on("GET", "/me/export") { problem(429, "rate_limited", headers = mapOf("Retry-After" to "120")) }
        val api = signedIn().api

        val failure = failure<ApiProblem> { api.get("/me/export") }

        assertEquals(429, failure.status)
        assertEquals("rate_limited", failure.type)
        assertEquals(120L, failure.retryAfterSeconds)
    }

    @Test
    fun `turns an answer that is no problem document into a problem with the status`() = realTime {
        // What a proxy or the hosting sends when the application is down.
        server.on("GET", "/me") { html("<html>Bad Gateway</html>", 502) }
        val api = signedIn().api

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals(502, failure.status)
        assertEquals("unexpected_response", failure.type)
    }

    @Test
    fun `NFR-03 a request that does not reach the server is a network error, not a problem`() = realTime {
        server.on("GET", "/me") { networkError() }
        val api = signedIn().api

        failure<NetworkError> { api.get("/me") }
    }

    @Test
    fun `NFR-05 an expired access token is renewed once and the request is sent again`() = realTime {
        val tokensSeen = CopyOnWriteArrayList<String?>()
        server.on("GET", "/me") {
            val authorization = it.header("Authorization")
            tokensSeen += authorization
            if (authorization == "Bearer access-2") json(ME) else problem(401, "unauthorized", headers = mapOf("WWW-Authenticate" to "Bearer"))
        }
        val refreshTokensSent = CopyOnWriteArrayList<String?>()
        server.on("POST", "/auth/refresh") {
            refreshTokensSent += it.refreshTokenSent()
            sessionAnswer("access-2", "refresh-2")
        }
        val (session, api) = signedIn()

        val me = api.get("/me")

        assertEquals("anna@example.org", me!!.jsonObject["email"]!!.jsonPrimitive.content)
        assertEquals(listOf("Bearer access-1", "Bearer access-2"), tokensSeen)
        assertEquals("access-2", session.accessToken())
        // Native: the renewal presents the stored refresh token in the body and keeps the one of the answer.
        assertEquals(listOf<String?>("refresh-1"), refreshTokensSent)
        assertEquals("refresh-2", tokenStore.token)
    }

    @Test
    fun `NFR-05 requests that find the token expired at the same moment renew it once`() = realTime {
        val refreshes = AtomicInteger()
        server.on("GET", "/me") {
            if (it.header("Authorization") == "Bearer access-2") json(ME) else problem(401, "unauthorized")
        }
        server.on("GET", "/me/dashboard") {
            if (it.header("Authorization") == "Bearer access-2") problem(409, "plan_required") else problem(401, "unauthorized")
        }
        server.on("POST", "/auth/refresh") {
            refreshes.incrementAndGet()
            Thread.sleep(100)
            sessionAnswer("access-2", "refresh-2")
        }
        val api = signedIn().api

        val meCall = async { api.get("/me") }
        val dashboardCall = async { runCatching { api.get("/me/dashboard") }.exceptionOrNull() }
        val me = meCall.await()
        val dashboard = dashboardCall.await()

        assertEquals("00000000-0000-7000-8000-000000000001", me!!.jsonObject["id"]!!.jsonPrimitive.content)
        if (dashboard is NotImplementedError) throw dashboard
        assertTrue(dashboard is ApiProblem, "dashboard failed with $dashboard")
        assertEquals(409, (dashboard as ApiProblem).status)
        assertEquals("plan_required", dashboard.type)
        assertEquals(1, refreshes.get())
    }

    @Test
    fun `NFR-05 when the token cannot be renewed the user is signed out and the request fails as unauthorized`() = realTime {
        val calls = AtomicInteger()
        server.on("GET", "/me") {
            calls.incrementAndGet()
            problem(401, "unauthorized")
        }
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        val (session, api) = signedIn()

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals(401, failure.status)
        assertEquals("unauthorized", failure.type)
        assertEquals(SessionStatus.SignedOut, session.status())
        // Not sent a second time: there is no new token to send it with.
        assertEquals(1, calls.get())
        // Native: the refused refresh token is of no use any more.
        assertNull(tokenStore.token)
    }

    @Test
    fun `NFR-05 a request that is refused again with the new token is not renewed a second time`() = realTime {
        val refreshes = AtomicInteger()
        server.on("GET", "/me") { problem(401, "unauthorized") }
        server.on("POST", "/auth/refresh") {
            val number = refreshes.incrementAndGet()
            sessionAnswer("access-${number + 1}", "refresh-${number + 1}")
        }
        val api = signedIn().api

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals(401, failure.status)
        assertEquals("unauthorized", failure.type)
        assertEquals(1, refreshes.get())
    }

    @Test
    fun `FR-ACC-08 a wrong password is no reason to renew the token`() = realTime {
        val refreshes = AtomicInteger()
        server.on("DELETE", "/me") {
            problem(401, "invalid_credentials", mapOf("detail" to JsonPrimitive("The password is wrong.")))
        }
        server.on("POST", "/auth/refresh") {
            refreshes.incrementAndGet()
            sessionAnswer("access-1", "refresh-1")
        }
        val (session, api) = signedIn()

        val failure = failure<ApiProblem> { api.delete("/me", body = buildJsonObject { put("password", "wrong") }) }

        assertEquals(401, failure.status)
        assertEquals("invalid_credentials", failure.type)
        assertEquals(0, refreshes.get())
        assertEquals(SessionStatus.SignedIn, session.status())
    }

    @Test
    fun `sends no token when nobody is signed in`() = realTime {
        var authorization: String? = "not asked"
        server.on("GET", "/legal/consents") {
            authorization = it.header("Authorization")
            json("""{"age18":"v1","art9":"v1","privacy":"v1"}""")
        }
        val api = createApi(server.base, createSession(server.base, MemoryTokenStore(), MemoryDeviceFlags()))

        api.get("/legal/consents")

        assertNull(authorization)
    }

    // Adapted: the web test checks `credentials: 'same-origin'` (cookies and the token go to the app's own origin
    // only). A native app has no origin and no cookies: the token goes to the API root and nowhere else (an
    // answer that redirects to another host is not followed: a 3xx is unexpected_response), and no cookie is kept.
    @Test
    fun `NFR-05 sends the token to the API only and keeps no cookies`() = realTime {
        val elsewhere = MockWebServer()
        elsewhere.start()
        try {
            server.on("GET", "/me") {
                json(ME).addHeader("Set-Cookie", "tracker=1; Path=/")
            }
            server.on("GET", "/me/dashboard") {
                MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/collect").toString())
            }
            elsewhere.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            val api = signedIn().api

            api.get("/me")
            api.get("/me")
            val redirected = failure<ApiProblem> { api.get("/me/dashboard") }

            assertEquals(listOf(null, null), server.received.filter { it.path == "/api/v1/me" }.map { it.header("Cookie") })
            // No redirect is followed: a 3xx is no answer of the contract, and nothing reaches the other host.
            assertEquals(302, redirected.status)
            assertEquals("unexpected_response", redirected.type)
            assertEquals(0, elsewhere.requestCount)
        } finally {
            elsewhere.shutdown()
        }
    }

    // Not in the web tests (the browser decides about caching there): found by the audit of the iOS port.
    @Test
    fun `NFR-05 keeps no HTTP cache, every call reaches the server`() = realTime {
        val asked = AtomicInteger()
        server.on("GET", "/me") {
            asked.incrementAndGet()
            json(ME, headers = mapOf("Cache-Control" to "max-age=3600", "ETag" to "\"v1\""))
        }
        val api = signedIn().api

        api.get("/me")
        api.get("/me")

        assertEquals(2, asked.get())
        assertTrue(server.received.none { it.header("If-None-Match") != null })
    }

    @Test
    fun `NFR-05 a request that comes back unauthorized after the user logged out does not sign the user in again`() = realTime {
        val refreshes = AtomicInteger()
        val answered = Gate()
        val arrived = Gate()
        server.on("GET", "/me") {
            arrived.open()
            answered.await()
            problem(401, "unauthorized")
        }
        server.on("POST", "/auth/logout") { noContent() }
        server.on("POST", "/auth/refresh") {
            refreshes.incrementAndGet()
            sessionAnswer("access-2", "refresh-2")
        }
        val (session, api) = signedIn()

        val request = async { runCatching { api.get("/me") }.exceptionOrNull() }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { arrived.await() }
        session.logOut()
        answered.open()

        val failure = request.await()
        if (failure is NotImplementedError) throw failure
        assertTrue(failure is ApiProblem, "the request failed with $failure")
        assertEquals(401, (failure as ApiProblem).status)
        assertEquals("unauthorized", failure.type)
        assertEquals(0, refreshes.get())
        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
    }

    @Test
    fun `NFR-05 a path parameter cannot lead the request to another path`() = realTime {
        val api = signedIn().api

        for (date in listOf("..", ".", "")) {
            // Refused before anything is sent (a request no handler answers would fail the test in close()).
            failure<IllegalArgumentException> { api.post("/days/{date}/check-in", pathParams = mapOf("date" to date)) }
        }
    }

    @Test
    fun `turns a success that is not what the contract says into a problem, not into wrong data`() = realTime {
        // What a captive portal answers: 200 and a login page.
        server.on("GET", "/me") { html("<html>Please log in to the Wi-Fi</html>", 200) }
        val api = signedIn().api

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals(200, failure.status)
        assertEquals("unexpected_response", failure.type)
    }

    @Test
    fun `NFR-03 a request that gets no answer in time is given up as a network error`() = realTime {
        server.on("GET", "/me") { hang() }
        val api = signedIn(timeoutMs = 300).api

        failure<NetworkError> { api.get("/me") }
    }

    // Second audit of the Android core, findings 9 and 10.

    @Test
    fun `NFR-05 an answer larger than 1 MiB is not read, it is an unexpected response`() = realTime {
        val big = "{\"padding\":\"" + "a".repeat((MAX_ANSWER_BYTES + 16).toInt()) + "\"}"
        server.on("GET", "/me") { json(big) }
        val api = signedIn().api

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals("unexpected_response", failure.type)
    }

    // A pooled connection the server closed while it was idle: the next request finds it closed when it reads, and the
    // server has seen no byte of it (MockWebServer records no request). Such a request is no repeat and may go out on a
    // fresh connection. (SendOnce today stops every second try after a failure on a connection.)
    @Test
    fun `NFR-03 a request that failed on a stale pooled connection goes out on a fresh one`() = realTime {
        val asked = AtomicInteger()
        server.on("GET", "/me") {
            asked.incrementAndGet()
            // The server closes the connection after this answer: it stays in the client's pool, dead.
            json(ME).setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END)
        }
        val api = signedIn().api
        api.get("/me")
        kotlinx.coroutines.delay(200)

        val me = api.get("/me")

        assertEquals("Anna", me!!.jsonObject["displayName"]!!.jsonPrimitive.content)
        assertEquals(2, asked.get())
    }

    // What OkHttp still repeats on its own, by design of SendOnce: a request the server answered with 408 (Request
    // Timeout) or with 503 and `Retry-After: 0` is sent once more, at most once: that answer says the first was not
    // acted on. For a refresh that is safe: the repeat presents the same token, and its answer is adopted.
    @Test
    fun `NFR-06 a refresh OkHttp repeats after 408 or after 503 with Retry-After 0 ends signed in with the right token`() = realTime {
        for (first in listOf(problem(408, "request_timeout"), problem(503, "service_unavailable", headers = mapOf("Retry-After" to "0")))) {
            val presented = CopyOnWriteArrayList<String?>()
            val store = MemoryTokenStore("refresh-1")
            server.on("POST", "/auth/refresh") {
                presented += it.refreshTokenSent()
                if (presented.size == 1) first else sessionAnswer("access-2", "refresh-2")
            }
            val session = createSession(server.base, store, MemoryDeviceFlags())

            assertEquals(SessionStatus.SignedIn, session.restore())

            assertEquals(listOf<String?>("refresh-1", "refresh-1"), presented)
            assertEquals("access-2", session.accessToken())
            assertEquals("refresh-2", store.token)
        }
    }
}
