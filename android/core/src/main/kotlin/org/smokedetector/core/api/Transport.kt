package org.smokedetector.core.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.Connection
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.internal.http2.ConnectionShutdownException
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ProtocolException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// The one way the core talks HTTP (the web core's `send` in errors.ts): used by the API and by the session alike, so
// that both follow the same rules about redirects, cookies, caching, retries and time limits.

/**
 * An answer as the core uses it: the status, the headers and the whole body as the bytes the server sent (read inside
 * the time limit). [body] is the text of the bytes in the answer's charset, made when it is first asked for: the data
 * export is handed on as its bytes and never decoded.
 */
internal class Answer(val status: Int, val headers: Headers, val bytes: ByteArray, private val charset: java.nio.charset.Charset = Charsets.UTF_8) {
    val isSuccess: Boolean get() = status in 200..299

    val body: String by lazy { String(bytes, charset) }
}

/**
 * The client the core starts from when the app passes none. One for the whole process, so that every session and API
 * shares its connection pool and its threads. More requests to one host than OkHttp's default of 5 may be in the air:
 * a request that waits in OkHttp's queue would wait outside its own time limit.
 */
private val defaultHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder().dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 }).build()
}

/**
 * The client the core sends with, built on [base] (or a default one): whatever [base] says, it follows no redirect (a
 * 307/308 would replay a password, a refresh token or the access token to another address; a 3xx is
 * `unexpected_response`), keeps no cookie and no HTTP cache, and never sends a request a second time on its own once
 * it has gone out on a connection ([SendOnce]: the server may have acted on it already; the caller decides). The time
 * limit is set per call ([exchange]), so the limits of [base] for connecting, reading and writing are switched off here.
 *
 * OkHttp's `retryOnConnectionFailure` stays on, on purpose: switched off, it also stops OkHttp from trying the next
 * address of the host when a connection cannot be made at all (IPv6, then IPv4), and after one lost answer OkHttp marks
 * the address that worked as failed, so the next request would try only the other one. A connection that cannot be
 * made has sent nothing, so trying the next address is no repeat.
 */
