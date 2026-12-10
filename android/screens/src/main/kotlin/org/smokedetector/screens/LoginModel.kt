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
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.session.LogInRequest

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
) {
    /** Without the password and the address (NFR-06): a state that is printed (a log, a crash report) tells neither. */
    override fun toString(): String =
        "LoginState(emailError=$emailError, passwordError=$passwordError, message=$message, offerReset=$offerReset, " +
            "offerResend=$offerResend, resent=$resent, busy=$busy, resending=$resending)"
}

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
    private val _state = MutableStateFlow(LoginState())

    // Set before the job is launched, so that a second tap while the answer is on its way sends nothing.
    private val sending = AtomicBoolean(false)
    private val resendingLink = AtomicBoolean(false)

    public val state: StateFlow<LoginState> = _state.asStateFlow()

    public fun setEmail(email: String) {
        _state.update { it.copy(email = email, emailError = null) }
    }

    public fun setPassword(password: String) {
        _state.update { it.copy(password = password, passwordError = null) }
    }

    public fun submit(): Job {
        if (!sending.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                val typed = _state.value
                val emailError = if (typed.email.isBlank()) words(StringKey.FieldEmailRequired) else null
                val passwordError = if (typed.password.isEmpty()) words(StringKey.FieldPasswordRequired) else null
                if (emailError != null || passwordError != null) {
                    // The message of the last try is gone: the fields say what is wrong now.
                    _state.update { it.copy(emailError = emailError, passwordError = passwordError, message = null, offerReset = false) }
                    return@launch
                }
                _state.update { it.copy(busy = true, message = null, offerReset = false, resent = false) }
                // The password exactly as typed: nothing is trimmed.
                request(::failed) {
                    services.session.logIn(LogInRequest(typed.email.trim(), typed.password))
                    // Signed in: the password is not kept a moment longer; the app model follows the session and leads on.
                    _state.update { it.copy(password = "") }
                }
            } finally {
                _state.update { it.copy(busy = false) }
                sending.set(false)
            }
        }
    }

    public fun resendLink(): Job {
        if (!resendingLink.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                _state.update { it.copy(resending = true, resent = false) }
                val email = _state.value.email.trim()
                // The answer is the same for every address: it tells nothing.
                request({ error -> _state.update { it.copy(message = explain(error).message) } }) {
                    services.api.post("/auth/resend-verification", buildJsonObject { put("email", email) })
                    _state.update { it.copy(resent = true) }
                }
            } finally {
                _state.update { it.copy(resending = false) }
                resendingLink.set(false)
            }
        }
    }

    /** "Forgot your password?" and "Set a new password": [Route.ForgotPassword]. */
    public fun forgotPassword() {
        navigator.open(Route.ForgotPassword)
    }

    /** "Create an account": [Route.Register]. */
    public fun createAccount() {
        navigator.open(Route.Register)
    }

    private fun failed(error: Throwable) {
        if (isAddressLocked(error)) {
            val minutes = minutesToWait((error as ApiProblem).retryAfterSeconds ?: DEVICE_LIMIT_SECONDS)
            _state.update { it.copy(message = words(StringKey.LoginLockedForEverybody, minutes), offerReset = true) }
            return
        }
        val explained = explain(error, setOf("email", "password"))
        val refused = error is ApiProblem && error.type == "invalid_credentials"
        // A password the server refused must be typed again: it is emptied. One that can simply be sent again (no
        // connection, a server that is down, too many tries) is kept.
        val typeAgain = refused || explained.fields.containsKey("password")
        _state.update {
            it.copy(
                password = if (typeAgain) "" else it.password,
                message = explained.message,
                emailError = explained.fields["email"] ?: it.emailError,
                passwordError = explained.fields["password"] ?: it.passwordError,
                // An unknown address, a wrong password and an unconfirmed registration look the same: the link is offered.
                offerResend = it.offerResend || refused,
            )
        }
    }
}
