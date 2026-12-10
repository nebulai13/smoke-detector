package org.smokedetector.core

import org.smokedetector.core.api.Api
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS
import org.smokedetector.core.api.coreHttpClient
import org.smokedetector.core.api.createApi
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.DeviceFlags
import org.smokedetector.core.session.Session
import org.smokedetector.core.session.TokenStore
import org.smokedetector.core.session.createSession
import java.util.concurrent.ConcurrentHashMap

/**
 * What the screens work with (ported from `web/src/app/services.ts`): one session, the API on it, and the API of each
 * account. The logbook of each user (`logbookFor`, `removeLogbook` in the web app) comes with Room in `:app`.
 */
public interface Services {
    public val session: Session

    /** The API without an account guard: for what belongs to nobody (`/legal/consents`, the auth calls). */
    public val api: Api

    /**
     * The API for what belongs to one account (its dashboard, its days, its logbook): a request is not sent when the
     * session's token is somebody else's ([org.smokedetector.core.api.WrongAccountError]). The same object for the
     * same user.
     */
    public fun apiFor(userId: String): Api
}

/**
 * Makes the services of the app: one per process. The session and every API share one HTTP client (one connection
 * pool), built with the rules of the core (no redirect, no cookie, no cache, no silent retry).
 *
 * [baseUrl] follows the rule of [createSession]: https only, except plain http to the loopback and the emulator's host.
 */
public fun createServices(
    baseUrl: String,
    tokenStore: TokenStore,
    deviceFlags: DeviceFlags,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    logger: CoreLogger = CoreLogger.NONE,
): Services {
    val client = coreHttpClient(null)
    val session = createSession(baseUrl, tokenStore, deviceFlags, timeoutMs = timeoutMs, httpClient = client, logger = logger)
    val api = createApi(baseUrl, session, timeoutMs = timeoutMs, httpClient = client)
    val apis = ConcurrentHashMap<String, Api>()

    return object : Services {
        override val session: Session = session
        override val api: Api = api

        override fun apiFor(userId: String): Api =
            apis.computeIfAbsent(userId) { createApi(baseUrl, session, asUser = it, timeoutMs = timeoutMs, httpClient = client) }

        override fun toString(): String = "Services"
    }
}
