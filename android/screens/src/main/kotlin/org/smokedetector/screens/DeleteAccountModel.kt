package org.smokedetector.screens

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow

// Slice 4: deleting the account (SRS FR-ACC-08, NFR-03, NFR-06, LEG-03; HLD §6.2 "Deleting the account"; the web's
// `screens/settings/DeleteSection.tsx`). Declarations only: not built yet.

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
public class DeleteAccountModel internal constructor() {
    public val state: StateFlow<DeleteState> get() = TODO("not built yet")

    public fun typePassword(text: String): Unit = TODO("not built yet")

    public fun confirm(ticked: Boolean): Unit = TODO("not built yet")

    /** "Delete my account". The job ends when the answer is dealt with (and, after a 204, the device cleaned). */
    public fun delete(): Job = TODO("not built yet")
}
