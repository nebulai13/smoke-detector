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

    // MARK: - slice 3: the main menu of the signed-in app
    //
    // The web's menu (`MainLayout.tsx`, HLD §6.2 "The main menu"): Today, Friends, Duels, Leagues, More (a tab bar in
    // the app). The guards are those of `.home`: `AppModel.show(_:)` opens these for somebody with a plan, the onboarding
    // for somebody without one, the login for somebody signed out. "More" leads to the feed, the progress and the
    // settings (later slices).

    /// The friends screen (`FriendsModel`).
    case friends
    /// The duels screen (`DuelsModel`).
    case duels
    /// The leagues screen (`LeaguesModel`).
    case leagues
    /// "More".
    case more

    /// The entries of the main menu, in order: Today (`.home`), Friends, Duels, Leagues, More.
    public static let mainMenu: [Route] = [.home, .friends, .duels, .leagues, .more]

    /// The entry of the main menu that is current on this screen (the selected tab); `nil` where the menu is not shown
    /// (the screens of a guest, the onboarding, the start).
    public var menuEntry: Route? {
        if Route.morePages.contains(self) {
            return .more
        }
        return Route.mainMenu.contains(self) ? self : nil
    }

    /// The words of an entry of the main menu (`nav.today`, `nav.friends`, …); `nil` for any other route.
    public var menuLabel: TextKey? {
        switch self {
        case .home: .navToday
        case .friends: .navFriends
        case .duels: .navDuels
        case .leagues: .navLeagues
        case .more: .navMore
        default: nil
        }
    }

    // MARK: - slice 4: the pages behind "More"
    //
    // `.more` lists them (`MoreModel`); each is a page of its own whose back button leads to "More" (`parent`), and on
    // each the main menu marks "More" (`menuEntry` is `.more`). The guards are those of `.home`: `AppModel.show(_:)` opens
    // them for somebody with a plan, the onboarding for somebody without one, the login for somebody signed out. A
    // tapped notification leads to one of them by its type (`PushTarget`).

    /// The feed (`FeedModel`).
    case feed
    /// Badges and health milestones (`ProgressModel`).
    case progress
    /// The settings (`SettingsModel`).
    case settings

    /// Where the back button of this page leads: `.more` for the feed, the progress and the settings; `nil` for a page
    /// without one (the entries of the main menu, the screens of a guest, the start).
    public var parent: Route? {
        switch self {
        case .feed, .progress, .settings: .more
        default: nil
        }
    }

    /// The pages behind "More".
    public static let morePages: Set<Route> = [.feed, .progress, .settings]
}
