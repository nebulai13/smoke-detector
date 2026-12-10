package org.smokedetector.screens

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.mockwebserver.MockResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.smokedetector.core.logging.LogInput
import org.smokedetector.core.logging.ProductType
import org.smokedetector.core.session.SessionStatus
import org.smokedetector.screens.testing.Device
import org.smokedetector.screens.testing.LastAccountStoreThatFails
import org.smokedetector.screens.testing.json
import org.smokedetector.screens.testing.member
import org.smokedetector.screens.testing.networkError
import org.smokedetector.screens.testing.noContent
import org.smokedetector.screens.testing.problem
import org.smokedetector.screens.testing.requests
import org.smokedetector.screens.testing.screensTest
import org.smokedetector.screens.testing.sessionAnswer
import org.smokedetector.screens.testing.signedIn
import org.smokedetector.screens.testing.tokenFor

// Sending the waiting logs while the app is closed (FR-LOG-02, NFR-03, FR-ACC-04; HLD §5.1): what the app's WorkManager
// worker runs (`syncInBackground`), on the JVM with the fake server. No web test is its source (the web's background
// sync is the service worker's, which has no session of its own): these are new. The rule: the waiting logs of the
// account last signed in go out if and only if the stored session is that account's; nothing is shown, logged or
// changed on the device but what the session and the logbook change themselves.

class BackgroundSyncTest {
    private val me = member()

    /** The app was closed with [count] logs of [me] waiting; the stored refresh token renews to [owner]'s session. */
    private suspend fun Device.givenLogsWaiting(count: Int = 2, owner: String = me.id) {
        lastAccount.userId = me.id
        tokens.token = "refresh-1"
        server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(owner), "refresh-2") }
        repeat(count) { logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette)) }
    }

    /** `POST /logs/sync` answers each item with [status] (and [reason]). */
    private fun Device.givenTheSyncAnswers(status: String = "accepted", reason: String? = null) = server.on("POST", "/logs/sync") { request ->
        val items = request.json!!.jsonObject["items"] as JsonArray
        json(buildJsonObject {
            putJsonArray("results") {
                items.forEach { item ->
                    add(buildJsonObject {
                        put("id", item.jsonObject["id"]!!)
                        put("status", status)
                        if (reason != null) put("reason", reason)
                    })
                }
            }
            put("days", buildJsonArray {})
        })
    }

    private fun Device.givenTheSyncAnswers(answer: () -> MockResponse) = server.on("POST", "/logs/sync") { answer() }

    private suspend fun Device.run(): BackgroundSyncResult = syncInBackground(services, lastAccount, logbooks)

    @Test
    fun `FR-LOG-02 the waiting logs of the account last signed in go out with its own session`() = screensTest {
        givenLogsWaiting(2)
        givenTheSyncAnswers()

        assertEquals(BackgroundSyncResult.Done, run())

        val sent = server.requests("POST", "/logs/sync")
        assertEquals(2, sent.sumOf { (it.json!!.jsonObject["items"] as JsonArray).size })
        assertEquals(listOf("Bearer ${tokenFor(me.id)}"), sent.map { it.header("Authorization") }.distinct())
        assertEquals(0, logbooks.pendingOf(me.id))
        // The rotated refresh token is the core's to keep; the remembered account is left as it was.
        assertEquals("refresh-2", tokens.token)
        assertEquals(me.id, lastAccount.userId)
    }

    @Test
    fun `FR-LOG-02 without an account last signed in nothing is asked`() = screensTest {
        tokens.token = "refresh-1"

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(emptyList<Any>(), server.received.toList())
    }

    @Test
    fun `FR-LOG-02 a stored session of another account sends nothing of the remembered account`() = screensTest {
        givenLogsWaiting(2, owner = member().id)

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(0, server.requests("POST", "/logs/sync").size)
        assertEquals(2, logbooks.pendingOf(me.id))
    }

    @Test
    fun `NFR-03 without a connection the logs wait and the worker tries again later`() = screensTest {
        givenLogsWaiting(2)
        server.on("POST", "/auth/refresh") { networkError() }

        assertEquals(BackgroundSyncResult.Retry, run())

        assertEquals(2, logbooks.pendingOf(me.id))
        assertEquals("refresh-1", tokens.token)
        assertEquals(me.id, lastAccount.userId)
    }

    @Test
    fun `FR-LOG-02 a session the server ended sends nothing, and the device is left for the next start`() = screensTest {
        givenLogsWaiting(2)
        server.on("POST", "/auth/refresh") { problem(401, "invalid_refresh_token") }

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(0, server.requests("POST", "/logs/sync").size)
        assertEquals(SessionStatus.SignedOut, services.session.status())
        // Not the worker's to forget: the next start of the app does that.
        assertEquals(me.id, lastAccount.userId)
    }

    @Test
    fun `FR-ACC-04 a logout still owed is delivered, and nothing is sent after it`() = screensTest {
        givenLogsWaiting(2)
        flags.owed = true
        server.on("POST", "/auth/logout") { noContent() }

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(1, server.requests("POST", "/auth/logout").size)
        assertEquals(0, server.requests("POST", "/auth/refresh").size)
        assertEquals(0, server.requests("POST", "/logs/sync").size)
    }

    @Test
    fun `NFR-03 a sync whose connection breaks is tried again later`() = screensTest {
        givenLogsWaiting(2)
        givenTheSyncAnswers { networkError() }

        assertEquals(BackgroundSyncResult.Retry, run())

        assertEquals(2, logbooks.pendingOf(me.id))
    }

    @Test
    fun `NFR-03 a sync the server could not take is tried again later`() = screensTest {
        givenLogsWaiting(2)
        givenTheSyncAnswers { problem(503, "service_unavailable") }

        assertEquals(BackgroundSyncResult.Retry, run())

        assertEquals(2, logbooks.pendingOf(me.id))
    }

    @Test
    fun `FR-LOG-02 while the app runs its session is used as it is, without a renewal`() = screensTest {
        signedIn(me)
        givenTheSyncAnswers()
        logbooks.logbookFor(me.id).log(LogInput(ProductType.Cigarette))

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(1, server.requests("POST", "/auth/refresh").size)
        assertEquals(1, server.requests("POST", "/logs/sync").size)
        assertEquals(0, logbooks.pendingOf(me.id))
    }

    @Test
    fun `FR-LOG-07 logs the server refused are kept for the user, and the run is done`() = screensTest {
        givenLogsWaiting(1)
        givenTheSyncAnswers("rejected", "day_finalized")

        assertEquals(BackgroundSyncResult.Done, run())

        assertEquals(0, logbooks.pendingOf(me.id))
        assertEquals(1, logbooks.logbookFor(me.id).rejections().size)
    }

    @Test
    fun `FR-LOG-02 an account last signed in that cannot be read counts as none`() = screensTest {
        givenLogsWaiting(1)

        assertEquals(BackgroundSyncResult.Done, syncInBackground(services, LastAccountStoreThatFails(), logbooks))

        assertEquals(emptyList<Any>(), server.received.toList())
        assertFalse(logbooks.pendingOf(me.id) == 0)
    }
}
