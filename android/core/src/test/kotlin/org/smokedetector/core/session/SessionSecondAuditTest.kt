package org.smokedetector.core.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.smokedetector.core.api.createApi
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.RecordingLogger
import org.smokedetector.core.testing.comesFromStorage
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.networkError
import org.smokedetector.core.testing.noContent
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.refreshTokenSent
import org.smokedetector.core.testing.sessionAnswer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Findings of the second audit of the Android core (Sonnet and Copilot), about the session. Not ported from a web test.
// The rules are in the KDoc of Session (HLD §6.4).

class SessionSecondAuditTest {
    private val server = FakeServer()
    private val tokenStore = MemoryTokenStore()
    private val flags = MemoryDeviceFlags()
    private val anna = LogInRequest("anna@example.org", "pw")

    @AfterEach
    fun closeServer() = server.close()

    private fun newSession(logger: CoreLogger = CoreLogger.NONE): Session =
        createSession(server.base, tokenStore, flags, logger = logger)

    // Finding 1.
    @Test
    fun `FR-ACC-05 a login adopted while the start delivers an owed logout is left alone, and its token is never sent to logout`() = realTime {
        flags.owed = true
        tokenStore.token = "refresh-1"
        val loggedOut = CopyOnWriteArrayList<String?>()
        server.on("POST", "/auth/logout") {
            loggedOut += it.refreshTokenSent()
            noContent()
        }
        server.on("POST", "/auth/login") { sessionAnswer("access-2", "refresh-2") }
        val session = newSession()
        val checked = CompletableDeferred<Unit>()
        val loggedIn = CompletableDeferred<Unit>()
        // The start has read "a logout is owed" and not yet read the token it is owed for: the user logs in right then.
        flags.afterNextRead = {
            checked.complete(Unit)
            withTimeout(10_000) { loggedIn.await() }
        }

        val starting = async(Dispatchers.IO) { runCatching { session.restore() } }
        withTimeout(10_000) { checked.await() }
        session.logIn(anna)
        loggedIn.complete(Unit)
        starting.await().exceptionOrNull()?.let { if (it is NotImplementedError) throw it }

        assertTrue(loggedOut.none { it == "refresh-2" }, "the new login's token went to /auth/logout: $loggedOut")
        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("access-2", session.accessToken())
        assertEquals("refresh-2", tokenStore.token)
    }

    // Finding 3. Decided: the note of the owed logout is cleared before the new token is written, and a note that cannot
    // be cleared makes the login fail. Why: a note that stays set next to the new token would make the next refresh sign
    // the new login out here and the next start send the new token to /auth/logout. Failing leaves the device as it
    // was (the old token for the owed logout), and the user can simply log in again.
    @Test
    fun `FR-ACC-04 a login over an owed logout whose note cannot be cleared fails, and later never logs the new login out`() = realTime {
        val loggedOut = CopyOnWriteArrayList<String?>()
        val refreshed = CopyOnWriteArrayList<String?>()
        server.on("POST", "/auth/logout") {
            loggedOut += it.refreshTokenSent()
            noContent()
        }
        server.on("POST", "/auth/refresh") {
            refreshed += it.refreshTokenSent()
            sessionAnswer("access-3", "refresh-3")
        }
        server.on("POST", "/auth/login") { sessionAnswer("access-2", "refresh-2") }
        flags.owed = true
        tokenStore.token = "refresh-1"
        flags.writeFails = 1
        val session = newSession()

        val failure = failure<Exception> { session.logIn(anna) }

        assertTrue(failure.comesFromStorage(), "passed on: $failure")
        assertNotEquals(SessionStatus.SignedIn, session.status())
        assertNull(session.accessToken())
        assertEquals("refresh-1", tokenStore.token)
        assertTrue(flags.owed)

        // Later: the session and the next start deliver the owed logout of the old token, never anything of the new one.
        session.refresh()
        newSession().restore()
        assertTrue(loggedOut.none { it == "refresh-2" }, "the new login's token went to /auth/logout: $loggedOut")
        assertTrue(refreshed.none { it == "refresh-2" }, "the new login's token was refreshed: $refreshed")
        assertEquals(listOf<String?>("refresh-1"), loggedOut)
    }

