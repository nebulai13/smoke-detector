package org.smokedetector.core.session

/**
 * Where the app keeps the **refresh token** (NFR-06; HLD §6 "Token storage": EncryptedSharedPreferences or
 * DataStore with Tink on Android). The Android implementation comes later, in `:app`; the tests use one in memory.
 *
 * Difference from the web core: the web app never sees its refresh token (an `HttpOnly` cookie the browser keeps). A
 * native app asks for it in the body (`LoginRequest.refreshIn: body`) and sends it in the body of `POST /auth/refresh`
 * and `POST /auth/logout` (`RefreshTokenRequest`). So the session writes it here after every login, confirmation and
 * refresh (a refresh always replaces it: NFR-06, the old one must not be presented again), and removes it when the
 * session ends. The **access** token is never written here, nor anywhere else: it lives in memory only.
 *
 * Holds one token, for the account signed in on this device. Nothing that holds it may write it to a log.
 */
public interface TokenStore {
    /** The stored refresh token, `null` when there is none. */
    public suspend fun read(): String?

    /** Stores [refreshToken] in place of the one before. */
    public suspend fun write(refreshToken: String)

    /** Removes the stored refresh token (nothing happens when there is none). */
    public suspend fun clear()
}

/**
 * Small notes of the device that hold nothing personal and no token (the web core keeps them in `localStorage`).
 * The Android implementation comes later, in `:app` (DataStore or SharedPreferences); the tests use one in memory.
 */
public interface DeviceFlags {
    /**
     * A logout the server has not received yet (HLD §6.1 "A logout without a connection"). While it is owed, nothing
     * renews the session, and the next start delivers it before anything else and stays signed out.
     *
     * On a native app the refresh token stays in the [TokenStore] while a logout is owed, because the logout has to
     * present it (`RefreshTokenRequest`); it is used for nothing else and removed once the server took the logout.
     */
    public suspend fun logoutOwed(): Boolean

    public suspend fun setLogoutOwed(owed: Boolean)
}

/**
 * Where the core writes what it has to say for diagnostics. Never gets a token, a password or a refresh token (NFR-06):
 * the tests check that with a logger that records every line.
 */
public fun interface CoreLogger {
    public fun log(message: String)

    public companion object {
        /** Writes nothing. */
        public val NONE: CoreLogger = CoreLogger { }
    }
}
