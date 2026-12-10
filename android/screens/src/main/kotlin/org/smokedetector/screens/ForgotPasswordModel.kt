package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

/**
 * The state of "Reset your password".
 *
 * @property sent the request was taken: the status [StringKey.ForgotSent] instead of the form, and "Nothing arrived?".
 * @property nothingArrivedOpen "Nothing arrived?" is open: what a new link costs, "Ask again", and the confirmation
 *   link instead ([StringKey.ForgotNotConfirmed], [ForgotPasswordModel.resendConfirmation]).
 * @property resent the status [StringKey.LoginResent] after the confirmation link was asked for.
 * @property resendMessage a problem of asking for the confirmation link.
 */
public data class ForgotPasswordState(
    val email: String = "",
    val emailError: Text? = null,
    val message: Text? = null,
    val busy: Boolean = false,
    val sent: Boolean = false,
    val nothingArrivedOpen: Boolean = false,
    val resent: Boolean = false,
    val resendMessage: Text? = null,
    val resending: Boolean = false,
)

/**
 * Asking for a password reset link (FR-ACC-05; HLD §6.2; the web's `ForgotPasswordScreen.tsx`). Only the request:
 * the link of the mail opens the web page, where the new password is set (the app handles no mail links yet;
 * [StringKey.MailOpensInBrowser]).
 *
 * [submit] needs an address ([StringKey.FieldEmailRequired]), then `POST /auth/password-reset/request`. A 202 is the
 * same answer whether or not the address has an account. Problems as on the login (a 422 on `email` at the field).
 * [askAgain] leads back to the form with the address kept.
 */
public class ForgotPasswordModel(
    private val services: Services,
    private val navigator: Navigator,
    private val scope: CoroutineScope,
) {
    public val state: StateFlow<ForgotPasswordState>
        get() = TODO("not built yet")

    public fun setEmail(email: String): Unit = TODO("not built yet")

    public fun submit(): Job = TODO("not built yet")

    public fun toggleNothingArrived(): Unit = TODO("not built yet")

    public fun askAgain(): Unit = TODO("not built yet")

    /** `POST /auth/resend-verification` with the address: a registration not confirmed yet gets no reset mail. */
    public fun resendConfirmation(): Job = TODO("not built yet")

    /** "Back to the login". */
    public fun backToLogin(): Unit = TODO("not built yet")
}
