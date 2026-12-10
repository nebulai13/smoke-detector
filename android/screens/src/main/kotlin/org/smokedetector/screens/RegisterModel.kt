package org.smokedetector.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.smokedetector.core.Services

/** The three consents of the registration (FR-ACC-02), in the order the screen shows them. */
public enum class ConsentKey(public val contractName: String, public val text: StringKey) {
    Age18("age18", StringKey.ConsentAge18),
    Art9("art9", StringKey.ConsentArt9),
    Privacy("privacy", StringKey.ConsentPrivacy),
}

/**
 * The versions of the consent texts this build shows (SRS FR-ACC-02, LEG-03), the same as the web's
 * `app/consents.ts`. DRAFT: not reviewed yet (HLD §6.2 "Open points"). A change of wording needs a new version here, in
 * the web client and on the server; `ConsentsTest` holds a fingerprint of each text in `strings.xml`.
 */
public val CONSENT_TEXT_VERSIONS: Map<ConsentKey, String> = mapOf(
    ConsentKey.Age18 to "draft-2",
    ConsentKey.Art9 to "draft-2",
    ConsentKey.Privacy to "draft-2",
)

/** Every new account starts with this preset avatar (HLD §6.2 "Open points"). */
public const val DEFAULT_AVATAR: String = "avatar-01"

/** Whether the form can be shown: the versions of `GET /legal/consents` against [CONSENT_TEXT_VERSIONS]. */
public sealed interface ConsentVersions {
    public data object Loading : ConsentVersions

    /** They could not be read: [message] with "Try again" ([RegisterModel.load]); no form. */
    public data class Failed(val message: Text) : ConsentVersions

    /**
     * The server has other texts in force: [StringKey.RegisterOutdatedApp] ("update the app"), no form and no button.
     * An app cannot reload its texts as the web page does.
     */
    public data object Outdated : ConsentVersions

    public data object Ready : ConsentVersions
}

/**
 * After the registration: "Look into your inbox" ([StringKey.InboxTitle]).
 *
 * @property sentTo [StringKey.InboxSentTo] with the address.
 * @property nothingArrivedOpen "Nothing arrived?" is open: the spam hint, what a new link costs, and "Send the link
 *   again" ([RegisterModel.resend]). Sending again is not on the screen before.
 * @property resent the status [StringKey.InboxResent].
 */
public data class InboxState(
    val email: String,
    val sentTo: Text,
    val nothingArrivedOpen: Boolean = false,
    val resent: Boolean = false,
    val message: Text? = null,
    val busy: Boolean = false,
)

/**
 * The registration's state.
 *
 * @property consents ticked or not; none is ticked for the user.
 * @property missingConsents the consents that were missing at the last [RegisterModel.submit]
 *   ([StringKey.RegisterConsentMissing] at each); ticking one removes it.
 * @property inbox set once the registration was accepted: the screen then shows the inbox instead of the form.
 */
public data class RegisterState(
    val versions: ConsentVersions = ConsentVersions.Loading,
    val displayName: String = "",
    val email: String = "",
    val password: String = "",
    val consents: Map<ConsentKey, Boolean> = ConsentKey.entries.associateWith { false },
    val displayNameError: Text? = null,
    val emailError: Text? = null,
    val passwordError: Text? = null,
    val missingConsents: Set<ConsentKey> = emptySet(),
    val message: Text? = null,
    val busy: Boolean = false,
    val inbox: InboxState? = null,
)

/**
 * Registration (FR-ACC-01, FR-ACC-02, FR-ACC-03, LEG-03; HLD §6.2; the web's `RegisterScreen.tsx`).
 *
 * - [load] asks `GET /legal/consents` (at the start and for "Try again"); the form is shown only when every version in
 *   force equals [CONSENT_TEXT_VERSIONS] (compared as opaque text).
 * - [submit] checks before anything is sent: a name, an address, a password of 10 to 200 code points
 *   ([StringKey.CommonPasswordTooShort], [StringKey.CommonPasswordTooLong]; empty: the `required` words of the field),
 *   and all three consents. Then `POST /auth/register` with the password as typed, [DEFAULT_AVATAR], the app's
 *   [language] as `locale`, the device's [timeZone], and each consent `{accepted: true, version}`. A 202: the inbox.
 * - `outdated_version` on a `consents.*` field: [ConsentVersions.Outdated]. A 422 on `displayName`, `email`,
 *   `password`: the app's words at each field; 429 and the rest as on the login.
 * - From the inbox, [resend] posts the address to `POST /auth/resend-verification`.
 *
 * The confirmation link of the mail opens the web page (the app handles no mail links yet): after confirming there,
 * the user logs in in the app ([StringKey.MailOpensInBrowser]).
 *
 * @param language the language the app speaks (the device's): sent as `locale`.
 * @param timeZone the device's IANA time zone, e.g. `Europe/Vienna`.
 */
public class RegisterModel(
    private val services: Services,
    private val navigator: Navigator,
    private val scope: CoroutineScope,
    private val language: Language,
    private val timeZone: String,
) {
    public val state: StateFlow<RegisterState>
        get() = TODO("not built yet")

    public fun load(): Job = TODO("not built yet")

    public fun setDisplayName(displayName: String): Unit = TODO("not built yet")

    public fun setEmail(email: String): Unit = TODO("not built yet")

    public fun setPassword(password: String): Unit = TODO("not built yet")

    public fun setConsent(consent: ConsentKey, given: Boolean): Unit = TODO("not built yet")

    public fun submit(): Job = TODO("not built yet")

    /** Opens or closes "Nothing arrived?" of the inbox. */
    public fun toggleNothingArrived(): Unit = TODO("not built yet")

    public fun resend(): Job = TODO("not built yet")

    /** "I already have an account": [Route.Login]. */
    public fun haveAccount(): Unit = TODO("not built yet")
}
