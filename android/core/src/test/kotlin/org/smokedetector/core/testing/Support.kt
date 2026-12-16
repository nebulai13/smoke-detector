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

/** What a broken store throws (the Android keystore is locked, the disk is full). */
class StorageBroken(what: String) : java.io.IOException("The device storage failed: $what")

/**
 * The refresh token store of the device, in memory. Notes every write, to check what was ever stored. Each
 * operation can be made to fail: set [readFails], [writeFails] or [clearFails] to the number of calls that throw
 * [StorageBroken] (`Int.MAX_VALUE`: all of them).
 */
class MemoryTokenStore(initial: String? = null) : TokenStore {
    @Volatile
    var token: String? = initial

    /** Every value written successfully, in order. */
    val written = CopyOnWriteArrayList<String>()

    @Volatile var readFails = 0
    @Volatile var writeFails = 0
    @Volatile var clearFails = 0

    /** Runs once at the next read, before it reads: lets a test hold the read and act in between. */
    @Volatile var onNextRead: (suspend () -> Unit)? = null

    override suspend fun read(): String? {
        onNextRead?.let { hook -> onNextRead = null; hook() }
        if (readFails > 0) { readFails--; throw StorageBroken("read") }
        return token
    }

    override suspend fun write(refreshToken: String) {
        if (writeFails > 0) { writeFails--; throw StorageBroken("write") }
        written += refreshToken
        token = refreshToken
    }

    override suspend fun clear() {
        if (clearFails > 0) { clearFails--; throw StorageBroken("clear") }
        token = null
    }
}

/**
 * The flags of the device, in memory. Shared by the sessions of one "device" in a test, like `localStorage`. Reading or
 * writing can be made to fail like [MemoryTokenStore].
 */
class MemoryDeviceFlags(owed: Boolean = false) : DeviceFlags {
    @Volatile
    var owed: Boolean = owed

    @Volatile var readFails = 0
    @Volatile var writeFails = 0

    /** Runs once at the next read, after the flag was read: lets a test act between the check and what follows it. */
    @Volatile var afterNextRead: (suspend () -> Unit)? = null

    override suspend fun logoutOwed(): Boolean {
        if (readFails > 0) { readFails--; throw StorageBroken("read flag") }
        val read = owed
        afterNextRead?.let { hook -> afterNextRead = null; hook() }
        return read
    }

    override suspend fun setLogoutOwed(owed: Boolean) {
        if (writeFails > 0) { writeFails--; throw StorageBroken("write flag") }
        this.owed = owed
    }
}

/** True when this is a [StorageBroken] or has one in its chain of causes: "the error is passed on", wrapped or not. */
fun Throwable.comesFromStorage(): Boolean = generateSequence(this) { it.cause }.take(10).any { it is StorageBroken }

/** A clock in milliseconds that only moves when the test moves it. */
class FakeClock(start: Long = 1_000_000L) {
    private val now = java.util.concurrent.atomic.AtomicLong(start)

    fun advance(millis: Long) {
        now.addAndGet(millis)
    }

    fun millis(): Long = now.get()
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
