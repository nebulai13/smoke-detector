import Foundation
import Observation
import SmokeDetectorCore

/// Asking for a password reset (FR-ACC-05; HLD §6.2 "Rules for every screen", "Mails"; web:
/// `ForgotPasswordScreen.tsx`). Only the request: the link of the mail opens the web page, which sets the new
/// password; the app does not handle that link in this step (`forgot.linkOpensWeb` says so).
///
/// - `send()`: an empty address (after trimming) is `field.email.required` and nothing is sent. Otherwise
///   `POST /auth/password-reset/request` with the address; on 202 `sent` is true and `notice` is `forgot.sent` (the
///   same words whether or not the address has an account). A failure: at the field `email` and in `message`
///   (`Problems.swift`). While the answer is on its way `busy` is true and a second `send()` sends nothing.
/// - After it the form is gone: asking again is not the first thing offered. `toggleNothingArrived()` opens
///   "Nothing arrived?" (`mail.spam`, `mail.newLinkCost`, `forgot.notConfirmed`); `askAgain()` leads back to the form
///   (`sent` false), the address kept; `resendConfirmation()` asks for the confirmation link instead
///   (`POST /auth/resend-verification`; on 202 `notice` is `login.resent`).
/// - Typing in the field removes its problem.
/// - "Back to the login" is `app.show(.login)`.
///
/// The view's job: the content type `.emailAddress`, the focus on the heading after sending and on the field after
/// `askAgain()`.
@MainActor
@Observable
public final class ForgotPasswordModel {
    @ObservationIgnored public let app: AppModel

    public var email = "" {
        didSet { if email != oldValue { fieldErrors[.email] = nil } }
    }

    public private(set) var fieldErrors: [FieldName: Phrase] = [:]
    public private(set) var message: Phrase?
    public private(set) var busy = false
    /// The request was taken: the form is gone.
    public private(set) var sent = false
    /// A neutral notice (`forgot.sent`, `login.resent`), for a live region.
    public private(set) var notice: Phrase?
    public private(set) var nothingArrivedOpen = false
    public private(set) var resending = false

    public init(app: AppModel) {
        self.app = app
    }

    public func send() async {
        guard !busy else {
            return
        }
        message = nil
        notice = nil
        let address = trimmed(email)
        guard !address.isEmpty else {
            fieldErrors = [.email: Phrase(.fieldEmailRequired)]
            return
        }
        fieldErrors = [:]
        busy = true
        defer { busy = false }
        do {
            _ = try await app.services.api.send(Endpoint(.post, "/auth/password-reset/request", body: EmailRequest(email: address), as: NoContent.self))
            sent = true
            nothingArrivedOpen = false
            // The same words whether or not the address has an account.
            notice = Phrase(.forgotSent)
        } catch {
            let explained = Problems.explain(error, fields: [.email])
            fieldErrors = explained.fields
            message = explained.message
        }
    }

    public func toggleNothingArrived() {
        nothingArrivedOpen.toggle()
    }

    public func askAgain() {
        sent = false
        nothingArrivedOpen = false
        notice = nil
        message = nil
    }

    public func resendConfirmation() async {
        guard !resending else {
            return
        }
        let address = trimmed(email)
        guard !address.isEmpty else {
            fieldErrors = [.email: Phrase(.fieldEmailRequired)]
            return
        }
        resending = true
        defer { resending = false }
        notice = nil
        do {
            _ = try await app.services.api.send(Endpoint(.post, "/auth/resend-verification", body: EmailRequest(email: address), as: NoContent.self))
            notice = Phrase(.loginResent)
        } catch {
            message = Problems.explain(error).message
        }
    }
}
