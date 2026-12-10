import Foundation
import Observation
import SmokeDetectorCore

/// Where the registration is.
public enum RegisterStage: Hashable, Sendable {
    /// Asking for the consent versions in force (`load()`): "Loading".
    case loading
    /// They could not be read: the problem in `message`, and "Try again" (`load()`).
    case failed
    /// The server has other consent texts in force than this build shows (LEG-03): no form; `message` is
    /// `register.outdatedApp`. A consent to a text the user has not seen must not be sent.
    case outdated
    /// The form.
    case form
    /// "Look into your inbox": a mail to this address is on its way.
    case sent(email: String)
}

/// The registration (FR-ACC-01, FR-ACC-02, FR-ACC-03, LEG-03; HLD §6.2 "The registration and the consent texts";
/// web: `RegisterScreen.tsx`, `consents.ts`).
///
/// - `load()`: `GET /legal/consents`. The versions in force equal `ConsentTexts.versions` (opaque text, all three):
///   `.form`; otherwise `.outdated`. A failure: `.failed` with the words of `Problems.swift` in `message`.
/// - `register()`: checks first, and sends nothing while something is not right: the name and the address must not be
///   empty after trimming (`field.displayName.required`, `field.email.required`); the password must not be empty
///   (`field.password.required`) and has 10 to 200 characters, counted as Unicode code points
///   (`common.passwordTooShort`, `common.passwordTooLong`); each consent not given is in `missingConsents` (its words:
///   `register.consentMissing`). Then `POST /auth/register` with the address, the password exactly as typed, the name,
///   `RegisterRequest.defaultAvatar`, `app.language` as `locale`, `app.timeZone`, and each consent `accepted: true`
///   with its version of `ConsentTexts.versions`. On 202: `.sent(email:)`. A 422 with `outdated_version` on a field
///   `consents.*`: `.outdated`. Any other failure: at the fields `displayName`, `email`, `password` and in `message`.
///   What was typed stays. While the answer is on its way `busy` is true and a second `register()` sends nothing.
/// - Typing in a field removes the problem said at it; giving a consent removes it from `missingConsents`.
/// - "Look into your inbox": `sentTo` is `inbox.sentTo` with the address. Sending the link again is not the first
///   thing offered: `toggleNothingArrived()` opens "Nothing arrived?" (`mail.spam`, `mail.newLinkCost`), and
///   `resend()` sends `POST /auth/resend-verification` with the address; on 202 `notice` is `inbox.resent`.
/// - The link "I already have an account" is `app.show(.login)`.
///
/// The link of the mail opens the web page, which asks for the password and confirms the address; the app does not
/// handle it in this step (`inbox.thenLogIn` says to come back and log in).
///
/// The view's job: the content types (`.nickname`, `.emailAddress`, `.newPassword`), the hint of the password field
/// (`common.passwordHint`), none of the three toggles on for the user, the focus on the first field with a problem.
@MainActor
@Observable
public final class RegisterModel {
    @ObservationIgnored public let app: AppModel

    public private(set) var stage: RegisterStage = .loading

    public var displayName = ""
    public var email = ""
    public var password = ""
    /// The consents given; none at first.
    public var consents: Set<ConsentKey> = []

    public private(set) var fieldErrors: [FieldName: Phrase] = [:]
    /// The consents that were not given at the last `register()`.
    public private(set) var missingConsents: Set<ConsentKey> = []
    /// A problem that belongs to no field, or the words of `.failed` and `.outdated`.
    public private(set) var message: Phrase?
    public private(set) var busy = false

    /// At `.sent`: `inbox.sentTo` with the address.
    public private(set) var sentTo: Phrase?
    /// "Nothing arrived?" is open.
    public private(set) var nothingArrivedOpen = false
    /// A neutral notice (`inbox.resent`), for a live region.
    public private(set) var notice: Phrase?
    public private(set) var resending = false

    public init(app: AppModel) {
        self.app = app
    }

    public func load() async {}

    public func register() async {}

    public func toggleNothingArrived() {}

    public func resend() async {}
}
