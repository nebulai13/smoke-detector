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

/// What a screen still has to build: every screen model of this slice is declared, and none is built yet. The
/// screen models' actions do not throw (what goes wrong is state: a `Phrase`), so their placeholders do nothing and
/// leave the state as it was; this is thrown where a placeholder has to throw.
public struct NotBuiltYet: Error, Equatable, Sendable {
    public var what: String

    public init(_ what: String) {
        self.what = what
    }
}
