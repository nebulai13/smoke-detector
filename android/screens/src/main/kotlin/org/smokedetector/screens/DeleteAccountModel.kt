package org.smokedetector.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.smokedetector.core.Services
import org.smokedetector.core.api.ApiProblem
import org.smokedetector.core.api.NetworkError

// Slice 4: deleting the account (SRS FR-ACC-08, NFR-03, NFR-06, LEG-03; HLD §6.2 "Deleting the account"; the web's
// `screens/settings/DeleteSection.tsx`).

/**
 * A text in a given language, whatever language the screen around it speaks: the word about a deleted account on the
 * login screen is said in the deleted account's language ([language]), while the login itself speaks the device's
 * again (the account's language is gone with the account). The UI looks [text] up in the resources of [language] and
 * marks the region with that locale (TalkBack reads it in that language).
 */
public data class TextIn(val text: Text, val language: Language)

/**
 * The region "Delete account" ([StringKey.SettingsDeleteTitle]), last on the settings screen: what deleting means
 * ([StringKey.SettingsDeleteAbout], [StringKey.SettingsDeleteKeep]), the password field ([StringKey.SettingsDeletePassword],
 * hidden, the password keyboard, autofill "password" and never "new password"), the box
 * ([StringKey.SettingsDeleteConfirm]) and the button ([StringKey.SettingsDeleteSubmit]): the UI's static words.
 *
 * @property password what is in the field. It lives here and nowhere else: never written to storage, a log, a
 *   `SavedStateHandle` or [toString]; emptied after every answer, and without one.
 * @property confirmed the box is ticked. It stays after a refusal.
 * @property passwordError [StringKey.SettingsDeletePasswordRequired] when "Delete my account" was pressed without a
 *   password; cleared when the field changes.
 * @property confirmError [StringKey.SettingsDeleteConfirmRequired] when it was pressed without the tick; cleared when
 *   the box is ticked.
 * @property message the alert: [StringKey.SettingsDeleteWrongPassword], [PluralKey.SettingsDeleteTooMany] (the minutes of
 *   `Retry-After`, rounded up), [StringKey.SettingsDeleteTooManyLater] (without the header),
 *   [StringKey.SettingsDeleteServerFailed] (a 500 with the server's own problem document),
 *   [StringKey.SettingsDeleteNoAnswer] (no answer, 502, 503, 504, or a 500 that is not the server's problem document:
 *   the account may or may not be deleted), or the words of another problem.
 * @property working the deletion is on its way (the button disabled; a second tap sends nothing).
 */
public data class DeleteState(
    val password: String = "",
    val confirmed: Boolean = false,
    val passwordError: Text? = null,
    val confirmError: Text? = null,
    val message: Text? = null,
    val working: Boolean = false,
) {
    /** Without the password (NFR-06). */
    override fun toString(): String =
        "DeleteState(confirmed=$confirmed, passwordError=$passwordError, confirmError=$confirmError, message=$message, working=$working)"
}

/**
 * Deleting the account of the signed-in user ([delete]). Without the password or without the tick nothing is sent, and
 * the words are said at the field and the box. Then `DELETE /me {"password": …}`, exactly as typed, through
 * `services.apiFor(me.id)`.
 *
 * - **204:** the device forgets everything it kept for the account, in every case, a failure of one part stopping
 *   none of the others: its logbook is erased for good ([Logbooks.erase]: the database files deleted, not only
 *   emptied), what [AccountDeviceData.forget] forgets (the product logged last, the badges shown), the remembered
 *   account when it is this one ([LastAccountStore]), and notifications on this device when this account turned them on
 *   ([PushDevice]: the token deleted and the account no longer remembered as the one who turned them on; no request,
 *   the server deleted the account's devices with it). Then, **only when the session is still this account's**
 *   (`session.userId()` is the deleted account's id, or `null`: whose it is cannot be told), `Session.end()` (no logout
 *   is sent or owed, no token asked for), and the login screen says [StringKey.SettingsDeleteDone] in the account's
 *   language ([AppModel.deletedNote]). When the session became somebody else's while the deletion was on its way, their
 *   session is not ended and no word about the deletion is left for them.
 * - **401 `invalid_credentials`:** [StringKey.SettingsDeleteWrongPassword]; the box stays ticked, the user stays signed in
 *   (no new token is asked for, nothing is sent twice).
 * - **Anything else:** see [DeleteState.message]. Nothing is forgotten on a guess: the session and the device stay as
 *   they are.
 */
