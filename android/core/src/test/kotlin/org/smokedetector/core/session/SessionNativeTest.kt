package org.smokedetector.core.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.testing.FakeClock
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.Gate
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.comesFromStorage
import org.smokedetector.core.testing.eventually
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.hang
import org.smokedetector.core.testing.html
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.networkError
import org.smokedetector.core.testing.noContent
import org.smokedetector.core.testing.problem
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.refreshTokenSent
import org.smokedetector.core.testing.sessionAnswer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// What only a native client has to get right about its session, and what the web tests never covered (found by the
// audit of the iOS port of the same core). Not ported from a web test: every rule here comes from api/openapi.yaml
// (`/auth/refresh`: the refresh token changes on every use, and for 10 seconds the replaced one is answered with the
// same new token; after that it ends the whole login. `/auth/logout`: 204 for every request it can read, also for an
// unknown token; 400 and 422 for a request it cannot) and from HLD §6.4.

class SessionNativeTest {
    private val server = FakeServer()
    private val tokenStore = MemoryTokenStore()
    private val flags = MemoryDeviceFlags()
    private val clock = FakeClock()
    private val anna = LogInRequest("anna@example.org", "pw")

    @AfterEach
    fun closeServer() = server.close()

    private fun newSession(timeoutMs: Long = DEFAULT_TIMEOUT_MS): Session =
        createSession(server.base, tokenStore, flags, timeoutMs = timeoutMs, clock = clock::millis)

    /** Rethrows a NotImplementedError caught by `runCatching`, so that a test of what is not built fails for that. */
    private fun Result<*>.orNotBuilt(): Throwable? = exceptionOrNull()?.also { if (it is NotImplementedError) throw it }

    // 1. A refresh whose answer is lost must not cost the login. Every try keeps the normal time limit; only a try whose
    // connection failed is asked again, at once, with the same token: at most three tries in all, and only within
    // 8 seconds of the first try (a try abandoned for its time limit may still have rotated the token on the server).

    @Test
    fun `NFR-06 a refresh whose connection failed is asked again at once with the same token, and its answer is adopted`() = realTime {
        tokenStore.token = "refresh-1"
        val presented = CopyOnWriteArrayList<String?>()
        server.on("POST", "/auth/refresh") {
            presented += it.refreshTokenSent()
            // The server has rotated with the first request; its answer never arrives. Within 10 seconds it answers
            // the replaced token with the same new one.
            if (presented.size == 1) networkError() else sessionAnswer("access-2", "refresh-2")
        }
        val session = newSession()

        assertEquals(SessionStatus.SignedIn, session.restore())

        assertEquals(listOf<String?>("refresh-1", "refresh-1"), presented)
        assertEquals("access-2", session.accessToken())
        assertEquals("refresh-2", tokenStore.token)
    }

    @Test
    fun `NFR-06 a refresh whose connection fails three times gives up after the third try, and the stored token stays`() = realTime {
        tokenStore.token = "refresh-1"
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            tries.incrementAndGet()
            networkError()
        }
        val session = newSession()

        val failure = failure<NetworkError> { session.restore() }

        assertEquals(NetworkError.Kind.ConnectionFailed, failure.kind)
        assertEquals(3, tries.get())
        assertEquals(SessionStatus.Unknown, session.status())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `NFR-06 a refresh is not asked again once 8 seconds have passed since its first try`() = realTime {
        tokenStore.token = "refresh-1"
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            tries.incrementAndGet()
            // Each failed try takes 5 seconds: the second starts at 5 s (asked again), a third would start at 10 s.
            clock.advance(5_000)
            networkError()
        }
        val session = newSession()

        failure<NetworkError> { session.restore() }

        assertEquals(2, tries.get())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `NFR-06 a refresh try that ran into the time limit is not asked again`() = realTime {
        // On a slow network the server may answer after 3 or 4 seconds: a short limit per try would abandon every try,
        // each having rotated the token. So a try keeps the normal limit, and one that runs into it is the end.
        tokenStore.token = "refresh-1"
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            tries.incrementAndGet()
            hang()
        }
        val session = newSession(timeoutMs = 300)

