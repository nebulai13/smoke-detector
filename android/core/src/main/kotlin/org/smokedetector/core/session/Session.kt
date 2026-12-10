package org.smokedetector.core.session

import okhttp3.OkHttpClient
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS

/** `Unknown` until [Session.restore], [Session.logIn] or [Session.refresh] found out. */
public enum class SessionStatus { Unknown, SignedIn, SignedOut }

/** `LoginRequest` of the contract, without `refreshIn`: a native app always asks for `body`. */
public data class LogInRequest(
    val email: String,
    /** Sent exactly as typed, nothing is trimmed. */
    val password: String,
    /** Left out of the request when `null`. */
    val deviceLabel: String? = null,
)

/** `VerifyEmailRequest` of the contract, without `refreshIn`: a native app always asks for `body`. */
public data class VerifyEmailRequest(
    /** The value of `token` in the link of the mail. */
    val token: String,
    /** The password chosen at sign-up, exactly as typed. */
    val password: String,
    /** Left out of the request when `null`. */
    val deviceLabel: String? = null,
)

/**
 * The session of the app (HLD §6 "Token storage", §6.1, NFR-05, NFR-06), ported from `web/src/core/session/session.ts`.
 *
 * The access token is held in memory only. The refresh token is kept in the [TokenStore] (the web app has it in an
 * `HttpOnly` cookie instead; see [TokenStore] for what follows from that). Every auth request of the session asks for
 * `refreshIn: body` and sends the refresh token as `{"refreshToken": …}`.
 *
 * Every failure is thrown as [org.smokedetector.core.api.ApiProblem] (the problem of the server, or
 * `unexpected_response`) or [org.smokedetector.core.api.NetworkError] (no answer, or none in time).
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
     * still owed: the note is cleared. Throws the problem of the server, or `NetworkError`.
     */
    public suspend fun logIn(request: LogInRequest)

    /**
     * Confirms the e-mail address with the token of the link and the password of the sign-up (FR-ACC-03). The answer is
     * a session, like a login, and is adopted the same way. Throws like [logIn].
     */
    public suspend fun verifyEmail(request: VerifyEmailRequest)

    /**
     * Sends the stored refresh token to `POST /auth/refresh`. `true` with a new token pair (the new refresh token
     * replaces the stored one), `false` when the server refuses (400, 401 or 422: then signed out, and the stored
     * refresh token is removed). Throws `NetworkError` without an answer and `ApiProblem` for another failure (5xx): the
     * status and the stored refresh token stay as they were.
     *
     * Overlapping calls share one request (NFR-06: presenting a replaced refresh token can end the session). While a
     * logout is owed: `false` (signed out) without asking at all. An answer that arrives after a log out, a log in or
     * [end] changes nothing, and its refresh token is not stored.
     */
    public suspend fun refresh(): Boolean

    /**
     * Forgets the access token whatever the server says, and never throws. Sends the stored refresh token to
     * `POST /auth/logout`. When the server took it (a 2xx answer), the refresh token is removed from the [TokenStore];
     * otherwise (no connection, 429, 5xx, a proxy's error page) the logout is owed ([DeviceFlags.logoutOwed]) and the
     * refresh token stays stored only to deliver it later.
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
 */
public fun createSession(
    baseUrl: String,
    tokenStore: TokenStore,
    deviceFlags: DeviceFlags,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    httpClient: OkHttpClient? = null,
    logger: CoreLogger = CoreLogger.NONE,
): Session = TODO("not built yet")

/**
 * The `sub` of a JWT's payload (base64url, UTF-8 JSON), without any check of the token: `null` for anything that is
 * not three parts with a payload that is a JSON object with a non-empty string `sub`. Only for telling whose a token
 * is, never for trusting it.
 */
public fun userIdOfToken(token: String?): String? = TODO("not built yet")