public class DeleteAccountModel internal constructor(
    private val services: Services,
    private val me: Me,
    private val app: AppModel,
    private val device: DeviceMemory,
    private val push: PushDevice?,
    appScope: CoroutineScope,
) {
    // Its state under [lock]. The deletion runs in the app's scope (not the screen's): once `DELETE /me` is sent, its
    // answer is dealt with also when the screen went meanwhile, and the cleaning after a 204 cannot be cancelled
    // halfway. The session, the stores and the app are called outside [lock] only.
    private val lock = Any()
    private val own = CoroutineScope(appScope.coroutineContext + CoroutineExceptionHandler { _, error ->
        ScreensLog.caught("DeleteAccountModel", error)
        change { it.copy(password = "", working = false, message = words(StringKey.ProblemUnexpected)) }
    })
    private val _state = MutableStateFlow(DeleteState())

    public val state: StateFlow<DeleteState> = _state.asStateFlow()

    public fun typePassword(text: String) {
        change { it.copy(password = text, passwordError = null) }
    }

    public fun confirm(ticked: Boolean) {
        change { it.copy(confirmed = ticked, confirmError = if (ticked) null else it.confirmError) }
    }

    /** "Delete my account". The job ends when the answer is dealt with (and, after a 204, the device cleaned). */
    public fun delete(): Job {
        val password = synchronized(lock) {
            val now = _state.value
            if (now.working) return doneJob()
            val passwordError = if (now.password.isEmpty()) words(StringKey.SettingsDeletePasswordRequired) else null
            val confirmError = if (!now.confirmed) words(StringKey.SettingsDeleteConfirmRequired) else null
            if (passwordError != null || confirmError != null) {
                _state.value = now.copy(passwordError = passwordError, confirmError = confirmError)
                return doneJob()
            }
            _state.value = now.copy(working = true, message = null)
            now.password
        }

        return own.launch {
            // Exactly as typed: nothing is trimmed.
            val body = buildJsonObject { put("password", password) }
            val failure = try {
                services.apiFor(me.id).delete("/me", body)
                null
            } catch (e: CancellationException) {
                // The app's scope is gone (the process ends): nothing more can be done.
                change { it.copy(password = "", working = false) }
                throw e
            } catch (e: Exception) {
                e
            }
            if (failure != null) {
                // Nothing is forgotten on a guess: the session and the device stay as they are.
                change { it.copy(password = "", working = false, message = problemWords(failure)) }
                return@launch
            }
            change { it.copy(password = "") }
            withContext(NonCancellable) {
                forgetOnDevice()
                app.accountDeleted(me)
            }
            change { it.copy(working = false) }
        }
    }

    /** Everything the device kept for the account, each part by itself: a failure of one stops none of the others. */
    private suspend fun forgetOnDevice() {
        quietly { device.logbooks.erase(me.id) }
        quietly { device.accountData.forget(me.id) }
        quietly { if (device.lastAccount.read() == me.id) device.lastAccount.clear() }
        quietly { push?.accountDeleted(me.id) }
    }

    private fun change(update: (DeleteState) -> DeleteState) = synchronized(lock) {
        _state.value = update(_state.value)
    }

    private companion object {
        suspend fun quietly(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        /**
         * The words of a deletion that did not go through (the web's `problemWords`). Only a definite answer of the server
         * says "nothing was deleted": a wrong password, a limit, the server's own problem document of a 500. No answer, an
         * answer of something in between (502, 503, 504), or a 500 that is not the server's document claims neither way.
         */
        fun problemWords(error: Throwable): Text = when {
            isProblem(error, "invalid_credentials") -> words(StringKey.SettingsDeleteWrongPassword)
            error is ApiProblem && (error.status == 429 || error.type == "rate_limited") -> {
                val wait = error.retryAfterSeconds
                if (wait == null) words(StringKey.SettingsDeleteTooManyLater) else Text.Plural(PluralKey.SettingsDeleteTooMany, minutesToWait(wait))
            }
            error is NetworkError -> words(StringKey.SettingsDeleteNoAnswer)
            error is ApiProblem && error.status >= 500 ->
                if (error.status == 500 && error.type != "unexpected_response") words(StringKey.SettingsDeleteServerFailed) else words(StringKey.SettingsDeleteNoAnswer)
            else -> explain(error).message ?: words(StringKey.ProblemUnexpected)
        }
    }
}
