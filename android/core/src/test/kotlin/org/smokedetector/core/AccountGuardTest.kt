package org.smokedetector.core

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.smokedetector.core.api.WrongAccountError
import org.smokedetector.core.session.userIdOfToken
import org.smokedetector.core.testing.FakeServer
import org.smokedetector.core.testing.MemoryDeviceFlags
import org.smokedetector.core.testing.MemoryTokenStore
import org.smokedetector.core.testing.base64
import org.smokedetector.core.testing.base64Url
import org.smokedetector.core.testing.failure
import org.smokedetector.core.testing.json
import org.smokedetector.core.testing.problem
import org.smokedetector.core.testing.realTime
import org.smokedetector.core.testing.sessionAnswer
import org.smokedetector.core.testing.tokenFor
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Whose token the session holds, and the guard that keeps one account's requests from going out with another
// account's token (HLD §6.1, §6.2; NFR-03). Ported from web/src/app/account-guard.test.ts, one test for each test there
// and in the same order.

private const val ANNA = "0193a000-0000-7000-8000-00000000000a"
private const val BOB = "0193a000-0000-7000-8000-00000000000b"

/** `Dashboard` of the contract is not needed here: the guard is about who asks, not what comes back. */
private const val DASHBOARD = """{"today":{},"progress":{}}"""

class AccountGuardTest {
    @Nested
    inner class `whose token it is` {
        @Test
        fun `NFR-03 reads the user from the payload of the token`() {
            assertEquals(ANNA, userIdOfToken(tokenFor(ANNA)))
        }

        @ParameterizedTest(name = "NFR-03 {0} names nobody")
        @MethodSource("org.smokedetector.core.AccountGuardTest#tokensOfNobody")
        fun `NFR-03 a token names nobody`(what: String, token: String?) {
            assertNull(userIdOfToken(token), what)
        }

        @Test
        fun `NFR-03 a payload with characters outside ASCII is read as UTF-8`() {
            val payload = base64Url("""{"sub":"ä-1","name":"Zoë"}""")

            assertEquals("ä-1", userIdOfToken("a.$payload.c"))
        }

        @Test
        fun `NFR-03 the session says whose token it holds, and tells when that changes`() = realTime {
            FakeServer().use { server ->
                val services = createServices(server.base, MemoryTokenStore("refresh-1"), MemoryDeviceFlags())
                val heard = CopyOnWriteArrayList<String?>()
                services.session.onUserChange { heard += it }
                assertNull(services.session.userId())

                server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(ANNA), "refresh-2") }
                services.session.restore()
                assertEquals(ANNA, services.session.userId())

                // The same user again is no change.
                services.session.refresh()
                server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(BOB), "refresh-3") }
                services.session.refresh()

                assertEquals(BOB, services.session.userId())
                assertEquals(listOf<String?>(ANNA, BOB), heard)
            }
        }
    }

    @Nested
    inner class `the API of one account` {
        private val server = FakeServer()

        @AfterEach
        fun closeServer() = server.close()

        private fun services() = createServices(server.base, MemoryTokenStore("refresh-1"), MemoryDeviceFlags())

        @Test
        fun `NFR-03 sends with the token of that account`() = realTime {
            val services = services()
            var authorization: String? = null
            server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(ANNA), "refresh-2") }
            server.on("GET", "/me/dashboard") {
                authorization = it.header("Authorization")
                json(DASHBOARD)
            }
            services.session.restore()

            services.apiFor(ANNA).get("/me/dashboard")

            assertEquals("Bearer ${tokenFor(ANNA)}", authorization)
        }

        @Test
        fun `NFR-03 sends nothing with the token of somebody else`() = realTime {
            val services = services()
            server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(BOB), "refresh-2") }
            services.session.restore()

            // No handler for the dashboard: a request would fail the test in close().
            failure<WrongAccountError> { services.apiFor(ANNA).get("/me/dashboard") }
        }

        @Test
        fun `NFR-03 a token that becomes somebody else's while a request is renewed is not used for the second try`() = realTime {
            // On a phone this is another account signing in on this device while the request is out; the fake server
            // plays it by answering the renewal with Bob's token.
            val services = services()
            val seen = CopyOnWriteArrayList<String?>()
            server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(ANNA), "refresh-2") }
            server.on("POST", "/logs/sync") {
                seen += it.header("Authorization")
                // Anna's token is not good any more.
                problem(401, "unauthorized")
            }
            services.session.restore()
            // The renewal answers with Bob's token.
            server.on("POST", "/auth/refresh") { sessionAnswer(tokenFor(BOB), "refresh-3") }

            failure<WrongAccountError> {
                services.apiFor(ANNA).post(
                    "/logs/sync",
                    body = buildJsonObject {
                        put(
                            "items",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("id", "0193a000-0000-7000-8000-0000000000aa")
                                        put("smokedAt", "2026-12-02T08:00:00Z")
                                        put("productType", "cigarette")
                                        put("count", 1)
                                    },
                                )
                            },
                        )
                    },
                )
            }

            // Once, with Anna's token. Never with Bob's.
            assertEquals(listOf<String?>("Bearer ${tokenFor(ANNA)}"), seen)
        }

        @Test
        fun `NFR-03 a token that names nobody is not held back`() = realTime {
            val services = services()
            val asked = AtomicInteger()
            server.on("POST", "/auth/refresh") { sessionAnswer("access-1", "refresh-2") }
            server.on("GET", "/me/dashboard") {
                asked.incrementAndGet()
                json(DASHBOARD)
            }
            services.session.restore()

            services.apiFor(ANNA).get("/me/dashboard")

            assertEquals(1, asked.get())
        }
    }

    companion object {
        @JvmStatic
        fun tokensOfNobody(): List<Arguments> = listOf(
            Arguments.of("no token", null),
            Arguments.of("an empty token", ""),
            Arguments.of("a token that is no JWT", "access-1"),
            Arguments.of("a payload that is no base64url", "a.%%%.c"),
            Arguments.of("a payload that is no JSON", "a.${base64("not json")}.c"),
            Arguments.of("a payload that is no object", "a.${base64("\"text\"")}.c"),
            Arguments.of("a payload without a subject", "a.${base64("""{"iat":1}""")}.c"),
            Arguments.of("a subject that is no text", "a.${base64("""{"sub":7}""")}.c"),
            Arguments.of("an empty subject", "a.${base64("""{"sub":""}""")}.c"),
        )
    }
}
