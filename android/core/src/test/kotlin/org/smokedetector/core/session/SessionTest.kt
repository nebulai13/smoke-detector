package org.smokedetector.core.session

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.Gate
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.RecordingLogger
import org.smokedetector.core.testing.eventually
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.hang
import org.smokedetector.core.testing.networkError
import org.smokedetector.core.testing.noContent
import org.smokedetector.core.testing.parse
import org.smokedetector.core.testing.problem
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.refreshTokenSent
import org.smokedetector.core.testing.sessionAnswer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.JsonPrimitive

// The session of the app (HLD §6 "Token storage", §6.1, NFR-05, NFR-06), ported from
// web/src/core/session/session.test.ts, one test for each test there and in the same order.
//
// What is different on a native app: the refresh token is no cookie but a value the app keeps in its TokenStore and
// sends in the body ("refreshIn": "body" at login, {"refreshToken": …} for refresh and logout). The web tests that
// look at cookies look at the TokenStore and the request bodies here. "A device" is one MemoryTokenStore and one
// MemoryDeviceFlags: a new session over them is the next start of the app.

class SessionTest {
    private val server = FakeServer()
    private val tokenStore = MemoryTokenStore()
    private val flags = MemoryDeviceFlags()

    @AfterEach
    fun closeServer() = server.close()

    /** The next start of the app on the same device. */
    private fun newSession(timeoutMs: Long = DEFAULT_TIMEOUT_MS, logger: CoreLogger = CoreLogger.NONE): Session =
        createSession(server.base, tokenStore, flags, timeoutMs = timeoutMs, logger = logger)

    private val anna = LogInRequest("anna@example.org", "pw")

    @Test
    fun `NFR-05 is unknown until it was restored, and nobody is signed in`() {
        val session = newSession()

        assertEquals(SessionStatus.Unknown, session.status())
        assertNull(session.accessToken())
    }

    @Test
    fun `NFR-05 restores the session from the stored refresh token when the app starts`() = realTime {
        tokenStore.token = "refresh-1"
        server.on("POST", "/auth/refresh") { sessionAnswer("access-1", "refresh-2") }
        val session = newSession()

        assertEquals(SessionStatus.SignedIn, session.restore())

        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-1", session.accessToken())
        // The stored refresh token is the whole request, in the body; the one of the answer replaces it.
        assertEquals(listOf("/api/v1/auth/refresh"), server.received.map { it.path })
        assertEquals(parse("""{"refreshToken":"refresh-1"}"""), server.received.single().json)
        assertEquals("refresh-2", tokenStore.token)
    }

    @Test
    fun `NFR-05 without a valid stored refresh token the user is signed out`() = realTime {
        tokenStore.token = "refresh-expired"
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
        val session = newSession()

        assertEquals(SessionStatus.SignedOut, session.restore())

        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
        assertNull(tokenStore.token)
    }

    @Test
    fun `NFR-03 without a connection the session stays unknown, so the app can work offline and try again`() = realTime {
        tokenStore.token = "refresh-1"
        server.on("POST", "/auth/refresh") { networkError() }
        val session = newSession()

        failure<NetworkError> { session.restore() }

        assertEquals(SessionStatus.Unknown, session.status())
        // Kept for the next try.
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `FR-ACC-04 logs in with the refresh token in the body, keeps it in the token store and the access token in memory only`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()

        session.logIn(LogInRequest("anna@example.org", "correct horse battery staple", deviceLabel = "Pixel 8"))

        assertEquals(
            parse("""{"email":"anna@example.org","password":"correct horse battery staple","deviceLabel":"Pixel 8","refreshIn":"body"}"""),
            server.received.single().json,
        )
        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-1", session.accessToken())
        // Only the refresh token is written to the device; the access token never is, and no flag is set.
        assertEquals(listOf("refresh-1"), tokenStore.written)
        assertFalse(flags.owed)
    }

    @Test
    fun `FR-ACC-04 a device label that was not given is not sent`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()

        session.logIn(anna)

