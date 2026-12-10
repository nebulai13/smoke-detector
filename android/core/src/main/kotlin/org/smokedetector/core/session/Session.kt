package org.smokedetector.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS
import org.smokedetector.core.api.coreHttpClient
import java.util.Base64

/** `Unknown` until [Session.restore], [Session.logIn] or [Session.refresh] found out. */
public enum class SessionStatus { Unknown, SignedIn, SignedOut }

/**
 * `LoginRequest` of the contract, without `refreshIn`: a native app always asks for `body`.
 *
 * Not a data class: its `toString()` must not print the password (NFR-06); it prints the e-mail address and the device
 * label only.
 */
public class LogInRequest(
    public val email: String,
    /** Sent exactly as typed, nothing is trimmed. */
    public val password: String,
    /** Left out of the request when `null`. */
    public val deviceLabel: String? = null,
) {
    override fun toString(): String = "LogInRequest(email=$email, deviceLabel=$deviceLabel)"
}

/**
 * `VerifyEmailRequest` of the contract, without `refreshIn`: a native app always asks for `body`.
 *
 * Not a data class: its `toString()` prints neither the token of the link nor the password (NFR-06).
 */
public class VerifyEmailRequest(
    /** The value of `token` in the link of the mail. */
    public val token: String,
    /** The password chosen at sign-up, exactly as typed. */
    public val password: String,
    /** Left out of the request when `null`. */
    public val deviceLabel: String? = null,
) {
    override fun toString(): String = "VerifyEmailRequest(deviceLabel=$deviceLabel)"
}

/**
 * A refresh whose connection failed is asked again only while less than this has passed since the first try of that
 * refresh was sent (the server answers a replaced refresh token for 10 seconds).
 */
public const val REFRESH_RETRY_WINDOW_MS: Long = 8_000L

/** How often a refresh whose connection failed is asked again, at most: three tries in all. */
public const val MAX_REFRESH_RETRIES: Int = 2

/**
 * The session of the app (HLD §6 "Token storage", §6.1, NFR-05, NFR-06), ported from `web/src/core/session/session.ts`.
 *
 * The access token is held in memory only. The refresh token is kept in the [TokenStore] (the web app has it in an
 * `HttpOnly` cookie instead; see [TokenStore] for what follows from that). Every auth request of the session asks for
 * `refreshIn: body` and sends the refresh token as `{"refreshToken": …}`.
 *
 * Every failure is thrown as [org.smokedetector.core.api.ApiProblem] (the problem of the server, or
 * `unexpected_response`) or [org.smokedetector.core.api.NetworkError] (no answer, or none in time), or is the failure of
 * the device storage, passed on.
 *
 * Rules that only a native client has (HLD §6.4; `/auth/refresh` and `/auth/logout` of the contract):
 * - **A lost refresh answer must not cost the login.** The server rotates with the request; the old token is answered
 *   with the same new one for 10 seconds only. So a refresh try whose **connection failed**
 *   ([org.smokedetector.core.api.NetworkError.Kind.ConnectionFailed]) is asked again at once with the same token,
 *   inside the same single-flight refresh: at most three tries in all ([MAX_REFRESH_RETRIES] more), and only while
 *   less than [REFRESH_RETRY_WINDOW_MS] have passed since the first try was sent. Every try keeps the normal time
 *   limit; a try that ran into it ([org.smokedetector.core.api.NetworkError.Kind.TimedOut]) is not asked again (on a
 *   slow network another try would only be abandoned too), and neither is any answer (200, 401, 5xx). A logout, [end]
 *   or a login in between ends the tries and adopts nothing. The answer of a later try is adopted and its token stored.
 * - **The answer is checked against `Session` of the contract:** an object with a non-empty `accessToken`, `tokenType`
 *   `Bearer`, an integer `expiresIn` of at least 1, and a non-empty `refreshToken`. Anything else is
 *   `unexpected_response` and changes nothing.
 * - **The device storage may fail.** A rotated refresh token the [TokenStore] cannot write is kept in memory for this
 *   run (the user stays signed in, the next refresh presents it) and written again at the next opportunity. A store or
 *   flags that cannot be read at [restore] or [refresh] means "cannot tell": the status stays, the error is passed on.
 *   A store that refuses the token of a login makes the login fail, and nobody is signed in.
 * - **Late answers are dropped.** A login or confirmation answer that arrives after [logOut], [end] or a newer login
 *   signs nobody in, writes no token and leaves an owed logout owed. Of two logins at once the one started last wins.
 * - **Only the server's own refusal ends the stored token:** 401 with the problem type `invalid_refresh_token`. A 400 of
 *   something in between, the page of a proxy or a 5xx throws and keeps everything.
 * - **An owed logout** is delivered with the token it was owed for (never one of a login in between, which it leaves
 *   alone). Only 204 counts as delivered; 400 and 422 give it up (flag cleared, token removed: it can never be
 *   delivered); anything else (a 5xx, 429, a captive portal's 200, no answer) keeps it owed.
 * - **No redirect is followed** (a 307/308 would replay a password or a refresh token to another address): a 3xx is
 *   `unexpected_response`. No cookie jar, no HTTP cache.
 */
