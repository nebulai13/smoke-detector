// Where the app is (HLD §6.2 "Routes and guards", in the app's terms): the screen `AppModel` shows. The web has
// addresses (`/login`, `/onboarding`, …) and a back button; the app has these values, and the guards of the web's
// routes are rules of `AppModel`: whatever is asked for (`AppModel.show(_:)`), somebody signed out sees only the
// screens of `Route.forGuests`, somebody signed in without a plan the onboarding, and somebody with a plan never
// those of a guest or the onboarding.
//
// There is no "page not found" (no addresses), and no page behind a mail link: in this step the links of the mails
// (confirming the address, setting a new password) open the web page, not the app.

public enum Route: Hashable, Sendable {
    /// Finding out who is signed in (restoring the session), or loading the account: "Loading" and nothing else.
    case loading
    /// The session could not be restored, or the account could not be loaded: "Smoke Detector cannot start", the
    /// problem in words (`AppModel.problem`) and "Try again".
    case startFailed
    /// No connection at the start, and this device remembers the account last signed in here (HLD §6.2 "Starting
    /// without a connection"): `OfflineStartModel`. The id is never shown.
    case offlineStart(accountId: String)
    case login
    case register
    case forgotPassword
    /// Signed in without a plan (`Me.onboardingComplete` false): `OnboardingModel`.
    case onboarding
    /// Signed in with a plan: the dashboard, `DashboardModel(app:products:)` for `AppModel.account` (slice 2).
    case home

    /// The screens of somebody who is signed out.
    public static let forGuests: Set<Route> = [.login, .register, .forgotPassword]
}
