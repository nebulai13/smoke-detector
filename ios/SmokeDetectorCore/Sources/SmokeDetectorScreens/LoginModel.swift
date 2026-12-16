import Foundation
import Observation
import SmokeDetectorCore

/// A problem of the login that belongs to no field.
public struct LoginProblem: Hashable, Sendable {
    public var text: Phrase
    /// "Set a new password" (`login.setNewPassword`, to `.forgotPassword`) is offered with it: the address is locked
    /// for everybody, and a reset clears that count.
    public var offersReset: Bool

    public init(text: Phrase, offersReset: Bool) {
        self.text = text
        self.offersReset = offersReset
    }
}

/// The login (FR-ACC-03, FR-ACC-04, NFR-05; HLD §6.2; web: `LoginScreen.tsx`).
///
/// - `logIn()`: an empty address (after trimming) or an empty password is said at its field
///   (`field.email.required`, `field.password.required`) and nothing is sent; the problem of the last try is gone then.
///   Otherwise `services.session.logIn` with the address and the password EXACTLY as typed (nothing trimmed). Success
///   changes the session; `AppModel` follows it. A refusal: `Problems.swift` says the words (fields `email`,
///   `password`); `invalid_credentials` also offers "Send the confirmation link again" (`offersResend`). What was typed
///   stays. While the answer is on its way `busy` is true, and a second `logIn()` sends nothing.
/// - `resendConfirmation()`: `POST /auth/resend-verification` with the address typed; on 202 `notice` is
///   `login.resent` (the same words whatever the address); a failure is a `problem`.
/// - Typing in a field (`email`, `password`) removes the problem said at that field.
/// - The links: "Create an account" is `app.show(.register)`, "Forgot your password?" and "Set a new password"
///   `app.show(.forgotPassword)`.
///
/// The view's job (not checked here): the fields' content types (`.username`, `.password`), a secure field, the
/// focus on the problem after a refusal and on the first field with a problem (`AccessibilityFocusState`), the
/// button disabled while `busy`.
@MainActor
@Observable
public final class LoginModel {
    @ObservationIgnored public let app: AppModel

    public var email = "" {
        didSet { if email != oldValue { fieldErrors[.email] = nil } }
    }
    public var password = "" {
        didSet { if password != oldValue { fieldErrors[.password] = nil } }
    }

    /// Problems said at the fields.
    public private(set) var fieldErrors: [FieldName: Phrase] = [:]
    /// A problem that belongs to no field.
    public private(set) var problem: LoginProblem?
    /// "Send the confirmation link again" is offered.
    public private(set) var offersResend = false
    /// A neutral notice (`login.resent`), for a live region.
    public private(set) var notice: Phrase?
    /// A login is on its way.
    public private(set) var busy = false
    /// The confirmation link is being asked for.
    public private(set) var resending = false

    public init(app: AppModel) {
        self.app = app
    }

    public func logIn() async {
        guard !busy else {
            return
        }
        problem = nil
        notice = nil
        var missing: [FieldName: Phrase] = [:]
        if trimmed(email).isEmpty {
            missing[.email] = Phrase(.fieldEmailRequired)
        }
        if password.isEmpty {
            missing[.password] = Phrase(.fieldPasswordRequired)
        }
        guard missing.isEmpty else {
            fieldErrors = missing
            return
        }
        fieldErrors = [:]
        busy = true
        defer { busy = false }
        do {
            // Exactly as typed: nothing is trimmed (the server compares what it gets).
            try await app.services.session.logIn(LogInRequest(email: email, password: password))
            // Not needed any more (NFR-06): it does not stay in memory.
            password = ""
            offersResend = false
            // Signed in: `AppModel` follows the session.
        } catch is CancellationError {
            // Called off (a logout or another login came in meanwhile): nothing to say.
        } catch {
            let refused = (error as? APIProblem)?.type == "invalid_credentials"
            if refused {
                // It must be typed again anyway (it was wrong, or the address): it does not stay in memory. Emptied
                // before the problems are set, since typing in a field removes its problem.
                password = ""
            }
            let (problem, fields) = Problems.explainLogin(error)
            self.problem = problem
            fieldErrors = fields
            if refused {
                offersResend = true
            }
        }
    }

    public func resendConfirmation() async {
        guard !resending else {
            return
        }
        resending = true
        defer { resending = false }
        notice = nil
        do {
            _ = try await app.services.api.send(Endpoint(.post, "/auth/resend-verification", body: EmailRequest(email: trimmed(email)), as: NoContent.self))
            // The same words whatever the address: the server tells nothing either.
            notice = Phrase(.loginResent)
        } catch {
            let (problem, _) = Problems.explainLogin(error)
            self.problem = problem
        }
    }
}