public interface Session {
    public fun status(): SessionStatus

    /** The access token, held in this object and nowhere else. */
    public fun accessToken(): String?

    /**
     * Whose the access token is: the `sub` of its payload, read without checking the signature ([userIdOfToken]).
     * `null` without a token, or when the token cannot be read: "cannot tell".
     */
    public fun userId(): String?

    /**
     * At the start of the app. Without a stored refresh token: [SessionStatus.SignedOut] at once, nothing is sent.
     * With one: asks for a new token pair ([refresh]). A logout that is still owed to the server is delivered first, and
     * then the answer is `SignedOut` without asking for a token (also when it still cannot be delivered).
     *
     * Answers [SessionStatus.SignedIn] or [SessionStatus.SignedOut], never `Unknown`. Throws `NetworkError` without a
     * connection (the status stays `Unknown`, the stored refresh token stays).
     */
    public suspend fun restore(): SessionStatus

    /**
     * Logs in with `refreshIn: body`, keeps the access token in memory and the refresh token of the answer in the
     * [TokenStore]. An answer without a refresh token is no session (`unexpected_response`). Replaces a logout that was
     * still owed: the note is cleared. Throws the problem of the server, or `NetworkError`, or the failure of a
     * [TokenStore] that refused the token (then nobody is signed in). An answer that arrives too late (after [logOut],
     * [end] or the answer of a login started later) is dropped: the call returns without signing anybody in, and
     * [status] tells what holds.
     */
    public suspend fun logIn(request: LogInRequest)

    /**
     * Confirms the e-mail address with the token of the link and the password of the sign-up (FR-ACC-03). The answer is
     * a session, like a login, and is adopted the same way. Throws like [logIn].
     */
    public suspend fun verifyEmail(request: VerifyEmailRequest)

    /**
     * Sends the stored refresh token to `POST /auth/refresh`. `true` with a new token pair (the new refresh token
     * replaces the stored one), `false` when the server refuses the token (401 `invalid_refresh_token`: then signed out,
     * and the stored refresh token is removed) or when there is no refresh token to present. Throws `NetworkError` without
     * an answer (after the retries described above) and `ApiProblem` for every other answer (a 400 or 401 that is not
     * the server's refusal, a 5xx, a redirect, a session answer that breaks the contract): the status and the stored
     * refresh token stay as they were. A failure of the device storage is passed on ("cannot tell").
     *
     * Overlapping calls share one request (NFR-06: presenting a replaced refresh token can end the session). While a
     * logout is owed: `false` (signed out) without asking at all. An answer that arrives after a log out, a log in or
     * [end] changes nothing, its refresh token is not stored, and the answer is `false`.
     */
    public suspend fun refresh(): Boolean

