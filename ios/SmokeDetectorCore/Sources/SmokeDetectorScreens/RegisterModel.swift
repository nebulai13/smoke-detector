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

    public var displayName = "" {
        didSet { if displayName != oldValue { fieldErrors[.displayName] = nil } }
    }
    public var email = "" {
        didSet { if email != oldValue { fieldErrors[.email] = nil } }
    }
    public var password = "" {
        didSet { if password != oldValue { fieldErrors[.password] = nil } }
    }
    /// The consents given; none at first.
    public var consents: Set<ConsentKey> = [] {
        didSet { missingConsents.subtract(consents) }
    }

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

    public func load() async {
        stage = .loading
        message = nil
        do {
            let inForce = try await app.services.api.send(Endpoint(.get, "/legal/consents", as: ConsentVersions.self))
            let shown = ConsentTexts.versions
            let same = inForce.age18 == shown[.age18] && inForce.art9 == shown[.art9] && inForce.privacy == shown[.privacy]
            if same {
                stage = .form
            } else {
                // A consent to a text the user has not seen must not be sent.
                stage = .outdated
                message = Phrase(.registerOutdatedApp)
            }
        } catch {
            stage = .failed
            message = Problems.explain(error).message ?? Phrase(.problemUnexpected)
        }
    }

    public func register() async {
        guard stage == .form, !busy else {
            return
        }
        message = nil
        var problems: [FieldName: Phrase] = [:]
        if trimmed(displayName).isEmpty {
            problems[.displayName] = Phrase(.fieldDisplayNameRequired)
        }
        if trimmed(email).isEmpty {
            problems[.email] = Phrase(.fieldEmailRequired)
        }
        // Counted as Unicode code points, as the server counts them.
        let length = password.unicodeScalars.count
        if password.isEmpty {
            problems[.password] = Phrase(.fieldPasswordRequired)
        } else if length < 10 {
            problems[.password] = Phrase(.commonPasswordTooShort)
        } else if length > 200 {
            problems[.password] = Phrase(.commonPasswordTooLong)
        }
        let missing = Set(ConsentKey.allCases).subtracting(consents)
        fieldErrors = problems
        missingConsents = missing
        guard problems.isEmpty, missing.isEmpty else {
            return
        }
        let address = trimmed(email)
        let request = RegisterRequest(
            email: address,
            password: password,
            displayName: trimmed(displayName),
            avatar: RegisterRequest.defaultAvatar,
            locale: app.language,
            timeZone: app.timeZone,
            consents: RegisterRequest.Consents(
                age18: GivenConsent(accepted: true, version: ConsentTexts.versions[.age18] ?? ""),
                art9: GivenConsent(accepted: true, version: ConsentTexts.versions[.art9] ?? ""),
                privacy: GivenConsent(accepted: true, version: ConsentTexts.versions[.privacy] ?? "")
            )
        )
        busy = true
        defer { busy = false }
        do {
            _ = try await app.services.api.send(Endpoint(.post, "/auth/register", body: request, as: NoContent.self))
            stage = .sent(email: address)
            // Not needed any more (the link of the mail opens the web page, which asks for it): not kept (NFR-06).
            password = ""
            sentTo = Phrase(.inboxSentTo, .text(address))
            nothingArrivedOpen = false
            notice = nil
        } catch {
            if Problems.isOutdatedConsent(error) {
                stage = .outdated
                message = Phrase(.registerOutdatedApp)
                return
            }
            let explained = Problems.explain(error, fields: [.displayName, .email, .password])
            if explained.fields[.password] != nil {
                // Refused by the server's rules: it must be typed anew, so it does not stay in memory. Emptied before
                // the problems are set, since typing in a field removes its problem.
                password = ""
            }
            fieldErrors = explained.fields
            message = explained.message
        }
    }

    public func toggleNothingArrived() {
        nothingArrivedOpen.toggle()
    }

    public func resend() async {
        guard case let .sent(address) = stage, !resending else {
            return
        }
        resending = true
        defer { resending = false }
        notice = nil
        do {
            _ = try await app.services.api.send(Endpoint(.post, "/auth/resend-verification", body: EmailRequest(email: address), as: NoContent.self))
            notice = Phrase(.inboxResent)
        } catch {
            message = Problems.explain(error).message
        }
    }
}
