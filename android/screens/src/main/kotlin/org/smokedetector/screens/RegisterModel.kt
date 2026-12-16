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
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.putJsonObject
import org.smokedetector.core.api.ApiProblem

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
) {
    /** Without the address and its words ([sentTo] names it) (NFR-06). */
    override fun toString(): String = "InboxState(nothingArrivedOpen=$nothingArrivedOpen, resent=$resent, message=$message, busy=$busy)"
}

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
) {
    /** Without the password, the address and the name (NFR-06). */
    override fun toString(): String =
        "RegisterState(versions=$versions, consents=$consents, displayNameError=$displayNameError, emailError=$emailError, " +
            "passwordError=$passwordError, missingConsents=$missingConsents, message=$message, busy=$busy, inbox=$inbox)"
}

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
    private val _state = MutableStateFlow(RegisterState())
    private val sending = AtomicBoolean(false)
    private val resending = AtomicBoolean(false)

    public val state: StateFlow<RegisterState> = _state.asStateFlow()

    public fun load(): Job = scope.launch {
        _state.update { it.copy(versions = ConsentVersions.Loading) }
        val versions = try {
            val inForce = services.api.get("/legal/consents") as? JsonObject
            // Compared as opaque text: the form only for exactly the texts this build shows.
            val same = inForce != null && CONSENT_TEXT_VERSIONS.all { (key, version) -> inForce.text(key.contractName) == version }
            if (same) ConsentVersions.Ready else ConsentVersions.Outdated
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConsentVersions.Failed(explain(e).message ?: words(StringKey.ProblemUnexpected))
        }
        _state.update { it.copy(versions = versions) }
    }

    public fun setDisplayName(displayName: String) {
        _state.update { it.copy(displayName = displayName, displayNameError = null) }
    }

    public fun setEmail(email: String) {
        _state.update { it.copy(email = email, emailError = null) }
    }

    public fun setPassword(password: String) {
        _state.update { it.copy(password = password, passwordError = null) }
    }

    public fun setConsent(consent: ConsentKey, given: Boolean) {
        _state.update {
            it.copy(
                consents = it.consents + (consent to given),
                missingConsents = if (given) it.missingConsents - consent else it.missingConsents,
            )
        }
    }

    public fun submit(): Job {
        if (!sending.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                val typed = _state.value
                // Only to the texts in force that this build shows (LEG-03): while they are asked for, out of date or
                // unreadable, nothing is sent and nothing changes.
                if (typed.versions != ConsentVersions.Ready) return@launch
                if (!checked(typed)) return@launch
                _state.update { it.copy(busy = true, message = null) }
                val email = typed.email.trim()
                val body = buildJsonObject {
                    put("email", email)
                    // As typed: the server counts and keeps exactly what the user chose.
                    put("password", typed.password)
                    put("displayName", typed.displayName.trim())
                    put("avatar", DEFAULT_AVATAR)
                    put("locale", if (language == Language.De) "de" else "en")
                    put("timeZone", timeZone)
                    putJsonObject("consents") {
                        for (key in ConsentKey.entries) {
                            putJsonObject(key.contractName) {
                                put("accepted", true)
                                put("version", CONSENT_TEXT_VERSIONS.getValue(key))
                            }
                        }
                    }
                }
                request(::failed) {
                    services.api.post("/auth/register", body)
                    _state.update { it.copy(password = "", inbox = InboxState(email = email, sentTo = words(StringKey.InboxSentTo, email))) }
                }
            } finally {
                _state.update { it.copy(busy = false) }
                sending.set(false)
            }
        }
    }

    /** Opens or closes "Nothing arrived?" of the inbox. */
    public fun toggleNothingArrived() {
        _state.update { state -> state.copy(inbox = state.inbox?.let { it.copy(nothingArrivedOpen = !it.nothingArrivedOpen) }) }
    }

    public fun resend(): Job {
        val email = _state.value.inbox?.email ?: return Job().apply { complete() }
        if (!resending.compareAndSet(false, true)) return Job().apply { complete() }

        return scope.launch {
            try {
                updateInbox { it.copy(busy = true, resent = false, message = null) }
                request({ error -> updateInbox { it.copy(message = explain(error).message) } }) {
                    services.api.post("/auth/resend-verification", buildJsonObject { put("email", email) })
                    updateInbox { it.copy(resent = true) }
                }
            } finally {
                updateInbox { it.copy(busy = false) }
                resending.set(false)
            }
        }
    }

    /** "I already have an account": [Route.Login]. */
    public fun haveAccount() {
        navigator.open(Route.Login)
    }

    private fun updateInbox(change: (InboxState) -> InboxState) {
        _state.update { state -> state.copy(inbox = state.inbox?.let(change)) }
    }

    /** The checks before anything is sent; `false` (with the words at each field) when one fails. */
    private fun checked(typed: RegisterState): Boolean {
        val displayNameError = if (typed.displayName.isBlank()) words(StringKey.FieldDisplayNameRequired) else null
        val emailError = if (typed.email.isBlank()) words(StringKey.FieldEmailRequired) else null
        // Counted in code points, as the contract counts: an emoji is one character, not two UTF-16 units.
        val length = typed.password.codePointCount(0, typed.password.length)
        val passwordError = when {
            typed.password.isEmpty() -> words(StringKey.FieldPasswordRequired)
            length < MIN_PASSWORD_LENGTH -> words(StringKey.CommonPasswordTooShort)
            length > MAX_PASSWORD_LENGTH -> words(StringKey.CommonPasswordTooLong)
            else -> null
        }
        val missing = typed.consents.filterValues { !it }.keys
        _state.update {
            it.copy(displayNameError = displayNameError, emailError = emailError, passwordError = passwordError, missingConsents = missing)
        }

        return displayNameError == null && emailError == null && passwordError == null && missing.isEmpty()
    }

    private fun failed(error: Throwable) {
        // The texts in force changed between the look and the registration: the same answer as at the look (LEG-03).
        if (error is ApiProblem && error.errors.orEmpty().any { it.field.startsWith("consents.") && it.code == "outdated_version" }) {
            _state.update { it.copy(versions = ConsentVersions.Outdated) }
            return
        }
        val explained = explain(error, setOf("displayName", "email", "password"))
        // A password the server refused must be typed again; one that can simply be sent again is kept.
        val typeAgain = explained.fields.containsKey("password")
        _state.update {
            it.copy(
                password = if (typeAgain) "" else it.password,
                message = explained.message,
                displayNameError = explained.fields["displayName"] ?: it.displayNameError,
                emailError = explained.fields["email"] ?: it.emailError,
                passwordError = explained.fields["password"] ?: it.passwordError,
            )
        }
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 10
        const val MAX_PASSWORD_LENGTH = 200
    }
}

/** A member that is JSON text. */
private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
