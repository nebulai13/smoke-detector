package org.smokedetector.core

import org.smokedetector.core.api.Api
import org.smokedetector.core.api.DEFAULT_TIMEOUT_MS
import org.smokedetector.core.session.CoreLogger
import org.smokedetector.core.session.DeviceFlags
import org.smokedetector.core.session.Session
import org.smokedetector.core.session.TokenStore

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

public fun createServices(
    baseUrl: String,
    tokenStore: TokenStore,
    deviceFlags: DeviceFlags,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    logger: CoreLogger = CoreLogger.NONE,
): Services = TODO("not built yet")