internal fun coreHttpClient(base: OkHttpClient?): OkHttpClient = (base ?: defaultHttpClient).newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .cookieJar(CookieJar.NO_COOKIES)
    .cache(null)
    .retryOnConnectionFailure(true)
    .apply { if (networkInterceptors().none { it === SendOnce }) addNetworkInterceptor(SendOnce) }
    .connectTimeout(0, TimeUnit.MILLISECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .writeTimeout(0, TimeUnit.MILLISECONDS)
    .callTimeout(0, TimeUnit.MILLISECONDS)
    .build()

/** The mark of one request of the core, shared by OkHttp's attempts of it. */
private class SendMark {
    /** An attempt failed after it went out on a connection: the server may have it. */
    @Volatile
    var mayHaveReachedServer = false
}

/**
 * Lets OkHttp send a request a second time only when the first attempt cannot have reached the server, and stops every
 * other repeat (the caller decides about those; the session repeats a lost refresh on purpose, with its own rules).
 *
 * **Sent again (by OkHttp, at most as often as it tries):**
 * - an attempt whose connection could not be made (another address of the host is tried): this interceptor is not even
 *   reached, because OkHttp calls network interceptors only once a connection is made;
 * - an attempt on a pooled HTTP/1 connection that the server had already closed while it sat idle: before the request
 *   is written, a read with a time limit of 1 ms finds the end of the stream waiting, so the server cannot get any
 *   byte of it; OkHttp then fails it, retires the connection and sends the request on a fresh one;
 * - on HTTP/2, an attempt OkHttp reports as never started on the server: the connection was shut down before the stream
 *   was made (`ConnectionShutdownException`), or the server refused the stream (`REFUSED_STREAM`, which by RFC 9113
 *   means it did not process it);
 * - a request the server's own answer asks to repeat: OkHttp sends once more after a 408 and after a 503 with
 *   `Retry-After: 0` (no failure is involved, so nothing here stops it).
 *
 * **Never sent again:** an attempt that failed in any other way after it went out on a connection, also on a pooled
 * connection the server closes only after it read the request, and an answer that broke off. The second attempt fails
 * with a `ProtocolException`, the one failure OkHttp never repeats, and the caller gets a [NetworkError].
 */
private object SendOnce : Interceptor {
    /** The connections that have carried an exchange already: only those can have gone stale in the pool. */
    private val used: MutableSet<Connection> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    override fun intercept(chain: Interceptor.Chain): Response {
        val mark = chain.request().tag(SendMark::class.java) ?: return chain.proceed(chain.request())
        if (mark.mayHaveReachedServer) throw ProtocolException("The request is not sent a second time.")
        val connection = chain.connection()
        val staleBeforeSending = connection != null &&
            connection.protocol() != Protocol.HTTP_2 &&
            connection in used &&
            peerHasClosed(connection.socket())
        try {
            return chain.proceed(chain.request()).also { if (connection != null) used += connection }
        } catch (e: IOException) {
            if (!staleBeforeSending && !neverStartedOnServer(e)) mark.mayHaveReachedServer = true
            throw e
        }
    }

    private fun neverStartedOnServer(e: IOException): Boolean =
        e is ConnectionShutdownException || (e is StreamResetException && e.errorCode == ErrorCode.REFUSED_STREAM)

    /**
     * Whether the other side has closed an idle HTTP/1 connection: the end of the stream is waiting to be read. Waits
     * at most 1 ms. Between two exchanges nothing else may be waiting on an HTTP/1 connection; should a byte be there
     * all the same, the connection is broken anyway and its next answer fails to parse.
     */
    private fun peerHasClosed(socket: Socket): Boolean {
        val before = try {
            socket.soTimeout
        } catch (_: IOException) {
            return true
        }
        return try {
            socket.soTimeout = 1
            socket.getInputStream().read() == -1
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        } finally {
            try {
                socket.soTimeout = before
            } catch (_: IOException) {
                // Closed meanwhile: OkHttp finds out when it writes.
            }
        }
    }
}

private val JSON_MEDIA_TYPE = "application/json".toMediaType()

/** What every request of the core asks for: JSON, or a problem document. */
internal const val ACCEPT = "application/json, application/problem+json"

/** A JSON body. */
internal fun JsonElement.toBody(): RequestBody = toString().toRequestBody(JSON_MEDIA_TYPE)

/** The body of a POST without content (OkHttp wants one); it carries no media type, as the web core sends none. */
internal val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)

/**
 * Sends [request] once and waits for the whole answer, at most [timeoutMs] (NFR-03: a request that hangs counts as "no
 * connection", so a sync can never hold its lock for ever). No answer, a broken connection or the time limit is a
 * [NetworkError]. Cancelling the caller cancels the call. An answer body larger than [maxBytes] is not read: it is
 * `unexpected_response`.
 */
internal suspend fun OkHttpClient.exchange(request: Request, timeoutMs: Long, maxBytes: Long = MAX_ANSWER_BYTES): Answer {
    val call = newCall(request.newBuilder().tag(SendMark::class.java, SendMark()).build())
    // OkHttp's limit covers everything from the start of the call to the last byte of the body.
    call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
    // And a limit of our own around it, in case the call waits somewhere OkHttp's limit does not reach (its queue).
    val answer = withTimeoutOrNull(timeoutMs + OUTER_LIMIT_MARGIN_MS) { await(call, maxBytes) }
    if (answer == null) {
        call.cancel()
        throw NetworkError(IOException("The request got no answer in time."), NetworkError.Kind.TimedOut)
    }

    return answer
}

private const val OUTER_LIMIT_MARGIN_MS = 1_000L

private suspend fun await(call: Call, maxBytes: Long): Answer = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(networkError(e))
            }

            override fun onResponse(call: Call, response: Response) {
                // The body is read here, on OkHttp's thread and inside the call's time limit: an answer that stops
                // half-way is no answer.
                val answer = try {
                    response.use {
                        val bytes = readLimited(it, maxBytes) ?: return@use null
                        Answer(it.code, it.headers, bytes, it.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
                    }
                } catch (e: IOException) {
                    continuation.resumeWithException(networkError(e))
                    return
                }
                if (answer == null) {
                    // NFR-05: no answer of the contract comes near this size; reading it would only fill the memory.
                    continuation.resumeWithException(unexpectedResponse(response.code))
                    return
                }
                continuation.resume(answer)
            }
        },
    )
}

