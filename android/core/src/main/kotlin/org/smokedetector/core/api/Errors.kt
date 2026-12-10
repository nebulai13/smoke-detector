package org.smokedetector.core.api

// What a call of the API can fail with (HLD §6.1 "api/api.ts", ported to Kotlin for the Android client).
// Every failure of a call is one of these, so a caller can `when` over them.

/** How long a request may wait for its answer before it is given up (NFR-03): 30 seconds. */
public const val DEFAULT_TIMEOUT_MS: Long = 30_000L

/** One entry of `errors` in a problem document (`FieldError` of `api/openapi.yaml`). */
public data class FieldError(val field: String, val code: String, val message: String)

/** Everything a call of the API (or of the session) fails with, apart from bugs and cancellation. */
public sealed class ApiError(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * An answer of the server that is not a success: its problem document (RFC 9457, `Problem` of the contract).
 * Decide by [type] (a stable slug of the contract), never by [title] or [detail] (English, for developers).
 *
 * An error answer that is no problem document (the HTML of a proxy, for example), and a success whose body is not
 * what the contract says (a captive portal that answers 200 with a login page), have the type `unexpected_response`
 * and the HTTP status of the answer.
 */
public class ApiProblem(
    public val status: Int,
    public val type: String,
    public val title: String,
    public val detail: String? = null,
    public val errors: List<FieldError>? = null,
    /** From the `Retry-After` header, when it is a whole number of seconds. */
    public val retryAfterSeconds: Long? = null,
) : ApiError("$status $type")

/**
 * A request that got no answer at all: no connection, DNS failure, connection reset, or no answer within the time
 * limit (NFR-03: a request that hangs counts as "no connection", so a sync can never hold its lock for ever).
 *
 * [kind] tells the two apart: a refresh is asked again after a failed connection, never after a time limit (HLD §6.4).
 */
public class NetworkError(
    cause: Throwable? = null,
    public val kind: Kind = Kind.ConnectionFailed,
) : ApiError("The request got no answer.", cause) {
    public enum class Kind {
        /** The connection failed or broke before an answer came: no connection, DNS failure, reset, closed early. */
        ConnectionFailed,

        /** No answer within the time limit of the request. */
        TimedOut,
    }
}

/**
 * A request of one account that was not sent, because the access token it would have carried names another user
 * (HLD §6.1, `apiFor`). Nothing went out.
 */
public class WrongAccountError : ApiError("The access token belongs to another user: the request was not sent.")
