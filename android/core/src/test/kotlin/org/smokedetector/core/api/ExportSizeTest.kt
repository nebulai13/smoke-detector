package org.smokedetector.core.api

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.smokedetector.core.session.LogInRequest
import org.smokedetector.core.session.createSession
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.html
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.sessionAnswer

// The data export (FR-ACC-07, GDPR Art. 20) is the one answer of the contract that can be large: a user's logs of years.
// The core reads at most MAX_ANSWER_BYTES (1 MiB) of any answer; `GET /me/export` alone may be read up to
// MAX_EXPORT_BYTES (16 MiB), through `Api.downloadExport()`, which hands on the very bytes the server sent. Written by the
// builder of the core (not ported from the web: the browser has no such limit); adapted to the raw call after the final
// audit of slice 4 (J5).

class ExportSizeTest {
    private val server = FakeServer()

    @AfterEach
    fun closeServer() = server.close()

    private suspend fun signedInApi(): Api {
        server.on("POST", "/auth/login") { sessionAnswer("access-1", "refresh-1") }
        val session = createSession(server.base, MemoryTokenStore(), MemoryDeviceFlags())
        session.logIn(LogInRequest("anna@example.org", "pw"))

        return createApi(server.base, session)
    }

    /** A JSON object of about [bytes] bytes. */
    private fun bigJson(bytes: Int): String = "{\"padding\":\"" + "a".repeat(bytes) + "\"}"

    @Test
    fun `FR-ACC-07 a data export of 3 MiB is read whole, as the very bytes the server sent`() = realTime {
        val body = bigJson(3 * (1 shl 20))
        server.on("GET", "/me/export") { json(body) }
        val api = signedInApi()

        val export = api.downloadExport()

        assertArrayEquals(body.toByteArray(Charsets.UTF_8), export)
    }

    @Test
    fun `FR-ACC-07 an export that is no JSON object is refused`() = realTime {
        server.on("GET", "/me/export") { html("<html>Log in to the Wi-Fi</html>", 200) }
        val api = signedInApi()

        val failure = failure<ApiProblem> { api.downloadExport() }

        assertEquals("unexpected_response", failure.type)
    }

    @Test
    fun `NFR-05 an answer of 3 MiB of any other call is still refused`() = realTime {
        server.on("GET", "/me") { json(bigJson(3 * (1 shl 20))) }
        val api = signedInApi()

        val failure = failure<ApiProblem> { api.get("/me") }

        assertEquals("unexpected_response", failure.type)
    }

    @Test
    fun `NFR-05 a data export over 16 MiB is refused`() = realTime {
        server.on("GET", "/me/export") { json(bigJson((MAX_EXPORT_BYTES + 16).toInt())) }
        val api = signedInApi()

        val failure = failure<ApiProblem> { api.downloadExport() }

        assertEquals("unexpected_response", failure.type)
    }
}
