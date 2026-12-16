package org.smokedetector.core.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.smokedetector.core.api.ACCEPT
import org.smokedetector.core.api.Answer
import org.smokedetector.core.api.NetworkError
import org.smokedetector.core.api.exchange
import org.smokedetector.core.api.parseJsonOrNull
import org.smokedetector.core.api.problemFrom
import org.smokedetector.core.api.text
import org.smokedetector.core.api.toBody
import org.smokedetector.core.api.unexpectedResponse
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The session over HTTP: see [Session] for the rules. How it keeps them when several coroutines use it at once:
 *
 * - **The state in memory** (status, access token, generation, the logins started and adopted, a refresh token the store
 *   could not take, the refresh in the air) is guarded by [lock], a plain monitor: [status], [accessToken] and the
 *   other getters are not `suspend`, and a change of the status must be visible at once (a log out forgets the token
 *   before anything is awaited). Listeners are called while it is held, so they hear the changes in the order they
 *   happened; they must be quick and must not wait for another thread that uses the session.
 * - **The device storage** ([TokenStore], [DeviceFlags]) is written only while [storage] is held, and every write first
 *   checks that the session it belongs to still counts (the generation, or the ticket of a login). So a late answer
 *   cannot write its refresh token over the one of a newer login, and a log out or [end] that clears the store does so
 *   after a write that was already under way, never before it. No request is ever sent while [storage] is held.
 * - **A refresh runs in [background]**, not in the coroutine of its caller: the server rotates the refresh token with
 *   the request, so once it is sent its answer must be stored even when the caller is gone (a screen closed); otherwise
 *   the device keeps the replaced token, and presenting it after 10 seconds ends the whole login. This is the one place
 *   where work deliberately outlives its caller. It ends by itself (at most three tries, each with the normal time
 *   limit), and the scope lives as long as the session object, which is one per process (`createServices`).
 *
 * What is left open on purpose: between the check of the generation and the end of a token write (the store's own
 * time), a log out can begin. The write then still lands, the status is not changed by it, and the log out that follows
 * either clears the store (delivered) or presents that newer token when it is delivered later; both are safe.
 */