        val failure = failure<NetworkError> { session.restore() }

        assertEquals(NetworkError.Kind.TimedOut, failure.kind)
        assertEquals(1, tries.get())
        assertEquals(SessionStatus.Unknown, session.status())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `NFR-06 a refresh that got an answer is not asked again, also not a failure of the server`() = realTime {
        tokenStore.token = "refresh-1"
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            tries.incrementAndGet()
            problem(503, "service_unavailable")
        }
        val session = newSession()

        assertEquals(503, failure<ApiProblem> { session.restore() }.status)

        assertEquals(1, tries.get())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `NFR-06 callers that ask for a refresh at the same moment share its tries`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            if (tries.incrementAndGet() == 1) {
                networkError()
            } else {
                Thread.sleep(100)
                sessionAnswer("access-2", "refresh-2")
            }
        }
        val session = newSession()
        session.logIn(anna)

        val results = List(3) { async(Dispatchers.IO) { session.refresh() } }.map { it.await() }

        assertEquals(listOf(true, true, true), results)
        assertEquals(2, tries.get())
        assertEquals("access-2", session.accessToken())
        assertEquals("refresh-2", tokenStore.token)
    }

    @Test
    fun `NFR-06 a logout between two tries of a refresh ends the tries and adopts nothing`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { noContent() }
        val session = newSession()
        session.logIn(anna)
        val tries = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            if (tries.incrementAndGet() == 1) {
                // The user logs out while the first try is out; then its connection fails.
                kotlinx.coroutines.runBlocking { session.logOut() }
                networkError()
            } else {
                sessionAnswer("access-2", "refresh-2")
            }
        }

        runCatching { session.refresh() }.orNotBuilt()

        assertEquals(1, tries.get())
        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
        assertNull(tokenStore.token)
    }

    // 2. A store that fails.

    @Test
    fun `NFR-06 a rotated token the store cannot write is kept in memory, and the write is tried again`() = realTime {
        val presented = CopyOnWriteArrayList<String?>()
        val refreshes = AtomicInteger()
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") {
            presented += it.refreshTokenSent()
            val number = refreshes.incrementAndGet() + 1
            sessionAnswer("access-$number", "refresh-$number")
        }
        val session = newSession()
        session.logIn(anna)
        tokenStore.writeFails = 1

        assertTrue(session.refresh())

        // Signed in for this run, with the new tokens.
        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-2", session.accessToken())
        // The next refresh presents the token held in memory, not the stale one of the store, and the store catches up.
        assertTrue(session.refresh())
        assertEquals(listOf<String?>("refresh-1", "refresh-2"), presented)
        assertEquals("refresh-3", tokenStore.token)
    }

    @Test
    fun `NFR-06 a store that cannot be read at the start means cannot tell, not signed out`() = realTime {
        tokenStore.token = "refresh-1"
        tokenStore.readFails = 1
        val session = newSession()

        val failure = failure<Exception> { session.restore() }

        assertTrue(failure.comesFromStorage(), "passed on: $failure")
        assertEquals(SessionStatus.Unknown, session.status())
        assertEquals("refresh-1", tokenStore.token)
        assertTrue(server.received.isEmpty())
    }

    @Test
    fun `FR-ACC-05 flags that cannot be read mean cannot tell, at the start and at a refresh`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        tokenStore.token = "refresh-0"
        flags.readFails = 1

        val atStart = newSession()
        assertTrue(failure<Exception> { atStart.restore() }.comesFromStorage())
        assertEquals(SessionStatus.Unknown, atStart.status())

        val signedIn = newSession()
        signedIn.logIn(anna)
        flags.readFails = 1
        assertTrue(failure<Exception> { signedIn.refresh() }.comesFromStorage())
        assertEquals(SessionStatus.SignedIn, signedIn.status())
        assertEquals("access-1", signedIn.accessToken())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `FR-ACC-04 a login whose refresh token the store refuses fails, and nobody is signed in`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        tokenStore.writeFails = 1
        val session = newSession()

        val failure = failure<Exception> { session.logIn(anna) }

        assertTrue(failure.comesFromStorage(), "passed on: $failure")
        assertNotEquals(SessionStatus.SignedIn, session.status())
        assertNull(session.accessToken())
    }

    @Test
    fun `FR-ACC-05 logging out and ending never throw, also when the device storage fails`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { networkError() }
        val session = newSession()
        session.logIn(anna)
        tokenStore.clearFails = Int.MAX_VALUE
        flags.writeFails = Int.MAX_VALUE

        session.logOut()
        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())

        tokenStore.clearFails = 0
        flags.writeFails = 0
        session.logIn(anna)
        tokenStore.clearFails = Int.MAX_VALUE
        flags.writeFails = Int.MAX_VALUE
        session.end()
        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
    }

    // 3. Answers that arrive too late.

    @Test
    fun `FR-ACC-05 a login answer that arrives after a logout is dropped and does not clear the owed logout`() = realTime {
        val second = Gate()
        val secondAsked = Gate()
        val logins = AtomicInteger()
        server.on("POST", "/auth/login") {
            if (logins.incrementAndGet() == 1) {
                sessionAnswer("access-1", "refresh-1")
            } else {
                secondAsked.open()
                second.await()
                sessionAnswer("access-2", "refresh-2")
            }
        }
        server.on("POST", "/auth/logout") { networkError() }
        val session = newSession()
        session.logIn(anna)

        val lateLogin = async { runCatching { session.logIn(anna) } }
        withContext(Dispatchers.IO) { secondAsked.await() }
        session.logOut()
        second.open()
        val dropped = lateLogin.await().orNotBuilt()

        // As on iOS: the caller of a dropped login gets a CancellationException, not a normal return.
        assertTrue(dropped is CancellationException, "the dropped login ended with $dropped")

        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
        assertEquals(listOf("refresh-1"), tokenStore.written)
        assertEquals("refresh-1", tokenStore.token)
        assertTrue(flags.owed)
    }

    @Test
    fun `FR-ACC-08 a login or confirmation answer that arrives after end is dropped`() = realTime {
        for (path in listOf("/auth/login", "/auth/verify-email")) {
            val release = Gate()
            val asked = Gate()
            server.on("POST", path) {
                asked.open()
                release.await()
                sessionAnswer("access-late", "refresh-late")
            }
            val session = newSession()

            val late = async {
                runCatching {
                    if (path == "/auth/login") session.logIn(anna) else session.verifyEmail(VerifyEmailRequest("link-token", "pw"))
                }
            }
            withContext(Dispatchers.IO) { asked.await() }
            session.end()
            release.open()
            val dropped = late.await().orNotBuilt()

            assertTrue(dropped is CancellationException, "$path: the dropped answer ended with $dropped")

            assertNotEquals(SessionStatus.SignedIn, session.status(), path)
            assertNull(session.accessToken(), path)
            assertNull(tokenStore.token, path)
        }
    }

    @Test
    fun `FR-ACC-04 of two logins at once the one started last wins, whatever order the answers arrive in`() = realTime {
        for (lastAnswersFirst in listOf(false, true)) {
            val gates = mapOf("first@example.org" to Gate(), "last@example.org" to Gate())
            val arrived = CopyOnWriteArrayList<String>()
            server.on("POST", "/auth/login") {
                val email = it.json.toString().substringAfter("\"email\":\"").substringBefore('"')
                arrived += email
                gates.getValue(email).await()
                val who = email.substringBefore('@')
                sessionAnswer("access-$who", "refresh-$who")
            }
            val session = newSession()

            val first = async(Dispatchers.IO) { runCatching { session.logIn(LogInRequest("first@example.org", "pw")) } }
            eventually { arrived.contains("first@example.org") }
            val last = async(Dispatchers.IO) { runCatching { session.logIn(LogInRequest("last@example.org", "pw")) } }
            eventually { arrived.contains("last@example.org") }
            if (lastAnswersFirst) {
                gates.getValue("last@example.org").open()
                assertNull(last.await().orNotBuilt())
                gates.getValue("first@example.org").open()
                // The answer of the first login arrives after the last was adopted: dropped, and its caller is told so.
                val dropped = first.await().orNotBuilt()
                assertTrue(dropped is CancellationException, "the dropped first login ended with $dropped")
            } else {
                gates.getValue("first@example.org").open()
                first.await().orNotBuilt()
                gates.getValue("last@example.org").open()
                last.await().orNotBuilt()
            }

            val case = if (lastAnswersFirst) "last answered first" else "first answered first"
            assertEquals(SessionStatus.SignedIn, session.status(), case)
            assertEquals("access-last", session.accessToken(), case)
            assertEquals("refresh-last", tokenStore.token, case)
        }
    }

    // 4. and 5. Delivering an owed logout.

    @Test
    fun `FR-ACC-05 an owed logout is delivered with the token it was owed for, and leaves a login in between alone`() = realTime {
        flags.owed = true
        tokenStore.token = "refresh-1"
        val release = Gate()
        val asked = Gate()
        val delivered = CopyOnWriteArrayList<String?>()
        server.on("POST", "/auth/logout") {
            delivered += it.refreshTokenSent()
            asked.open()
            release.await()
            noContent()
        }
        server.on("POST", "/auth/login") { sessionAnswer("access-2", "refresh-2") }
        val starting = newSession()

        val restoring = async(Dispatchers.IO) { runCatching { starting.restore() } }
        withContext(Dispatchers.IO) { asked.await() }
        starting.logIn(anna)
        release.open()
        restoring.await().orNotBuilt()

        assertEquals(listOf<String?>("refresh-1"), delivered)
        assertEquals(SessionStatus.SignedIn, starting.status())
        assertEquals("access-2", starting.accessToken())
        assertEquals("refresh-2", tokenStore.token)
        assertFalse(flags.owed)
    }

    @Test
    fun `FR-ACC-05 an owed logout the server can never take (400, 422) is given up`() = realTime {
        for (status in listOf(400, 422)) {
            flags.owed = true
            tokenStore.token = "refresh-1"
            server.on("POST", "/auth/logout") { problem(status, if (status == 400) "bad_request" else "validation_failed") }

            assertEquals(SessionStatus.SignedOut, newSession().restore(), "$status")

            assertFalse(flags.owed, "$status")
            assertNull(tokenStore.token, "$status")
        }
    }

    @Test
    fun `FR-ACC-05 a logout counts as delivered only with 204, not with the 200 page of a captive portal`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { html("<html>Please log in to the Wi-Fi</html>", 200) }
        val session = newSession()
        session.logIn(anna)

        session.logOut()
        assertEquals(SessionStatus.SignedOut, newSession().restore())

        assertTrue(flags.owed)
        assertEquals("refresh-1", tokenStore.token)
        assertEquals(2, server.received.count { it.path == "/api/v1/auth/logout" })
    }

    // 6. Only the server's own refusal removes the refresh token.

    @ParameterizedTest(name = "NFR-06 a refresh answered with {0} keeps the refresh token")
    @MethodSource("org.smokedetector.core.session.SessionNativeTest#answersThatAreNoRefusal")
    fun `NFR-06 only the server's refusal of the refresh token removes it`(what: String, answer: MockResponse) = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { answer }
        val session = newSession()
        session.logIn(anna)

        failure<ApiProblem> { session.refresh() }

        assertEquals(SessionStatus.SignedIn, session.status(), what)
        assertEquals("refresh-1", tokenStore.token, what)
    }

    // 7. The session answer is checked against the contract.

    @ParameterizedTest(name = "NFR-05 a session answer with {0} is no session")
    @MethodSource("org.smokedetector.core.session.SessionNativeTest#sessionsAgainstTheContract")
    fun `NFR-05 a login answer that is not a session of the contract signs nobody in`(what: String, body: String) = realTime {
        server.on("POST", "/auth/login") { json(body) }
        val session = newSession()

        val failure = failure<ApiProblem> { session.logIn(anna) }

        assertEquals("unexpected_response", failure.type, what)
        assertNotEquals(SessionStatus.SignedIn, session.status(), what)
        assertNull(session.accessToken(), what)
        assertNull(tokenStore.token, what)
    }

    @Test
    fun `NFR-05 a refresh answer that is not a session of the contract changes nothing`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { json("""{"accessToken":"access-2","tokenType":"Bearer","expiresIn":900,"refreshToken":""}""") }
        val session = newSession()
        session.logIn(anna)

        assertEquals("unexpected_response", failure<ApiProblem> { session.refresh() }.type)

        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-1", session.accessToken())
        assertEquals("refresh-1", tokenStore.token)
    }

    // 9. The transport follows no redirect.

    @Test
    fun `NFR-05 no auth request follows a redirect, so a password or a refresh token never goes elsewhere`() = realTime {
        val elsewhere = MockWebServer()
        elsewhere.start()
        try {
            val target = elsewhere.url("/steal").toString()
            server.on("POST", "/auth/login") { MockResponse().setResponseCode(308).setHeader("Location", target) }
            server.on("POST", "/auth/refresh") { MockResponse().setResponseCode(307).setHeader("Location", target) }
            elsewhere.enqueue(MockResponse().setResponseCode(204))
            elsewhere.enqueue(MockResponse().setResponseCode(204))

            val login = failure<ApiProblem> { newSession().logIn(LogInRequest("anna@example.org", "secret-password")) }
            tokenStore.token = "refresh-1"
            val restore = failure<ApiProblem> { newSession().restore() }

            assertEquals(308 to "unexpected_response", login.status to login.type)
            assertEquals(307 to "unexpected_response", restore.status to restore.type)
            assertEquals(0, elsewhere.requestCount)
            assertEquals("refresh-1", tokenStore.token)
        } finally {
            elsewhere.shutdown()
        }
    }

    // 10. Nothing prints a password.

    @Test
    fun `NFR-06 the requests of the session do not print the password`() {
        val texts = listOf(
            LogInRequest("anna@example.org", "secret-password", "Pixel").toString(),
            VerifyEmailRequest("link-token-secret", "secret-password").toString(),
        )

        for (text in texts) {
            assertFalse(text.contains("secret-password"), text)
            assertFalse(text.contains("link-token-secret"), text)
        }
    }

    companion object {
        @JvmStatic
        fun answersThatAreNoRefusal(): List<Arguments> = listOf(
            Arguments.of("a 400 problem of something in between", problem(400, "bad_request")),
            Arguments.of("a 400 page of a proxy", html("<html>Bad Request</html>", 400)),
            Arguments.of("a 401 page of a proxy", html("<html>Unauthorized</html>", 401)),
            Arguments.of("a 503", problem(503, "service_unavailable")),
        )

        @JvmStatic
        fun sessionsAgainstTheContract(): List<Arguments> = listOf(
            Arguments.of("another token type", """{"accessToken":"a","tokenType":"bearer","expiresIn":900,"refreshToken":"r"}"""),
            Arguments.of("no token type", """{"accessToken":"a","expiresIn":900,"refreshToken":"r"}"""),
            Arguments.of("expiresIn 0", """{"accessToken":"a","tokenType":"Bearer","expiresIn":0,"refreshToken":"r"}"""),
            Arguments.of("expiresIn as text", """{"accessToken":"a","tokenType":"Bearer","expiresIn":"900","refreshToken":"r"}"""),
            Arguments.of("an empty access token", """{"accessToken":"","tokenType":"Bearer","expiresIn":900,"refreshToken":"r"}"""),
            Arguments.of("an empty refresh token", """{"accessToken":"a","tokenType":"Bearer","expiresIn":900,"refreshToken":""}"""),
            Arguments.of("no JSON object", """["a"]"""),
        )
    }
}
