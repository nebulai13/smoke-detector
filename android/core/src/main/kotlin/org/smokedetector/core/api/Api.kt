package org.smokedetector.core.api

import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.smokedetector.core.session.Session
import org.smokedetector.core.session.userIdOfToken

/**
 * The largest answer body the core reads, in bytes (1 MiB). A larger one is not read into memory: the call fails with
 * `ApiProblem` `unexpected_response` (the contract has no answer near that size).
 */
public const val MAX_ANSWER_BYTES: Long = 1L shl 20

/**
 * The largest data export the core reads, in bytes (16 MiB): `GET /me/export` (FR-ACC-07, GDPR Art. 20) is the one answer
 * of the contract that grows with the account (every log of years). Every other call keeps [MAX_ANSWER_BYTES].
 */
public const val MAX_EXPORT_BYTES: Long = 16L shl 20

/** The one call that may answer more than [MAX_ANSWER_BYTES]. */
private const val EXPORT_PATH = "/me/export"

/**
 * The access to the API (`/api/v1`, `api/openapi.yaml`), ported from the web core (`web/src/core/api/api.ts`).
 *
 * A call answers with the JSON body of the success (`null` for an answer without a body, such as 204) and throws for
 * everything else: [ApiProblem] (the problem document of the server, or `unexpected_response`), [NetworkError] (no
 * answer, or none in time), [WrongAccountError] (an API of one account, see [createApi] `asUser`) and
 * [IllegalArgumentException] for a path parameter that would lead the request to another path (empty, `.` or `..`),
 * refused before anything is sent.
 *
 * `path` is a path of the contract, relative to the API root, with its parameters in braces: `/days/{date}/check-in`
 * with `pathParams = mapOf("date" to "2026-11-18")`. Path parameters and query values are URL-encoded.
 *
 * The access token of the [Session] is attached as `Authorization: Bearer <token>`. An answer `401` whose type is
 * `unauthorized` renews the access token once ([Session.refresh]) and sends the request again with the new token; it
 * is never renewed for another 401 (`invalid_credentials`: a wrong password), nor a second time, nor for a request
 * that was sent with no token or by a session that has logged out or in since (its [Session.generation] changed).
 * Requests that find the token expired at the same moment share one renewal.
 *
 * Differences from the web core: the calls are not typed from the contract yet (HLD §6 plans a client generated with
 * `openapi-generator`); they take and give `JsonElement`, and the screens decode them with kotlinx.serialization.
 * There are no cookies: the client keeps no cookie jar, and the refresh token travels in the body of the auth calls
 * (see [org.smokedetector.core.session.TokenStore]).
 */
public interface Api {
    public suspend fun get(
        path: String,
        pathParams: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
    ): JsonElement?

    public suspend fun post(
        path: String,
        body: JsonElement? = null,
        pathParams: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
    ): JsonElement?

    public suspend fun put(
        path: String,
        body: JsonElement? = null,
        pathParams: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
    ): JsonElement?

    public suspend fun patch(
        path: String,
        body: JsonElement? = null,
        pathParams: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
    ): JsonElement?

    public suspend fun delete(
        path: String,
        body: JsonElement? = null,
        pathParams: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
    ): JsonElement?

    /**
     * `GET /me/export` (FR-ACC-07, GDPR Art. 20): the data export as the very bytes the server sent, never parsed into a
     * tree and written out again (numbers, spaces and escapes stay as they were). The same account binding, renewal of
     * the token and failures as every call; read up to [MAX_EXPORT_BYTES]. An answer that is not a JSON object (a
     * captive portal's page) is `ApiProblem` `unexpected_response`: checked cheaply, by its first and last non-blank
     * bytes being `{` and `}`, without building a tree.
     */
    public suspend fun downloadExport(): ByteArray
}

/**
 * Makes the API.
 *
 * @param baseUrl the API root, e.g. `https://api.example.org/api/v1` (a trailing slash is ignored). A
 *   native app has no origin to default to, so it is required.
 *   Only `https://`, except plain `http://` to `localhost`, `127.0.0.1` and `10.0.2.2` (the emulator's host), each
 *   with or without a port; anything else (also `http://localhost.evil.example`) throws [IllegalArgumentException]
 *   when the object is made.
 * @param session whose access token is attached and renewed.
 * @param asUser the user every request of this API is for. A request whose token names somebody else
 *   ([org.smokedetector.core.session.userIdOfToken]) is not sent and fails with [WrongAccountError], also the second
 *   try with a renewed token: it is checked where the token is attached. A token that names nobody readable is sent
 *   ("cannot tell" stops nothing).
 * @param timeoutMs how long a request may wait for its answer; then it fails as [NetworkError].
 * @param httpClient the OkHttp client to build on. Whatever is passed, the API sends each request once (no silent
 *   retry on a broken connection: the caller decides about repeats), follows no redirect (`followRedirects(false)`,
 *   `followSslRedirects(false)`: a 3xx is `unexpected_response`), keeps no cookies and no HTTP cache, and so never
 *   sends the token to another host.
 */
public fun createApi(
    baseUrl: String,
    session: Session,
    asUser: String? = null,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    httpClient: OkHttpClient? = null,
): Api = HttpApi(checkedBaseUrl(baseUrl), session, asUser, timeoutMs, coreHttpClient(httpClient))

