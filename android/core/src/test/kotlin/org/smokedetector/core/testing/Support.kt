package org.smokedetector.core.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.fail
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.DeviceFlags
import org.smokedetector.core.session.TokenStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Runs a test that talks to the [FakeServer] in real time, with a time limit of 20 seconds.
 *
 * Not `runTest`: its virtual clock jumps ahead whenever the test waits, so a time limit inside the code under test
 * (a `withTimeout` around a real request) would fire at once while the real server is still answering.
 */
fun realTime(block: suspend CoroutineScope.() -> Unit) {
    runBlocking { withTimeout(20_000) { block() } }
}

/**
 * The failure [block] ends with, which must be a [T]. Anything else is thrown on as it is, so a test of something not
 * built yet fails with its `NotImplementedError`, not with a message about the wrong type.
 */
suspend inline fun <reified T : Throwable> failure(block: suspend () -> Any?): T {
    try {
        block()
    } catch (thrown: Throwable) {
        if (thrown is T) return thrown
        throw thrown
    }
    fail<Nothing>("Expected ${T::class.simpleName}, but nothing was thrown.")
}

/** Waits (up to 5 s) until [condition] holds: for what happens on the fake server's threads. */
suspend fun eventually(condition: () -> Boolean) {
    withTimeout(5_000) {
        while (!condition()) delay(5)
    }
}

/** The refresh token store of the device, in memory. Notes every write, to check what was ever stored. */
class MemoryTokenStore(initial: String? = null) : TokenStore {
    @Volatile
    var token: String? = initial

    /** Every value ever written, in order. */
    val written = CopyOnWriteArrayList<String>()

    override suspend fun read(): String? = token

    override suspend fun write(refreshToken: String) {
        written += refreshToken
        token = refreshToken
    }

    override suspend fun clear() {
        token = null
    }
}

/** The flags of the device, in memory. Shared by the sessions of one "device" in a test, like `localStorage`. */
class MemoryDeviceFlags(owed: Boolean = false) : DeviceFlags {
    @Volatile
    var owed: Boolean = owed

    override suspend fun logoutOwed(): Boolean = owed

    override suspend fun setLogoutOwed(owed: Boolean) {
        this.owed = owed
    }
}

/** A logger that keeps every line. */
class RecordingLogger : CoreLogger {
    val lines = CopyOnWriteArrayList<String>()

    override fun log(message: String) {
        lines += message
    }
}

/** An access token as the server makes it, for that user (its signature is none of the app's business). */
fun tokenFor(userId: String): String =
    "${base64Url("""{"typ":"JWT","alg":"HS256"}""")}.${base64Url("""{"sub":"$userId","iat":1,"exp":2}""")}.signature"

/** base64url without padding, of the UTF-8 bytes of [text]. */
fun base64Url(text: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

/** Plain base64 with padding, of the UTF-8 bytes of [text] (the web tests' `btoa`). */
fun base64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
