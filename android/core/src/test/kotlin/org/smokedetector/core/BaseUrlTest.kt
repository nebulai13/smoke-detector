package org.smokedetector.core

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.smokedetector.core.api.createApi
import org.smokedetector.core.session.createSession
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore

// Finding 5 of the second audit (NFR-05: HTTPS only). The session, the API and the services refuse a base URL that is
// not https when they are made, except plain http to the loopback and to the emulator's host (10.0.2.2), which the
// tests and the development server use. Nothing is sent in these tests.

class BaseUrlTest {
    private fun session(baseUrl: String) = createSession(baseUrl, MemoryTokenStore(), MemoryDeviceFlags())

    @ParameterizedTest(name = "NFR-05 {0} is taken")
    @ValueSource(
        strings = [
            "https://smoke-detector.witch13.org/api/v1",
            "https://smoke-detector.witch13.org/api/v1/",
            "http://localhost/api/v1",
            "http://localhost:8080/api/v1",
            "http://127.0.0.1/api/v1",
            "http://127.0.0.1:41234/api/v1",
            "http://10.0.2.2:8080/api/v1",
        ],
    )
    fun `NFR-05 https and the local development addresses are taken`(baseUrl: String) {
        val session = session(baseUrl)
        createApi(baseUrl, session)
        createServices(baseUrl, MemoryTokenStore(), MemoryDeviceFlags())
    }

    @ParameterizedTest(name = "NFR-05 {0} is refused")
    @ValueSource(
        strings = [
            "http://smoke-detector.witch13.org/api/v1",
            "http://localhost.evil.example/api/v1",
            "http://127.0.0.1.evil.example/api/v1",
            "http://10.0.2.2.evil.example/api/v1",
            "http://evil.example/localhost",
            "http://user@evil.example/api/v1",
            "http://10.0.2.3/api/v1",
            "ftp://smoke-detector.witch13.org/api/v1",
            "smoke-detector.witch13.org/api/v1",
            "",
        ],
    )
    fun `NFR-05 a base URL that is not https is refused when the object is made`(baseUrl: String) {
        val valid = session("https://smoke-detector.witch13.org/api/v1")

        assertThrows(IllegalArgumentException::class.java) { session(baseUrl) }
        assertThrows(IllegalArgumentException::class.java) { createApi(baseUrl, valid) }
        assertThrows(IllegalArgumentException::class.java) { createServices(baseUrl, MemoryTokenStore(), MemoryDeviceFlags()) }
    }
}
