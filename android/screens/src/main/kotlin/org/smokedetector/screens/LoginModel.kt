package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

/**
 * The login screen's state. The UI's labels are static ([StringKey.LoginTitle], [StringKey.CommonEmail], …).
 *
 * @property emailError the words at the e-mail field, `null` when it is fine.
 * @property message the alert of the screen: a problem that belongs to no field.
 * @property offerReset "Set a new password" ([StringKey.LoginSetNewPassword]) next to [message]: the address is locked
 *   for everybody.
 * @property offerResend "Send the confirmation link again" ([StringKey.LoginResend]): after any `invalid_credentials`.
 * @property resent the status [StringKey.LoginResent] after the link was asked for again.
 * @property busy a login is on its way (its button disabled).
 * @property resending the request for the confirmation link is on its way.
 */
public data class LoginState(
    val email: String = "",
    val password: String = "",
    val emailError: Text? = null,
    val passwordError: Text? = null,
    val message: Text? = null,
    val offerReset: Boolean = false,
    val offerResend: Boolean = false,
    val resent: Boolean = false,
    val busy: Boolean = false,
    val resending: Boolean = false,
)

/**
 * Login (FR-ACC-03, FR-ACC-04; HLD §6.2; the web's `LoginScreen.tsx`).
 *
 * - [submit] checks that both fields are filled ([StringKey.FieldEmailRequired], [StringKey.FieldPasswordRequired];
 *   then the message of the last try is gone and nothing is sent), then `Session.logIn` with the password exactly as
 *   typed. Success changes the session; the [AppModel] then leads on. Nothing is sent while a login is on its way.
 * - A refusal says the same for every reason ([StringKey.ProblemInvalidCredentials]) and offers the confirmation link
 *   again. What was typed stays.
 * - `429`: "Too many attempts. Try again in N minutes." ([PluralKey.ProblemRateLimited], minutes rounded up, at least
 *   one; [StringKey.ProblemRateLimitedLater] without `Retry-After`). A wait of more than 15 minutes (`Retry-After` >
 *   900 s) means the address is locked for everybody: [StringKey.LoginLockedForEverybody] with the minutes, and
 *   [LoginState.offerReset] (the contract's note "Login limits").
 * - No connection: [StringKey.ProblemNoConnection]; a 5xx: [StringKey.ProblemServer], never the server's detail; a 422
 *   on `email` or `password`: the app's words at the field and [StringKey.ProblemCheckFields]. Field changes remove that
 *   field's error.
 * - [resendLink] posts the typed address to `POST /auth/resend-verification`; the answer says nothing about the address.
 */
public class LoginModel(
    private val services: Services,
    private val navigator: Navigator,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<LoginState>
        get() = TODO("not built yet")

    public fun setEmail(email: String): Unit = TODO("not built yet")

    public fun setPassword(password: String): Unit = TODO("not built yet")

    public fun submit(): Job = TODO("not built yet")

    public fun resendLink(): Job = TODO("not built yet")

    /** "Forgot your password?" and "Set a new password": [Route.ForgotPassword]. */
    public fun forgotPassword(): Unit = TODO("not built yet")

    /** "Create an account": [Route.Register]. */
    public fun createAccount(): Unit = TODO("not built yet")
}