        assertEquals(parse("""{"email":"anna@example.org","password":"pw","refreshIn":"body"}"""), server.received.single().json)
    }

    @Test
    fun `FR-ACC-04 a login that fails is passed on as the problem the server sent, and nobody is signed in`() = realTime {
        server.on("POST", "/auth/login") {
            problem(401, "invalid_credentials", mapOf("detail" to JsonPrimitive("The email address or the password is wrong.")))
        }
        val session = newSession()

        val failure = failure<ApiProblem> { session.logIn(LogInRequest("anna@example.org", "wrong")) }

        assertEquals(401, failure.status)
        assertEquals("invalid_credentials", failure.type)
        assertEquals("The email address or the password is wrong.", failure.detail)
        assertNotEquals(SessionStatus.SignedIn, session.status())
        assertNull(session.accessToken())
        assertNull(tokenStore.token)
    }

    @Test
    fun `FR-ACC-03 confirming the e-mail address signs the user in with the session of the answer`() = realTime {
        server.on("POST", "/auth/verify-email") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()
        val statuses = CopyOnWriteArrayList<SessionStatus>()
        session.onChange { statuses += it }

        session.verifyEmail(VerifyEmailRequest(token = "the-token-of-the-link", password = " correct horse "))

        // The password as it was typed, no device label that was not given, the refresh token in the body.
        assertEquals(
            parse("""{"token":"the-token-of-the-link","password":" correct horse ","refreshIn":"body"}"""),
            server.received.single().json,
        )
        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-1", session.accessToken())
        assertEquals(listOf(SessionStatus.SignedIn), statuses)
        assertEquals(listOf("refresh-1"), tokenStore.written)
    }

    @Test
    fun `FR-ACC-03 a confirmation the server refuses is passed on as its problem, and nobody is signed in`() = realTime {
        server.on("POST", "/auth/verify-email") { problem(401, "invalid_credentials") }
        val session = newSession()

        val failure = failure<ApiProblem> { session.verifyEmail(VerifyEmailRequest("the-token-of-the-link", "a wrong one")) }

        assertEquals(401, failure.status)
        assertEquals("invalid_credentials", failure.type)
        assertNotEquals(SessionStatus.SignedIn, session.status())
        assertNull(session.accessToken())
        assertNull(tokenStore.token)
    }

    @Test
    fun `FR-ACC-03 a confirmation takes the place of a logout that was still to be delivered, like a login`() = realTime {
        flags.owed = true
        tokenStore.token = "refresh-old"
        server.on("POST", "/auth/verify-email") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()

        session.verifyEmail(VerifyEmailRequest("the-token-of-the-link", "correct horse battery"))

        // The answer replaced the refresh token the logout was owed for.
        assertEquals(SessionStatus.SignedIn, session.status())
        assertFalse(flags.owed)
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `NFR-05 a refresh replaces the access token`() = realTime {
        tokenStore.token = "refresh-1"
        val answers = ArrayDeque(listOf(sessionAnswer("access-1", "refresh-2"), sessionAnswer("access-2", "refresh-3")))
        server.on("POST", "/auth/refresh") { synchronized(answers) { answers.removeFirst() } }
        val session = newSession()
        session.restore()

        assertTrue(session.refresh())

        assertEquals("access-2", session.accessToken())
    }

    @Test
    fun `NFR-05 refreshes that are asked for at the same moment are one request`() = realTime {
        tokenStore.token = "refresh-1"
        val calls = AtomicInteger()
        server.on("POST", "/auth/refresh") {
            val number = calls.incrementAndGet()
            Thread.sleep(100)
            sessionAnswer("access-$number", "refresh-${number + 1}")
        }
        val session = newSession()

        val results = List(3) { async { session.refresh() } }.awaitAll()

        assertEquals(listOf(true, true, true), results)
        assertEquals(1, calls.get())
        assertEquals("access-1", session.accessToken())
    }

    @Test
    fun `NFR-05 a refresh the server refuses signs the user out`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()
        session.logIn(anna)
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }

        assertFalse(session.refresh())

        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
    }

    @Test
    fun `NFR-03 a refresh that fails for lack of a connection keeps the user signed in`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = newSession()
        session.logIn(anna)
        server.on("POST", "/auth/refresh") { networkError() }

        failure<NetworkError> { session.refresh() }

        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-1", session.accessToken())
        assertEquals("refresh-1", tokenStore.token)
    }

    @Test
    fun `FR-ACC-05 logging out tells the server and forgets the access token`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { noContent() }
        val session = newSession()
        session.logIn(anna)

        session.logOut()

        // Adapted: the web test checks that both requests let the browser handle the cookie. Here the logout presents
        // the refresh token of the login in its body, and the device forgets it once the server took the logout.
        assertEquals(listOf("/api/v1/auth/login", "/api/v1/auth/logout"), server.received.map { it.path })
        assertEquals(parse("""{"refreshToken":"refresh-1"}"""), server.received.last().json)
        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
        assertNull(tokenStore.token)
        assertFalse(flags.owed)
    }

    @Test
    fun `FR-ACC-05 logging out works without a connection, this device forgets the token all the same`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { networkError() }
        val session = newSession()
        session.logIn(anna)

        session.logOut()

        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(session.accessToken())
    }

    @Test
    fun `tells its listeners when the status changes, and only then`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
        server.on("POST", "/auth/logout") { noContent() }
        val session = newSession()
        val seen = CopyOnWriteArrayList<SessionStatus>()
        val unsubscribe = session.onChange { seen += it }

        session.logIn(anna)
        // A new token is no new status.
        session.refresh()
        session.logOut()
        unsubscribe()
        session.logIn(anna)

        assertEquals(listOf(SessionStatus.SignedIn, SessionStatus.SignedOut), seen)
    }

    @Test
    fun `FR-ACC-05 a logout that could not reach the server is delivered at the next start, and the user stays signed out`() = realTime {
        val calls = CopyOnWriteArrayList<String>()
        val online = java.util.concurrent.atomic.AtomicBoolean(false)
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") {
            calls += "logout ${it.refreshTokenSent()}"
            if (online.get()) noContent() else networkError()
        }
        // The refresh token is still good on the server: a refresh would sign the user in again.
        server.on("POST", "/auth/refresh") {
            calls += "refresh"
            sessionAnswer("access-1", "refresh-2")
        }
        val session = newSession()
        session.logIn(anna)
        session.logOut()

        // The next start of the app, still without a connection: signed out, and no refresh is tried.
        val stillOffline = newSession()
        assertEquals(SessionStatus.SignedOut, stillOffline.restore())
        assertEquals(listOf("logout refresh-1", "logout refresh-1"), calls)

        // The start after that, online: the logout is delivered first, and that is all.
        online.set(true)
        val backOnline = newSession()
        assertEquals(SessionStatus.SignedOut, backOnline.restore())
        assertEquals(listOf("logout refresh-1", "logout refresh-1", "logout refresh-1"), calls)
        assertNull(backOnline.accessToken())

        // Nothing is owed any more, and nothing is stored: a later start is signed out without asking (the web app asks
        // the server here, because only the server knows whether its cookie is still good).
        assertEquals(SessionStatus.SignedOut, newSession().restore())
        assertEquals(listOf("logout refresh-1", "logout refresh-1", "logout refresh-1"), calls)
        // What was kept on the device in between was the refresh token, for the logout, and never the access token.
        assertEquals(listOf("refresh-1"), tokenStore.written)
        assertNull(tokenStore.token)
        assertFalse(flags.owed)
    }

    @Test
    fun `FR-ACC-05 a logout that reached the server leaves nothing to deliver`() = realTime {
        val calls = CopyOnWriteArrayList<String>()
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") {
            calls += "logout"
            noContent()
        }
        server.on("POST", "/auth/refresh") {
            calls += "refresh"
            problem(401, "invalid_refresh_token")
        }
        val session = newSession()
        session.logIn(anna)
        session.logOut()

        // Adapted: with no refresh token left on the device, the next start asks nothing (the web app asks with
        // whatever cookie the browser may still have, and is refused).
        assertEquals(SessionStatus.SignedOut, newSession().restore())

        assertEquals(listOf("logout"), calls)
        assertFalse(flags.owed)
        assertNull(tokenStore.token)
    }

    @Test
    fun `FR-ACC-04 a new login takes the place of a logout that was still to be delivered`() = realTime {
        val calls = CopyOnWriteArrayList<String>()
        val logins = AtomicInteger()
        server.on("POST", "/auth/login") {
            val number = logins.incrementAndGet()
            sessionAnswer("access-$number", "refresh-$number")
        }
        server.on("POST", "/auth/logout") {
            calls += "logout ${it.refreshTokenSent()}"
            networkError()
        }
        server.on("POST", "/auth/refresh") {
            calls += "refresh ${it.refreshTokenSent()}"
            sessionAnswer("access-3", "refresh-3")
        }
        val session = newSession()
        session.logIn(anna)
        session.logOut()
        // The refresh token of the new login replaces the old one on the device.
        session.logIn(anna)

        assertEquals(SessionStatus.SignedIn, newSession().restore())

        // The next start must not log the new session out.
        assertEquals(listOf("logout refresh-1", "refresh refresh-2"), calls)
        assertFalse(flags.owed)
    }

    @Test
    fun `FR-ACC-05 a logout the server answered with a failure is still owed`() = realTime {
        val calls = CopyOnWriteArrayList<String>()
        val status = AtomicInteger(503)
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") {
            calls += "logout ${it.refreshTokenSent()}"
            status.get().let { code -> if (code == 204) noContent() else problem(code, if (code == 429) "rate_limited" else "service_unavailable") }
        }
        server.on("POST", "/auth/refresh") {
            calls += "refresh"
            sessionAnswer("access-1", "refresh-2")
        }
        val session = newSession()
        session.logIn(anna)
        // The server is down: it did not end the session.
        session.logOut()

        assertEquals(SessionStatus.SignedOut, newSession().restore())
        status.set(429)
        assertEquals(SessionStatus.SignedOut, newSession().restore())
        status.set(204)
        assertEquals(SessionStatus.SignedOut, newSession().restore())

        // Tried at every start until the server took it, and never a refresh in between.
        assertEquals(List(4) { "logout refresh-1" }, calls)
        assertFalse(flags.owed)
        assertNull(tokenStore.token)
    }

    @Test
    fun `FR-ACC-05 while a logout is owed, nothing renews the session`() = realTime {
        val refreshes = AtomicInteger()
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/logout") { networkError() }
        server.on("POST", "/auth/refresh") {
            refreshes.incrementAndGet()
            sessionAnswer("access-1", "refresh-2")
        }
        val session = newSession()
        session.logIn(anna)
        session.logOut()

        assertFalse(session.refresh())
        assertFalse(newSession().refresh())

        assertEquals(0, refreshes.get())
        assertEquals(SessionStatus.SignedOut, session.status())
    }

    // Dropped: "FR-ACC-05 a logout in one tab that is still owed signs the other tabs out too". An Android app has one
    // session object per process and no tabs that share a refresh cookie.

    @Test
    fun `NFR-03 a request that gets no answer in time is given up as a network error`() = realTime {
        tokenStore.token = "refresh-1"
        server.on("POST", "/auth/refresh") { hang() }
        // A refresh has a time limit of its own (SessionNativeTest), so both are short here.
        val session = createSession(server.base, tokenStore, flags, timeoutMs = 300, refreshTimeoutMs = 300)

        failure<NetworkError> { session.restore() }

        assertEquals(SessionStatus.Unknown, session.status())
    }

    @Nested
    inner class `a session that is over on the server (the account was deleted, FR-ACC-08)` {
        @Test
        fun `end forgets the token at once, tells the listeners, and sends nothing`() = realTime {
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            val session = newSession()
            session.logIn(anna)
            val seen = CopyOnWriteArrayList<SessionStatus>()
            session.onChange { seen += it }
            val before = session.generation()

            session.end()

            assertEquals(SessionStatus.SignedOut, session.status())
            assertNull(session.accessToken())
            assertNull(session.userId())
            assertEquals(listOf(SessionStatus.SignedOut), seen)
            // No logout: the server has no session left to end. And none is owed, or the next start would send one
            // for ever. The refresh token is of no use any more and leaves the device.
            assertEquals(listOf("/api/v1/auth/login"), server.received.map { it.path })
            assertFalse(flags.owed)
            assertNull(tokenStore.token)
            // What was sent before belongs to the session that is over.
            assertNotEquals(before, session.generation())
        }

        @Test
        fun `a new token that arrives after end does not sign anybody in again`() = realTime {
            val release = Gate()
            val asked = java.util.concurrent.atomic.AtomicBoolean(false)
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            server.on("POST", "/auth/refresh") {
                asked.set(true)
                release.await()
                sessionAnswer("access-2", "refresh-2")
            }
            val session = newSession()
            session.logIn(anna)
            val refreshing = async { runCatching { session.refresh() } }
            eventually { asked.get() }

            session.end()
            release.open()
            refreshing.await().exceptionOrNull()?.let { if (it is NotImplementedError) throw it }

            assertEquals(SessionStatus.SignedOut, session.status())
            assertNull(session.accessToken())
            // Nor is its refresh token kept.
            assertNull(tokenStore.token)
        }

        @Test
        fun `after end the next start owes no logout and asks nothing`() = realTime {
            // Adapted: the web test expects the next start to ask the server with its cookie (and no logout first). Here
            // end left no refresh token on the device, so there is nothing to ask with: signed out, nothing sent.
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            val session = newSession()
            session.logIn(anna)
            session.end()

            assertEquals(SessionStatus.SignedOut, newSession().restore())

            assertEquals(listOf("/api/v1/auth/login"), server.received.map { it.path })
        }
    }

    // New on a native app (NFR-06): the refresh token the app keeps itself.
    @Nested
    inner class `the refresh token on the device (NFR-06)` {
        @Test
        fun `NFR-06 without a stored refresh token the app starts signed out and asks nothing`() = realTime {
            val session = newSession()

            assertEquals(SessionStatus.SignedOut, session.restore())

            assertEquals(SessionStatus.SignedOut, session.status())
            assertTrue(server.received.isEmpty())
        }

        @Test
        fun `NFR-06 a rotated refresh token replaces the old one, and the next refresh presents the new one`() = realTime {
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

            assertTrue(session.refresh())
            assertTrue(session.refresh())

            assertEquals(listOf<String?>("refresh-1", "refresh-2"), presented)
            assertEquals(listOf("refresh-1", "refresh-2", "refresh-3"), tokenStore.written)
            assertEquals("refresh-3", tokenStore.token)
        }

        @Test
        fun `NFR-06 a refused renewal removes the refresh token from the device`() = realTime {
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }
            val session = newSession()
            session.logIn(anna)

            assertFalse(session.refresh())

            assertNull(tokenStore.token)
        }

        @Test
        fun `NFR-06 a renewal the server could not answer keeps the refresh token and the session`() = realTime {
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            server.on("POST", "/auth/refresh") { problem(503, "service_unavailable") }
            val session = newSession()
            session.logIn(anna)

            val failure = failure<ApiProblem> { session.refresh() }

            assertEquals(503, failure.status)
            assertEquals(SessionStatus.SignedIn, session.status())
            assertEquals("refresh-1", tokenStore.token)
        }

        @Test
        fun `NFR-06 a login answer without a refresh token is no session`() = realTime {
            // What the server answers in cookie mode: a native app could never renew such a session.
            server.on("POST", "/auth/login") { sessionAnswer("access-1", refreshToken = null) }
            val session = newSession()

            val failure = failure<ApiProblem> { session.logIn(anna) }

            assertEquals("unexpected_response", failure.type)
            assertNotEquals(SessionStatus.SignedIn, session.status())
            assertNull(session.accessToken())
            assertNull(tokenStore.token)
        }

        @Test
        fun `NFR-06 no token and no password is ever logged`() = realTime {
            val logger = RecordingLogger()
            server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
            server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
            server.on("POST", "/auth/logout") { problem(503, "service_unavailable") }
            val session = newSession(logger = logger)

            session.logIn(LogInRequest("anna@example.org", "secret-password"))
            session.refresh()
            server.on("POST", "/auth/refresh") { problem(503, "service_unavailable") }
            val failure = failure<ApiProblem> { session.refresh() }
            session.logOut()
            newSession(logger = logger).restore()

            val secrets = listOf("access-1", "access-2", "refresh-1", "refresh-2", "secret-password")
            val said = logger.lines + listOf(session.toString(), failure.toString(), failure.message.orEmpty())
            for (secret in secrets) {
                assertTrue(said.none { it.contains(secret) }, "\"$secret\" was written out: $said")
            }
        }
    }
}
