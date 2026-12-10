import Foundation
import SmokeDetectorCore

// What went wrong, in the words of the app (FR-I18N-01; web: `web/src/app/problems.ts`). The one place that turns
// an error of a request into words, for every screen model. Decided by the status, the `type` and the `code` of a
// field, NEVER by the server's `title`, `detail` or a field's `message` (English, for developers, and possibly telling
// more than a user should read). The rules, as on the web:
//
// - `NetworkError`: `problem.noConnection`.
// - Anything that is not an `APIProblem`: `problem.unexpected`.
// - 429 or type `rate_limited`: `problem.rateLimited` with the whole minutes to wait, rounded up from `Retry-After`
//   and at least 1; without `Retry-After`, `problem.rateLimitedLater`.
//   On the login only: a `Retry-After` of more than 15 minutes (900 s; the longest wait the limits of one device can
//   ask for, the contract's note "Login limits") means the address is locked for everybody: `login.lockedForEverybody`
//   with the minutes, and "Set a new password" is offered (a reset clears that count).
// - type `invalid_credentials`: `problem.invalidCredentials`.
// - 5xx: `problem.server`.
// - 422 with `errors`: each error on a field the screen shows is said at that field (`field.<field>.<code>`; a code
//   without words of its own is `field.other`; `startingBaseline` `wrong_type` is `out_of_range`, `target`
//   `out_of_range` is `must_be_below_baseline`), the first per field. The alert says `problem.checkFields`, or
//   `problem.unexpected` when an error is on a field the screen does not show.
// - Everything else: `problem.unexpected`.
// - The registration only: a 422 with `outdated_version` on a field `consents.*` is no message: the screen becomes
//   "out of date" (LEG-03).

/// The fields of the screens of this slice, with words of their own for each `code` of the contract. The raw value is
/// the `field` of the contract's `FieldError`.
public enum FieldName: String, Hashable, Sendable, CaseIterable {
    case email
    case displayName
    case password
    case startingBaseline
    case target
}

/// The words for an error of a request: for an alert of the screen (`nil` when the fields say it all), and per field
/// of the screen.
struct Explained: Equatable, Sendable {
    var message: Phrase?
    var fields: [FieldName: Phrase]
}

enum Problems {
    /// The longest wait the limits of one device can ask for at the login (the contract's note "Login limits").
    static let deviceLimitSeconds = 15 * 60

    /// Whole minutes to wait, rounded up, at least one.
    static func minutesToWait(_ seconds: Int) -> Int {
        max(1, (seconds + 59) / 60)
    }

    /// The words for `error`. `fields` are the fields the screen shows: an error of the server on any other field is
    /// said in the alert instead, in general words.
    static func explain(_ error: any Error, fields: [FieldName] = []) -> Explained {
        if error is NetworkError {
            return Explained(message: Phrase(.problemNoConnection), fields: [:])
        }
        guard let problem = error as? APIProblem else {
            return Explained(message: Phrase(.problemUnexpected), fields: [:])
        }
        if problem.status == 429 || problem.type == "rate_limited" {
            let message = problem.retryAfterSeconds.map { Phrase(.problemRateLimited, .number(minutesToWait($0))) }
                ?? Phrase(.problemRateLimitedLater)
            return Explained(message: message, fields: [:])
        }
        if problem.type == "invalid_credentials" {
            return Explained(message: Phrase(.problemInvalidCredentials), fields: [:])
        }
        if problem.status >= 500 {
            return Explained(message: Phrase(.problemServer), fields: [:])
        }
        if problem.status == 422, let errors = problem.errors, !errors.isEmpty {
            var shown: [FieldName: Phrase] = [:]
            var elsewhere = false
            for error in errors {
                guard let name = FieldName(rawValue: error.field), fields.contains(name) else {
                    elsewhere = true
                    continue
                }
                if shown[name] == nil {
                    shown[name] = Phrase(words(for: name, code: error.code))
                }
            }
            return Explained(message: Phrase(elsewhere ? .problemUnexpected : .problemCheckFields), fields: shown)
        }
        return Explained(message: Phrase(.problemUnexpected), fields: [:])
    }

    /// `field.<field>.<code>`, with the codes that share words, and `field.other` for a code without words of its own.
    static func words(for field: FieldName, code: String) -> TextKey {
        let shared: String
        switch (field, code) {
        case (.startingBaseline, "wrong_type"):
            shared = "out_of_range"
        case (.target, "out_of_range"):
            shared = "must_be_below_baseline"
        default:
            shared = code
        }
        return TextKey(rawValue: "field.\(field.rawValue).\(shared)") ?? .fieldOther
    }

    /// The login's words for `error`: a `Retry-After` of more than 15 minutes means the address is locked for
    /// everybody, and a password reset (which clears that count) is offered.
    static func explainLogin(_ error: any Error) -> (problem: LoginProblem?, fields: [FieldName: Phrase]) {
        if let problem = error as? APIProblem, problem.status == 429, let seconds = problem.retryAfterSeconds, seconds > deviceLimitSeconds {
            return (LoginProblem(text: Phrase(.loginLockedForEverybody, .number(minutesToWait(seconds))), offersReset: true), [:])
        }
        let explained = explain(error, fields: [.email, .password])
        return (explained.message.map { LoginProblem(text: $0, offersReset: false) }, explained.fields)
    }

    /// Whether `error` says that the consent texts this build shows are not the ones in force any more (LEG-03).
    static func isOutdatedConsent(_ error: any Error) -> Bool {
        guard let problem = error as? APIProblem, problem.status == 422 else {
            return false
        }
        return (problem.errors ?? []).contains { $0.field.hasPrefix("consents.") && $0.code == "outdated_version" }
    }
}

/// The address and the name as they are checked and sent: without the white space around them.
func trimmed(_ text: String) -> String {
    text.trimmingCharacters(in: .whitespacesAndNewlines)
}