    /**
     * Forgets the access token whatever the server says, and never throws (also when the device storage fails). Sends
     * the stored refresh token to `POST /auth/logout`. The logout is noted as owed ([DeviceFlags.logoutOwed]) before it
     * is sent, so that an app killed in the middle still delivers it at the next start. When the server took it (204),
     * or can never take it (400, 422), the refresh token is removed from the [TokenStore] and the note is cleared;
     * otherwise (no connection, 429, 5xx, a proxy's error page, a captive portal's 200) the logout stays owed and the
     * refresh token stays stored only to deliver it later. When the note cannot be written and the logout was not
     * delivered, the refresh token is removed instead, so that it cannot sign anybody in again at the next start.
     */
    public suspend fun logOut()

    /**
     * The session is over on the server already (the account was deleted, the password was reset): forgets the access
     * token at once, removes the refresh token from the [TokenStore] and sends nothing. No logout is owed afterwards (a
     * note left from before is cleared too). An answer still on its way (a refresh) belongs to the session that is over.
     *
     * `suspend` here (a plain function in the web core) because the stores are; the status is `SignedOut` and the
     * listeners are told before it returns.
     */
    public suspend fun end()

    /**
     * Changes with every log in, log out and end. A request sent while it had another value belongs to another session:
     * its answer must not renew the token of this one.
     */
    public fun generation(): Long

    /** Called when the status changes, and only then. Returns the function that unsubscribes. */
    public fun onChange(listener: (SessionStatus) -> Unit): () -> Unit

    /** Called when [userId] changes (also to and from `null`). Returns the function that unsubscribes. */
    public fun onUserChange(listener: (String?) -> Unit): () -> Unit
}

/**
 * Makes the session. Starts `Unknown`, with nothing in memory.
 *
 * @param baseUrl the API root, e.g. `https://smoke-detector.witch13.org/api/v1`.
 * @param tokenStore where the refresh token is kept between starts of the app.
 * @param deviceFlags where a logout that is still owed is noted.
 * @param timeoutMs how long a request may wait for its answer; then it fails as `NetworkError`.
 * @param httpClient the OkHttp client to build on; each request is sent once (no silent retry) and no cookie is kept.
 * @param logger gets diagnostics, never a token or a password.
 * @param clock milliseconds of a monotonic clock, for the retry window of a refresh (tests pass a fake one).
 */
public fun createSession(
    baseUrl: String,
    tokenStore: TokenStore,
    deviceFlags: DeviceFlags,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    httpClient: OkHttpClient? = null,
    logger: CoreLogger = CoreLogger.NONE,
    clock: () -> Long = { System.nanoTime() / 1_000_000 },
): Session = HttpSession(
    baseUrl = baseUrl.trimEnd('/'),
    tokenStore = tokenStore,
    deviceFlags = deviceFlags,
    timeoutMs = timeoutMs,
    client = coreHttpClient(httpClient),
    logger = logger,
    clock = clock,
)

/**
 * The `sub` of a JWT's payload (base64url, UTF-8 JSON), without any check of the token: `null` for anything that is
 * not three parts with a payload that is a JSON object with a non-empty string `sub`. Only for telling whose a token
 * is, never for trusting it.
 */
public fun userIdOfToken(token: String?): String? {
    val parts = token?.split('.') ?: return null
    val payload = parts.getOrNull(1)
    if (parts.size != 3 || payload.isNullOrEmpty()) return null

    return try {
        // base64url as JWTs have it; plain base64 and padding are read as well, as the web core's `atob` does.
        val base64 = payload.replace('-', '+').replace('_', '/').trimEnd('=')
        val padded = base64.padEnd(base64.length + (4 - base64.length % 4) % 4, '=')
        val json = Json.parseToJsonElement(String(Base64.getDecoder().decode(padded), Charsets.UTF_8))
        val sub = (json as? JsonObject)?.get("sub") as? JsonPrimitive
        sub?.takeIf { it.isString && it.content.isNotEmpty() }?.content
    } catch (e: IllegalArgumentException) {
        // Not base64, or not JSON (kotlinx.serialization's errors are IllegalArgumentExceptions too).
        null
    }
}
