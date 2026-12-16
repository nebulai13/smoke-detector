package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import java.util.concurrent.atomic.AtomicBoolean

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
) {
    /** Without the address (NFR-06). */
    override fun toString(): String =
        "ForgotPasswordState(emailError=$emailError, message=$message, busy=$busy, sent=$sent, " +
            "nothingArrivedOpen=$nothingArrivedOpen, resent=$resent, resendMessage=$resendMessage, resending=$resending)"
}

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
    private val _state = MutableStateFlow(ForgotPasswordState())
    private val sending = AtomicBoolean(false)
    private val resendingLink = AtomicBoolean(false)

    public val state: StateFlow<ForgotPasswordState> = _state.asStateFlow()

    public fun setEmail(email: String) {
        _state.update { it.copy(email = email, emailError = null) }
    }

    public fun submit(): Job {
        if (!sending.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                val email = _state.value.email.trim()
                if (email.isEmpty()) {
                    _state.update { it.copy(emailError = words(StringKey.FieldEmailRequired), message = null) }
                    return@launch
                }
                _state.update { it.copy(busy = true, message = null) }
                // A 202 is the same answer whether or not the address has an account.
                request(::failed) {
                    services.api.post("/auth/password-reset/request", buildJsonObject { put("email", email) })
                    _state.update { it.copy(sent = true, nothingArrivedOpen = false, resent = false, resendMessage = null) }
                }
            } finally {
                _state.update { it.copy(busy = false) }
                sending.set(false)
            }
        }
    }

    public fun toggleNothingArrived() {
        _state.update { it.copy(nothingArrivedOpen = !it.nothingArrivedOpen) }
    }

    /** Back to the form, with the address kept. */
    public fun askAgain() {
        _state.update { it.copy(sent = false, nothingArrivedOpen = false, resent = false, resendMessage = null, message = null) }
    }

    /** `POST /auth/resend-verification` with the address: a registration not confirmed yet gets no reset mail. */
    public fun resendConfirmation(): Job {
        if (!resendingLink.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                _state.update { it.copy(resending = true, resent = false, resendMessage = null) }
                val email = _state.value.email.trim()
                request({ error -> _state.update { it.copy(resendMessage = explain(error).message) } }) {
                    services.api.post("/auth/resend-verification", buildJsonObject { put("email", email) })
                    _state.update { it.copy(resent = true) }
                }
            } finally {
                _state.update { it.copy(resending = false) }
                resendingLink.set(false)
            }
        }
    }

    /** "Back to the login". */
    public fun backToLogin() {
        navigator.open(Route.Login)
    }

    private fun failed(error: Throwable) {
        val explained = explain(error, setOf("email"))
        _state.update { it.copy(message = explained.message, emailError = explained.fields["email"] ?: it.emailError) }
    }
}
