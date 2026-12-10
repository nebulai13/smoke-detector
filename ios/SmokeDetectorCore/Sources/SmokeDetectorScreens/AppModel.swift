import Foundation
import Observation
import SmokeDetectorCore

/// The shell of the app and the account gate (HLD §6.2 "The shell", "Starting without a connection", "Routes and
/// guards", "The account gate", "Language"; web: `AppShell.tsx`, `AccountGate.tsx`, `lastAccount.ts`,
/// `deviceMemory.ts`). Decides which screen is shown (`route`); the screen models of the signed-out screens and of
/// the onboarding are made with it (`LoginModel(app:)`, …).
///
/// What it must do (the tests in `StartTests`, `OfflineStartTests`, `OnboardingTests` say it exactly):
///
/// - **`start()`**: `route` is `.loading` until it is known who is signed in (`services.session.restore()`).
///   - Signed out: `.login`.
///   - Signed in: the account is loaded (`GET /me`, with `services.api`), meanwhile still `.loading`. Then the device
///     remembers the account (`LastAccountStore.remember`, its id only), `account` is set, the app speaks its
///     `locale`, and `route` is `.onboarding` without a plan, `.home` with one. With a plan, the account's logbook is
///     sent once (`services.logbook(for:).sync()`; on the web the dashboard does this when it opens), so that logs
///     made without a connection go out; a failure of that sync is not shown here.
///   - `restore()` throws `NetworkError` and `LastAccountStore.lastAccount()` has an id: `.offlineStart(accountId:)`.
///   - Any other failure of `restore()` or of `GET /me` (no connection and no remembered account, a 5xx, …):
///     `.startFailed`, with the words of the problem in `problem` (`Problems.swift`).
/// - **`tryAgain()`**: does again what failed. From `.offlineStart` the screen stays while the retry is on its way
///   (`retrying` true); a retry that fails for lack of a connection again keeps `.offlineStart` (same account) and
///   says `offline.stillOffline` in `offlineNotice`; signed in it goes on as `start()` does (any account; the logs
///   of another account are never sent with this one's token: the logbook of an account sends with its own API);
///   signed out it is `.login`.
/// - **`handle(.connectionRestored)`** at `.offlineStart` is a `tryAgain()`; any other event, or another route,
///   does nothing here.
/// - **Following the session** (`services.session.onChange`, subscribed in `init`; the listener may be called on
///   any thread and must hop to the main actor): whenever the status becomes `signedOut` the device forgets the
///   account last signed in (`LastAccountStore.forget()`), `account` is `nil`, and `route` is `.login`. So a session
///   that ends while the app is open (a refused renewal) leads to the login. When it becomes `signedIn` outside
///   `start()` and `tryAgain()` (a login of `LoginModel`), the account is loaded and the app goes on as `start()` does.
/// - **`show(_:)`**: what a link or a button of a screen asks for (the web's links and addresses), with the guards:
///   signed out, only `Route.forGuests` (anything else is `.login`); signed in without a plan, only `.onboarding`;
///   with a plan, `.home` for anything of a guest or the onboarding. `.loading`, `.startFailed` and `.offlineStart`
///   cannot be asked for.
/// - **`logOut()`**: the web's `logOutHere`: empties the account's logbook on this device
///   (`services.logbook(for:).clear()`; a logbook that cannot be opened or emptied does not stop the logout),
///   forgets what the device keeps for the account (`AccountDeviceData.forget`), then `services.session.logOut()`.
///   Then `.login` (by following the session). Push devices are not removed: the app has no notifications yet.
/// - **`planIsMissing()`**: an answer `plan_required` (409) somewhere (the dashboard, later) marks the account as
///   without a plan: `.onboarding`.
/// - **`language`**: the account's `locale` while an account is loaded, the device's otherwise (also at the offline
///   start: the account's language is not known without a connection).
@MainActor
@Observable
public final class AppModel {
    public let services: Services
    /// The language of the device (see `Language`).
    public let deviceLanguage: Language
    /// The IANA time zone of the device, sent with a registration (`TimeZone.current.identifier` in the app).
    public let timeZone: String
    @ObservationIgnored let lastAccount: any LastAccountStore
    @ObservationIgnored let accountData: any AccountDeviceData

    /// The screen shown.
    public private(set) var route: Route = .loading
    /// The account of whoever is signed in, once it is loaded; `nil` otherwise.
    public private(set) var account: Me?
    /// At `.startFailed`: why.
    public private(set) var problem: Phrase?
    /// At `.offlineStart`: a retry is on its way ("Try again" is busy, the screen stays).
    public private(set) var retrying = false
    /// At `.offlineStart`: `offline.stillOffline` after a retry that found no connection either; `nil` otherwise.
    public private(set) var offlineNotice: Phrase?

    public init(services: Services, lastAccount: any LastAccountStore, accountData: any AccountDeviceData, language: Language, timeZone: String) {
        self.services = services
        self.lastAccount = lastAccount
        self.accountData = accountData
        deviceLanguage = language
        self.timeZone = timeZone
    }

    /// The language the screens speak now.
    public var language: Language {
        deviceLanguage
    }

    public func start() async {}

    public func tryAgain() async {}

    public func handle(_ event: AppEvent) async {}

    public func show(_ route: Route) {}

    public func logOut() async {}

    public func planIsMissing() {}

    /// `PUT /me/plan` answered with the account (`OnboardingModel`): it replaces the loaded one, and the app goes to
    /// `.home`.
    func accountSaved(_ me: Me) {}
}