private class HttpApi(
    private val baseUrl: String,
    private val session: Session,
    private val asUser: String?,
    private val timeoutMs: Long,
    private val client: OkHttpClient,
) : Api {
    override suspend fun get(path: String, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? =
        call("GET", path, null, pathParams, query)

    override suspend fun post(path: String, body: JsonElement?, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? =
        call("POST", path, body, pathParams, query)

    override suspend fun put(path: String, body: JsonElement?, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? =
        call("PUT", path, body, pathParams, query)

    override suspend fun patch(path: String, body: JsonElement?, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? =
        call("PATCH", path, body, pathParams, query)

    override suspend fun delete(path: String, body: JsonElement?, pathParams: Map<String, String>, query: Map<String, String>): JsonElement? =
        call("DELETE", path, body, pathParams, query)

    override suspend fun downloadExport(): ByteArray {
        val answer = send("GET", EXPORT_PATH, null, emptyMap(), emptyMap())
        if (!looksLikeJsonObject(answer.bytes)) throw unexpectedResponse(answer.status)

        return answer.bytes
    }

    private suspend fun call(
        method: String,
        path: String,
        body: JsonElement?,
        pathParams: Map<String, String>,
        query: Map<String, String>,
    ): JsonElement? = successBody(send(method, path, body, pathParams, query))

    /** Sends the request (and once more after a renewal of the token, see the class) and answers its success. */
    private suspend fun send(
        method: String,
        path: String,
        body: JsonElement?,
        pathParams: Map<String, String>,
        query: Map<String, String>,
    ): Answer {
        // Before anything is sent: a parameter that would lead elsewhere fails here, not on the server.
        val url = urlOf(path, pathParams, query)
        // A rotated refresh token the store could not take before is written now, before anything else goes out.
        session.writeHeldToken()
        val generationUsed = session.generation()
        val tokenUsed = session.accessToken()
        // The export alone may be large; every other answer keeps the limit of 1 MiB.
        val limit = if (method == "GET" && path == EXPORT_PATH) MAX_EXPORT_BYTES else MAX_ANSWER_BYTES
        val first = sendOnce(method, url, body, tokenUsed, limit)
        if (first.isSuccess) return first
        val problem = problemFrom(first)
        // Only an expired or unknown access token is renewed: a wrong password (`invalid_credentials`) is a 401 as well,
        // and a new token would not change it. And only for a request that was sent with a token of the session that is
        // still signed in: after a log out (or a log in of someone else) a renewal would act on behalf of a session that
        // is gone.
        if (problem.status != 401 || problem.type != "unauthorized" || tokenUsed == null || session.generation() != generationUsed) {
            throw problem
        }
        // Another request may have renewed the token while this one was in the air: then there is nothing to renew.
        val current = session.accessToken()
        val renewed = if (current != null && current != tokenUsed) true else session.refresh()
        val renewedToken = session.accessToken()
        if (!renewed || renewedToken == null || session.generation() != generationUsed) {
            throw problem
        }
        val again = sendOnce(method, url, body, renewedToken, limit)
        if (again.isSuccess) return again

        // Refused again, also with 401: there is no second renewal.
        throw problemFrom(again)
    }

    private suspend fun sendOnce(method: String, url: HttpUrl, body: JsonElement?, token: String?, limit: Long): Answer {
        // Checked at the very place where the token is attached, so a token renewed in the middle of a sync is checked
        // too. A token that names nobody readable is sent: "cannot tell" stops nothing.
        if (asUser != null) {
            val owner = userIdOfToken(token)
            if (owner != null && owner != asUser) throw WrongAccountError()
        }
        val requestBody = when {
            body != null -> body.toBody()
            method == "POST" || method == "PUT" || method == "PATCH" -> EMPTY_BODY
            else -> null
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", ACCEPT)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .method(method, requestBody)
            .build()

        return client.exchange(request, timeoutMs, limit)
    }

    /** The data of a success; `null` for an answer without a body. A body that is no JSON is no answer of the contract. */
    private fun successBody(answer: Answer): JsonElement? {
        if (answer.status == 204 || answer.body.isEmpty()) return null

        return parseJsonOrNull(answer.body) ?: throw unexpectedResponse(answer.status)
    }

    private fun urlOf(path: String, pathParams: Map<String, String>, query: Map<String, String>): HttpUrl {
        val filled = PATH_PARAMETER.replace(path) { match ->
            val name = match.groupValues[1]
            val value = requireNotNull(pathParams[name]) { "The path parameter \"$name\" is missing." }
            // `/days/../me` would be another path once the URL is resolved.
            require(value != "" && value != "." && value != "..") { "The path parameter \"$name\" must not be empty, \".\" or \"..\"." }
            encodePathSegment(value)
        }
        val url = "$baseUrl$filled".toHttpUrlOrNull() ?: throw IllegalArgumentException("Not a URL: $baseUrl$filled")

        return url.newBuilder().apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }.build()
    }

    private companion object {
        /** A JSON object at a glance: its first and last non-blank bytes are `{` and `}`. */
        fun looksLikeJsonObject(bytes: ByteArray): Boolean {
            val blank = { byte: Byte -> byte == ' '.code.toByte() || byte == '\t'.code.toByte() || byte == '\n'.code.toByte() || byte == '\r'.code.toByte() }
            val first = bytes.indexOfFirst { !blank(it) }
            val last = bytes.indexOfLast { !blank(it) }
            return first >= 0 && last > first && bytes[first] == '{'.code.toByte() && bytes[last] == '}'.code.toByte()
        }

        // Both braces escaped: Android's regex engine (ICU) refuses a bare closing one, the JDK's does not.
        val PATH_PARAMETER = Regex("\\{([^}/]+)\\}")

        /** Percent-encodes everything but the unreserved characters of RFC 3986, so a value stays one segment. */
        fun encodePathSegment(value: String): String = buildString {
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val char = (byte.toInt() and 0xFF).toChar()
                if (char.isLetterOrDigit() && char.code < 128 || char in "-._~") {
                    append(char)
                } else {
                    append('%').append("%02X".format(byte.toInt() and 0xFF))
                }
            }
        }
    }
}
