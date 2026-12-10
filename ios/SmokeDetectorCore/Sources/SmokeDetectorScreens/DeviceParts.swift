import Foundation
import SmokeDetectorCore

// What slice 4 keeps on the device or asks of it, behind protocols (the app: `UserDefaults`, `UNUserNotificationCenter`,
// `UIApplication`; the tests: fakes). Declarations only: the app target implements them (`ios/App`, not compiled).

// MARK: - The badges shown

/// Which badges this account was shown on this device (FR-GAME-06: a badge is celebrated once; web:
/// `web/src/app/shownBadges.ts`). Per account, so that another account on the same phone has its own. The app keeps it
/// in `UserDefaults` under a key of the account, which its `AccountDeviceData.forget(userId:)` removes with the others:
/// a logout and an account deletion leave nothing of it. Synchronous, like `UserDefaults`; a storage that cannot be
/// read answers none (every visit then celebrates the badges of the last 14 days again).
public protocol ShownBadgesStore: Sendable {
    func shown(of userId: String) -> Set<BadgeKey>
    /// Adds badges to those this account was shown.
    func remember(_ badges: Set<BadgeKey>, of userId: String)
    func forget(userId: String)
}

// MARK: - What the app logs about its storage

/// Where the app reports what went wrong with the device's storage (A4, A5): the app's `Logger`, which writes
/// `report.logLine` and nothing else (no file name, no user id).
public protocol StorageReporter: Sendable {
    func report(_ report: StorageReport)
}

// MARK: - Push on the device (FR-NOTIF-01)

/// What the system says about notifications of this app.
public enum PushPermissionState: Sendable, Equatable {
    /// Nobody was asked yet (`UNAuthorizationStatus.notDetermined`).
    case notAsked
    /// `authorized` (also `provisional` and `ephemeral`).
    case allowed
    /// `denied`: the app does not ask again; the user can change it in the Settings app.
    case denied
}

/// The permission of the system (`UNUserNotificationCenter` in the app). The permission is the opt-in: it is asked
/// for only when the user presses the button (`ask()`), never when a screen opens.
public protocol PushPermission: Sendable {
    /// What the system says now; asks nobody.
    func current() async -> PushPermissionState
    /// The system's question (`requestAuthorization(options: [.alert, .sound, .badge])`); its answer.
    func ask() async -> PushPermissionState
}

/// The registration with Apple's push service (`UIApplication.registerForRemoteNotifications` and the delegate's
/// device token in the app).
public protocol PushRegistration: Sendable {
    /// Whether this installation is registered for remote notifications now.
    func isRegistered() async -> Bool
    /// Registers, and answers the APNs device token as hexadecimal text; throws when the system gives none.
    func register() async throws -> String
    /// `unregisterForRemoteNotifications`: this installation gets no pushes any more, whoever has its token.
    func unregister() async
}

/// The id of this installation (`DeviceRegistration.deviceId`): made once (a UUID, lowercase) and kept
/// (`UserDefaults`). It names the installation, not the user: no logout and no deletion forgets it.
public protocol DeviceIdentity: Sendable {
    func deviceId() -> String
}

/// Whose choice the push registration of this installation is: the id of the account that turned notifications on
/// here (`UserDefaults`), and nothing else. Nobody inherits it (LEG-03): a registration remembered for another account,
/// or for none, is ended at the start and when the settings open, without a request and without a question.
public protocol PushOwnerStore: Sendable {
    func owner() -> String?
    /// `nil` forgets it.
    func setOwner(_ userId: String?)
}

/// The parts of push the app hands to `AppModel.push` once at its start.
public struct PushSetup: Sendable {
    public var permission: any PushPermission
    public var registration: any PushRegistration
    public var device: any DeviceIdentity
    public var owner: any PushOwnerStore
    // The final audit (G3; NOT BUILT YET): how long turning on waits for the system's question, the token and the
    // server before it gives up with `settings.push.notOn`; `DeviceNotificationsModel.open()` waits no longer either.
    // The tests give a short one.
    public var timeLimit: Duration = .seconds(30)

    public init(permission: any PushPermission, registration: any PushRegistration, device: any DeviceIdentity, owner: any PushOwnerStore) {
        self.permission = permission
        self.registration = registration
        self.device = device
        self.owner = owner
    }
}

/// Where a tapped notification leads (FR-NOTIF-01; HLD §6.3 "Notifications", the web's `PATHS` of `sw/push.ts`). A push
/// carries a type, the server's words and at most the ids of a friend or a duel; the type ALONE decides the screen,
/// and nothing of the ids is shown or kept (the function never sees them).
///
/// `check_in_reminder`, `streak_at_risk`, `nudge` and any type this version does not know (or none): `.home`;
/// `duel_invitation`, `duel_started`, `duel_result`: `.duels`; `league_overtaken`: `.leagues`; `reaction`: `.feed`;
/// `badge_earned`: `.progress`. The app target reads `type` from the notification's `userInfo` and hands it to
/// `AppModel.openNotification(type:)`, which applies the guards (`show(_:)`).
public enum PushTarget {
    public static func route(forType type: String?) -> Route {
        switch type {
        case "duel_invitation", "duel_started", "duel_result": .duels
        case "league_overtaken": .leagues
        case "reaction": .feed
        case "badge_earned": .progress
        default: .home
        }
    }
}

/// A word for the login screen, in the language it was said in (FR-ACC-08: "Your account … is deleted." in the language
/// of the account that was deleted, while the login speaks the device's language again).
public struct LoginWord: Equatable, Sendable {
    public var text: Phrase
    public var language: Language

    public init(text: Phrase, language: Language) {
        self.text = text
        self.language = language
    }
}