/** The body's bytes, `null` when it is larger than [maxBytes] (then at most that much plus one byte was read). */
private fun readLimited(response: Response, maxBytes: Long): ByteArray? {
    val body = response.body ?: return ByteArray(0)
    if (body.contentLength() > maxBytes) return null
    val source = body.source()
    if (source.request(maxBytes + 1)) return null

    return source.buffer.readByteArray()
}

/**
 * The API root the core may talk to (NFR-05: HTTPS only), without a trailing slash: `https://` with any host, or plain
 * `http://` to `localhost`, `127.0.0.1` or `10.0.2.2` (the emulator's name for the computer it runs on) for development
 * and the tests, each with or without a port. Anything else throws [IllegalArgumentException] when the object is made,
 * not when the first request would leave.
 */
internal fun checkedBaseUrl(baseUrl: String): String {
    val trimmed = baseUrl.trimEnd('/')
    val url = requireNotNull(trimmed.toHttpUrlOrNull()) { "The base URL is no http(s) URL." }
    val development = url.scheme == "http" && url.host in DEVELOPMENT_HOSTS && url.username.isEmpty() && url.password.isEmpty()
    require(url.isHttps || development) { "The base URL must be https (plain http only to localhost, 127.0.0.1 or 10.0.2.2)." }

    return trimmed
}

private val DEVELOPMENT_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

/**
 * What a failure of OkHttp means. Its call time limit ends a call with an `InterruptedIOException` ("timeout"); a
 * `SocketTimeoutException` is one too (the per-socket limits are off here, but a client passed in might bring its own
 * socket factory). Everything else is a connection that failed or broke before an answer came.
 */
private fun networkError(e: IOException): NetworkError =
    NetworkError(e, if (e is java.io.InterruptedIOException) NetworkError.Kind.TimedOut else NetworkError.Kind.ConnectionFailed)

/** An answer that is not what the contract says: the HTML of a proxy, a captive portal's 200, a redirect. */
internal fun unexpectedResponse(status: Int, retryAfterSeconds: Long? = null): ApiProblem =
    ApiProblem(status, "unexpected_response", "Unexpected response", retryAfterSeconds = retryAfterSeconds)

/** The JSON of a text, `null` when it is none. */
internal fun parseJsonOrNull(text: String): JsonElement? = try {
    Json.parseToJsonElement(text)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private val WHOLE_SECONDS = Regex("^\\d+$")

/**
 * Turns an answer that is no success into an [ApiProblem] (the web core's `problemFromResponse`): the problem document
 * of the server when the body is one (an object with a text `type` and a numeric `status`), `unexpected_response`
 * otherwise. The status is always the one of the HTTP answer. `Retry-After` is taken when it is a whole number of
 * seconds.
 */
internal fun problemFrom(answer: Answer): ApiProblem {
    val retryAfter = answer.headers["Retry-After"]?.trim()?.takeIf { WHOLE_SECONDS.matches(it) }?.toLongOrNull()
    val body = parseJsonOrNull(answer.body) as? JsonObject
    val type = body?.text("type")
    val status = (body?.get("status") as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.longOrNull ?: it.content.toDoubleOrNull() }
    if (body == null || type == null || status == null) {
        return unexpectedResponse(answer.status, retryAfter)
    }
    val errors = (body["errors"] as? JsonArray)?.mapNotNull { entry ->
        val error = entry as? JsonObject ?: return@mapNotNull null
        val field = error.text("field")
        val code = error.text("code")
        val message = error.text("message")
        if (field == null || code == null || message == null) null else FieldError(field, code, message)
    }

    return ApiProblem(
        status = answer.status,
        type = type,
        title = body.text("title") ?: type,
        detail = body.text("detail"),
        errors = errors,
        retryAfterSeconds = retryAfter,
    )
}

/** A member that is JSON text (not a number or `true` that happens to read as text). */
internal fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