internal class HttpSession(
    private val baseUrl: String,
    private val tokenStore: TokenStore,
    private val deviceFlags: DeviceFlags,
    private val timeoutMs: Long,
    private val client: OkHttpClient,
    private val logger: CoreLogger,
    private val clock: () -> Long,
) : Session {
    private val lock = Any()
    private val storage = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("session-refresh"))

    // Guarded by `lock`.
    private var status = SessionStatus.Unknown
    private var token: String? = null
    private var user: String? = null

    // Raised by every adopted log in, every log out and end: an answer to a request made before belongs to another
    // session and must not change this one (a refresh that returns after a log out, for example).
    private var generation = 0L

    // Every login takes a ticket when it starts. Its answer is adopted only when no log out or end came after its start
    // and no login started later has been adopted already: of two logins at once, the one started last wins.
    private var loginsStarted = 0L
    private var loginsCutOff = 0L
    private var newestLoginAdopted = 0L

    // A rotated refresh token the store could not write: presented by the next refresh instead of the stale one in the
    // store, and written again whenever the store is used next.
    private var heldRefreshToken: String? = null
    private var refreshing: Deferred<Boolean>? = null

    private val listeners = CopyOnWriteArrayList<(SessionStatus) -> Unit>()
    private val userListeners = CopyOnWriteArrayList<(String?) -> Unit>()

    override fun status(): SessionStatus = synchronized(lock) { status }

    override fun accessToken(): String? = synchronized(lock) { token }

    override fun userId(): String? = synchronized(lock) { user }

    override fun generation(): Long = synchronized(lock) { generation }

    override fun toString(): String = "Session(status=${status()})"

    override fun onChange(listener: (SessionStatus) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    override fun onUserChange(listener: (String?) -> Unit): () -> Unit {
        userListeners += listener
        return { userListeners -= listener }
    }

    /** Must be called holding [lock]. Tells the listeners of what changed, and only that ([tell]). */
    private fun setState(nextStatus: SessionStatus, nextToken: String?) {
        token = nextToken
        val nextUser = userIdOfToken(nextToken)
        if (nextUser != user) {
            user = nextUser
            for (listener in userListeners) tell { listener(nextUser) }
        }
        if (nextStatus != status) {
            status = nextStatus
            for (listener in listeners) tell { listener(nextStatus) }
        }
    }

    /**
     * Calls one listener. One that throws breaks nothing: the change is complete, the other listeners are told, and the
     * call that caused the change carries on. Its exception goes to the logger by its class name only (its message
     * might quote anything).
     */
    private inline fun tell(call: () -> Unit) {
        try {
            call()
        } catch (e: Exception) {
            logger.log("A session listener failed (${e.javaClass.simpleName}).")
        }
    }

    /** What [restore] answers once it is done: never `Unknown`. Must be called holding [lock]. */
    private fun settled(): SessionStatus = if (status == SessionStatus.SignedIn) SessionStatus.SignedIn else SessionStatus.SignedOut

    override suspend fun restore(): SessionStatus {
        val started = generation()
        // A flag that cannot be read is "cannot tell": thrown, and the status stays.
        if (deviceFlags.logoutOwed()) return deliverOwedLogout(started)
        if (presentableRefreshToken() == null) {
            // Nothing on the device to ask with: signed out, and nothing is sent.
            return synchronized(lock) {
                if (generation == started) setState(SessionStatus.SignedOut, null)
                settled()
            }
        }

        return if (refresh()) SessionStatus.SignedIn else synchronized(lock) { settled() }
    }

    override suspend fun logIn(request: LogInRequest) {
        signIn(
            "/auth/login",
            buildJsonObject {
                put("email", request.email)
                put("password", request.password)
                request.deviceLabel?.let { put("deviceLabel", it) }
                put("refreshIn", "body")
            },
        )
    }

    override suspend fun verifyEmail(request: VerifyEmailRequest) {
        signIn(
            "/auth/verify-email",
            buildJsonObject {
                put("token", request.token)
                put("password", request.password)
                request.deviceLabel?.let { put("deviceLabel", it) }
                put("refreshIn", "body")
            },
        )
    }

    override suspend fun refresh(): Boolean {
        if (deviceFlags.logoutOwed()) {
            // The refresh token may still be good on the server: renewing it would undo the logout.
            forgetHere()
            return false
        }
        val run = synchronized(lock) {
            refreshing ?: run {
                // The generation is taken now, not when the work starts: a log out in between must win.
                val startedAt = generation
                background.async(start = CoroutineStart.LAZY) { requestRefresh(startedAt) }.also { job ->
                    refreshing = job
                    job.invokeOnCompletion { synchronized(lock) { if (refreshing === job) refreshing = null } }
                    job.start()
                }
            }
        }

        // Cancelling the caller stops its waiting, not the refresh (see the class).
        return run.await()
    }

    override suspend fun logOut() {
        val started = synchronized(lock) {
            generation += 1
            loginsCutOff = loginsStarted
            refreshing = null
            setState(SessionStatus.SignedOut, null)
            generation
        }
        try {
            logOutOnServer(started)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never thrown: this device has forgotten the token, which is what the user asked for.
            logger.log("The logout failed on the device (${e.javaClass.simpleName}).")
        }
    }

    private suspend fun logOutOnServer(started: Long) {
        var noted = false
        // Noted as owed before it is sent: an app that is killed (or a caller that is cancelled) in the middle still
        // delivers it at the next start.
        val refreshToken = withContext(NonCancellable) {
            storage.withLock {
                if (generation() != started) return@withLock null
                val present = try {
                    presentableRefreshTokenLocked()
                } catch (e: Exception) {
                    // Cannot be read now: owed, so that the next start reads it again and delivers it.
                    logger.log("The refresh token could not be read for the logout (${e.javaClass.simpleName}).")
                    noted = attempt("Noting the owed logout") { deviceFlags.setLogoutOwed(true) }
                    if (!noted) {
                        // Neither sent nor noted: a token left behind would sign the user in again at the next start.
                        logger.log("The logout could neither be sent nor noted; the refresh token is removed instead.")
                        synchronized(lock) { heldRefreshToken = null }
                        attempt("Removing the refresh token") { tokenStore.clear() }
                    }
                    return@withLock null
                }
                if (present == null) {
                    attempt("Clearing the note of an owed logout") { deviceFlags.setLogoutOwed(false) }
                } else {
                    noted = attempt("Noting the owed logout") { deviceFlags.setLogoutOwed(true) }
                }
                present
            }
        } ?: return

        val outcome = sendLogout(refreshToken)
        withContext(NonCancellable) {
            storage.withLock {
                // A login came in between: its token replaced this one, and its answer cleared the note.
                if (generation() != started) return@withLock
                if (outcome != LogoutOutcome.StillOwed) {
                    forgetRefreshTokenLocked()
                } else if (!noted) {
                    // Nothing would deliver it later: the token must not sign anybody in again at the next start.
                    logger.log("The logout could not be noted; the refresh token is removed instead.")
                    synchronized(lock) { heldRefreshToken = null }
                    attempt("Removing the refresh token") { tokenStore.clear() }
                } else {
                    logger.log("The logout is owed to the server and will be delivered at the next start.")
                }
            }
        }
    }

    override suspend fun end() {
        val ended = synchronized(lock) {
            generation += 1
            loginsCutOff = loginsStarted
            refreshing = null
            heldRefreshToken = null
            setState(SessionStatus.SignedOut, null)
            generation
        }
        withContext(NonCancellable) {
            storage.withLock {
                // A login adopted since then owns the store now.
                if (generation() != ended) return@withLock
                attempt("Removing the refresh token") { tokenStore.clear() }
                attempt("Clearing the note of an owed logout") { deviceFlags.setLogoutOwed(false) }
            }
        }
    }

    override suspend fun writeHeldToken() {
        if (synchronized(lock) { heldRefreshToken } == null) return
        withContext(NonCancellable) {
            storage.withLock {
                val held = synchronized(lock) { heldRefreshToken } ?: return@withLock
                if (attempt("Storing the rotated refresh token again") { tokenStore.write(held) }) {
                    synchronized(lock) { if (heldRefreshToken == held) heldRefreshToken = null }
                }
            }
        }
    }

    /** Forgets the token on this device only: what a log out does here, without telling the server. */
    private fun forgetHere() = synchronized(lock) {
        if (token != null || status == SessionStatus.SignedIn) {
            // Like a log out: an answer to a request of the session before must not renew it.
            generation += 1
        }
        refreshing = null
        setState(SessionStatus.SignedOut, null)
    }

    /**
     * At the start, while a logout is owed: delivers it with the stored token, and the answer is `SignedOut` (unless a
     * login came in between, which it leaves alone).
     */
    private suspend fun deliverOwedLogout(started: Long): SessionStatus {
        // The token and the generation in one step under the storage lock: a login adopted after the check of the note
        // has replaced the token, and its token must never go to /auth/logout. A store that cannot be read is "cannot
        // tell": thrown, and the status stays.
        val toDeliver = storage.withLock {
            if (generation() != started) LoginInBetween else presentableRefreshTokenLocked()
        }
        if (toDeliver === LoginInBetween) return synchronized(lock) { settled() }
        val refreshToken = toDeliver as String?
        val outcome = if (refreshToken == null) LogoutOutcome.CannotBeDelivered else sendLogout(refreshToken)
        if (outcome != LogoutOutcome.StillOwed) {
            withContext(NonCancellable) {
                storage.withLock { if (generation() == started) forgetRefreshTokenLocked() }
            }
        }

        return synchronized(lock) {
            if (generation == started) setState(SessionStatus.SignedOut, null)
            settled()
        }
    }

    /** What the start finds instead of a token when a login was adopted since it read the note. */
    private object LoginInBetween

    private enum class LogoutOutcome { Delivered, CannotBeDelivered, StillOwed }

    /**
     * Only 204 delivers a logout (a captive portal's 200 does not). 400 and 422 mean the server can never take this
     * request, so trying again is pointless. Anything else (no answer, 429, 5xx, the page of a proxy) keeps it owed.
     */
    private suspend fun sendLogout(refreshToken: String): LogoutOutcome {
        val answer = try {
            post("/auth/logout", refreshBody(refreshToken), timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.log("The logout got no answer (${e.javaClass.simpleName}).")
            return LogoutOutcome.StillOwed
        }

        return when (answer.status) {
            204 -> LogoutOutcome.Delivered
            400, 422 -> LogoutOutcome.CannotBeDelivered.also { logger.log("The server can never take this logout (${answer.status}); it is given up.") }
            else -> LogoutOutcome.StillOwed.also { logger.log("The logout was answered with ${answer.status}; it stays owed.") }
        }
    }

    /**
     * The logout is done (or given up): the refresh token leaves the device and the note is cleared. Holding [storage].
     * When the token cannot be removed, the note stays set: a token left behind with no note would sign the user in
     * again at the next start; with the note, the next start delivers the logout once more (the server answers 204 for a
     * token it no longer knows) and tries to remove the token again.
     */
    private suspend fun forgetRefreshTokenLocked() {
        synchronized(lock) { heldRefreshToken = null }
        if (attempt("Removing the refresh token") { tokenStore.clear() }) {
            attempt("Clearing the note of an owed logout") { deviceFlags.setLogoutOwed(false) }
        } else {
            logger.log("The refresh token could not be removed; the logout stays noted as owed.")
        }
    }

    private suspend fun signIn(path: String, body: JsonObject) {
        val ticket = synchronized(lock) { ++loginsStarted }
        val answer = post(path, body, timeoutMs)
        if (!answer.isSuccess) throw problemFrom(answer)
        val tokens = readSession(answer)
        // Once the answer is here, adopting it is one step that a cancelled caller does not cut in half.
        val adopted = withContext(NonCancellable) {
            storage.withLock {
                if (!loginStillCounts(ticket)) return@withLock false
                // Over a logout that is still owed, the note goes first: a note left set next to the new token would
                // make the next refresh sign the new login out and the next start send its token to /auth/logout. A
                // note that cannot be cleared makes the login fail, and the old token stays for the owed logout. A flag
                // that cannot be read counts as set.
                val owed = try {
                    deviceFlags.logoutOwed()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    true
                }
                if (owed) deviceFlags.setLogoutOwed(false)
                // A store that refuses the token makes the login fail: a session that cannot survive a restart of the app
                // would look signed in and be lost without a word. The note is set again for the logout still owed.
                try {
                    tokenStore.write(tokens.refresh)
                } catch (e: Exception) {
                    if (owed) attempt("Noting the owed logout again") { deviceFlags.setLogoutOwed(true) }
                    throw e
                }
                synchronized(lock) {
                    if (!loginStillCounts(ticket)) return@synchronized false
                    newestLoginAdopted = ticket
                    generation += 1
                    heldRefreshToken = null
                    refreshing = null
                    setState(SessionStatus.SignedIn, tokens.access)
                    true
                }
            }
        }
        if (!adopted) {
            logger.log("A login answer arrived after a logout, an end or a newer login; it was dropped.")
            // As on iOS: the caller must not carry on as if signed in.
            throw CancellationException("The answer of this login came too late and was dropped.")
        }
    }

    private fun loginStillCounts(ticket: Long): Boolean = synchronized(lock) { ticket > loginsCutOff && ticket > newestLoginAdopted }

    /**
     * One refresh, with the retries of a lost answer. Throws `NetworkError`, and `ApiProblem` for an answer that is
     * neither a session nor the server's refusal of the token.
     */
    private suspend fun requestRefresh(started: Long): Boolean {
        val refreshToken = presentableRefreshToken()
        if (refreshToken == null) {
            synchronized(lock) { if (generation == started) setState(SessionStatus.SignedOut, null) }
            return false
        }
        val answer = sendRefresh(refreshBody(refreshToken), started) ?: return false
        if (answer.isSuccess) return adoptRefresh(started, readSession(answer))
        val problem = problemFrom(answer)
        // Only the server's own refusal ends the token: a 400 of something in between, the page of a proxy or a 5xx says
        // nothing about it.
        if (answer.status == 401 && problem.type == "invalid_refresh_token") {
            storage.withLock {
                val stillCounts = synchronized(lock) {
                    (generation == started).also { if (it) { heldRefreshToken = null; setState(SessionStatus.SignedOut, null) } }
                }
                if (stillCounts) attempt("Removing the refused refresh token") { tokenStore.clear() }
            }
            return false
        }

        throw problem
    }

    /**
     * Sends the refresh, and asks again at once with the same token when its **connection failed**: the server may have
     * rotated with the request it got, and answers the replaced token with the same new one for 10 seconds only. At most
     * [MAX_REFRESH_RETRIES] more tries, and only while less than [REFRESH_RETRY_WINDOW_MS] have passed since the first
     * was sent. Each try keeps the normal time limit. A try that ran into its time limit is not asked again: on a slow
     * network another try would only be abandoned as well (the user stays signed in, and the next refresh within the
     * 10 seconds still gets the new token). An answer of any kind is not asked again either. `null` when a logout, [end]
     * or a login came in between: that ends the tries.
     */
    private suspend fun sendRefresh(body: JsonObject, started: Long): Answer? {
        val firstSent = clock()
        var retries = 0
        while (true) {
            try {
                return post("/auth/refresh", body, timeoutMs)
            } catch (e: NetworkError) {
                if (generation() != started) return null
                val askAgain = e.kind == NetworkError.Kind.ConnectionFailed &&
                    retries < MAX_REFRESH_RETRIES &&
                    clock() - firstSent < REFRESH_RETRY_WINDOW_MS
                if (!askAgain) throw e
                retries += 1
                logger.log("A refresh lost its connection; it is asked again ($retries of $MAX_REFRESH_RETRIES).")
            }
        }
    }

    private suspend fun adoptRefresh(started: Long, tokens: Tokens): Boolean = storage.withLock {
        if (generation() != started) return@withLock false
        // A store that cannot write keeps the user signed in for this run: the new token is held in memory, presented by
        // the next refresh, and written again then. Losing it would end the login at the next refresh.
        val stored = attempt("Storing the rotated refresh token") { tokenStore.write(tokens.refresh) }
        synchronized(lock) {
            if (generation != started) return@withLock false
            heldRefreshToken = if (stored) null else tokens.refresh
            setState(SessionStatus.SignedIn, tokens.access)
        }
        true
    }

    private suspend fun presentableRefreshToken(): String? = storage.withLock { presentableRefreshTokenLocked() }

    /**
     * The refresh token to present: the one held in memory when the store could not take it (written again now), the
     * stored one otherwise. A store that cannot be read throws. Holding [storage].
     */
    private suspend fun presentableRefreshTokenLocked(): String? {
        val held = synchronized(lock) { heldRefreshToken } ?: return tokenStore.read()
        if (attempt("Storing the rotated refresh token again") { tokenStore.write(held) }) {
            synchronized(lock) { if (heldRefreshToken == held) heldRefreshToken = null }
        }
        return held
    }

    private suspend fun post(path: String, body: JsonObject, limitMs: Long): Answer {
        val request = Request.Builder().url("$baseUrl$path").header("Accept", ACCEPT).post(body.toBody()).build()
        return client.exchange(request, limitMs)
    }

    private fun refreshBody(refreshToken: String): JsonObject = buildJsonObject { put("refreshToken", refreshToken) }

    /** The tokens of a session answer. Never printed. */
    private class Tokens(val access: String, val refresh: String) {
        override fun toString(): String = "Tokens"
    }

    /**
     * `Session` of the contract in body mode: a non-empty `accessToken`, `tokenType` `Bearer`, an integer `expiresIn` of
     * at least 1, and a non-empty `refreshToken` (without it a native app could never renew). Anything else is
     * `unexpected_response` and changes nothing.
     */
    private fun readSession(answer: Answer): Tokens {
        val body = parseJsonOrNull(answer.body) as? JsonObject ?: throw unexpectedResponse(answer.status)
        val access = body.text("accessToken")
        val refresh = body.text("refreshToken")
        val expiresIn = (body["expiresIn"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        if (access.isNullOrEmpty() || refresh.isNullOrEmpty() || body.text("tokenType") != "Bearer" || expiresIn == null || expiresIn < 1) {
            throw unexpectedResponse(answer.status)
        }

        return Tokens(access, refresh)
    }

    /**
     * Runs a step whose failure must not stop what it is part of (the device storage may fail: a locked keystore, a full
     * disk). Says so in the log, by the class of the failure only (its message might quote what was stored). `true`
     * when it worked.
     */
    private inline fun attempt(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.log("$what failed (${e.javaClass.simpleName}).")
        false
    }
}