    // Finding 4. Decided: the exception of a listener goes to the logger, by its class name only, and nowhere else.
    @Test
    fun `NFR-05 a listener that throws breaks neither a login, a refresh nor a logout`() = realTime {
        val logger = RecordingLogger()
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
        val loggedOut = AtomicInteger()
        server.on("POST", "/auth/logout") {
            loggedOut.incrementAndGet()
            networkError()
        }
        val session = newSession(logger)
        val heard = CopyOnWriteArrayList<SessionStatus>()
        session.onChange { throw IllegalStateException("listener-secret access-1") }
        session.onChange { heard += it }
        session.onUserChange { throw IllegalArgumentException("listener-secret") }

        session.logIn(anna)
        assertEquals(SessionStatus.SignedIn, session.status())
        assertEquals("refresh-1", tokenStore.token)

        session.logOut()
        assertEquals(SessionStatus.SignedOut, session.status())
        assertEquals(1, loggedOut.get())
        assertTrue(flags.owed)

        flags.owed = false
        tokenStore.token = "refresh-1"
        assertTrue(newSession(logger).also { it.onChange { throw IllegalStateException("listener-secret") } }.refresh())

        assertEquals(listOf(SessionStatus.SignedIn, SessionStatus.SignedOut), heard)
        assertTrue(logger.lines.any { it.contains("IllegalStateException") }, "not logged: ${logger.lines}")
        assertTrue(logger.lines.none { it.contains("listener-secret") || it.contains("access-1") }, "${logger.lines}")
    }

    // Finding 6.
    @Test
    fun `FR-ACC-05 a logout whose token cannot be read and whose note cannot be written still removes the token`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
        val session = newSession()
        session.logIn(anna)
        tokenStore.readFails = Int.MAX_VALUE
        flags.writeFails = Int.MAX_VALUE

        session.logOut()

        assertEquals(SessionStatus.SignedOut, session.status())
        assertNull(tokenStore.token, "the next start would sign the user in again")
        tokenStore.readFails = 0
        flags.writeFails = 0
        assertEquals(SessionStatus.SignedOut, newSession().restore())
        assertTrue(server.received.none { it.path.endsWith("/auth/refresh") })
    }

    // Finding 7. Decided: the seam is the next request of the API (`Session.writeHeldToken`, called before each one). Why:
    // it is what happens next in a running app, it needs no timer of the session's own, and it is testable without
    // waiting. A retry by a timer would need a scope and a clock in the session only for this.
    @Test
    fun `NFR-06 a rotated token the store could not take is written at the next request of the app`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
        val asked = AtomicInteger()
        server.on("GET", "/me/dashboard") {
            asked.incrementAndGet()
            json("""{"today":{},"progress":{}}""")
        }
        val session = newSession()
        session.logIn(anna)
        tokenStore.writeFails = 1
        assertTrue(session.refresh())
        assertEquals("refresh-1", tokenStore.token)

        createApi(server.base, session).get("/me/dashboard")

        assertEquals(1, asked.get())
        assertEquals("refresh-2", tokenStore.token)
    }

    @Test
    fun `NFR-06 a store that still cannot take the held token does not stop the request`() = realTime {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        server.on("POST", "/auth/refresh") { sessionAnswer("access-2", "refresh-2") }
        server.on("GET", "/me/dashboard") { json("""{"today":{},"progress":{}}""") }
        val session = newSession()
        session.logIn(anna)
        tokenStore.writeFails = 2
        assertTrue(session.refresh())

        createApi(server.base, session).get("/me/dashboard")

        // Tried (and failed), and the request went out all the same. The next one writes it.
        assertEquals(0, tokenStore.writeFails)
        createApi(server.base, session).get("/me/dashboard")
        assertEquals("refresh-2", tokenStore.token)
    }
}
