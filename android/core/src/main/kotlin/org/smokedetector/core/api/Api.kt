package org.smokedetector.core.api

import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import org.smokedetector.core.session.Session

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
}

/**
 * Makes the API.
 *
 * @param baseUrl the API root, e.g. `https://smoke-detector.witch13.org/api/v1` (a trailing slash is ignored). A
 *   native app has no origin to default to, so it is required.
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
): Api = TODO("not built yet")
