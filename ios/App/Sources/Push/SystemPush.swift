// Push through APNs has never been run. It also needs the "Push Notifications" capability (the `aps-environment`
// entitlement), which only an account of the paid Apple Developer Program can sign (the owner's issue; see
// `project.yml`).
//
// Push on the device behind the protocols of the package (`PushPermission`, `PushRegistration`; HLD §4.15, §6.5):
// - The permission is `UNUserNotificationCenter`'s, asked only by `ask()` (the button in the settings).
// - The registration is `UIApplication.registerForRemoteNotifications`; the device token arrives at the app delegate,
//   which hands it to `PushTokenBroker`, where `register()` waits for it (the waiter is listed before the system is
//   asked; a time limit; `unregister()` ends the waiting).
// - A tapped notification: the delegate reads the notification's `type` from its `userInfo` and nothing else (never an
//   id into a route or a log) and hands it to `AppModel.openNotification(type:)`.

import Foundation
import os
import SmokeDetectorScreens
import UIKit
@preconcurrency import UserNotifications

/// The system's permission for this app's notifications.
struct SystemPushPermission: PushPermission {
    func current() async -> PushPermissionState {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        return Self.state(of: settings.authorizationStatus)
    }

    func ask() async -> PushPermissionState {
        // Asked only here: the button "Turn on notifications on this device".
        let granted = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        return granted ? .allowed : await current()
    }

    private static func state(of status: UNAuthorizationStatus) -> PushPermissionState {
        switch status {
        case .authorized, .provisional, .ephemeral: .allowed
        case .denied: .denied
        case .notDetermined: .notAsked
        @unknown default: .notAsked
        }
    }
}

/// Where the device token of a registration arrives (from the app delegate) and `register()` waits for it.
///
/// - The waiter is in the list BEFORE the system is asked (`registerForRemoteNotifications()`), so an answer that comes
///   at once finds it.
/// - A token that arrives while nobody waits (the system may hand one over again by itself) is kept and given to the
///   next waiter. A failure with nobody waiting is not kept: it says nothing about the next attempt, which asks the
///   system again anyway.
/// - `unregister()` ends every waiter with a failure and forgets a kept token.
/// - A waiter gets a failure after the time limit (`PushSetup.timeLimit`): the system may never answer (no network, no
///   entitlement), and nobody waits for ever.
final class PushTokenBroker: @unchecked Sendable {
    static let shared = PushTokenBroker()

    struct TimedOut: Error {}
    struct Ended: Error {}

    private let lock = NSLock()
    private var waiting: [UUID: CheckedContinuation<String, any Error>] = [:]
    private var kept: String?

    /// Waits for the next token: puts the waiter in the list, then calls `ask` on the main actor.
    func token(within limit: Duration, ask: @escaping @MainActor @Sendable () -> Void) async throws -> String {
        let id = UUID()
        return try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<String, any Error>) in
            let early = lock.withLock { () -> String? in
                if let token = kept {
                    kept = nil
                    return token
                }
                waiting[id] = continuation
                return nil
            }
            // Asked after the waiter is in the list (also with a kept token: the registration is made again).
            Task { @MainActor in ask() }
            if let early {
                continuation.resume(returning: early)
                return
            }
            Task { [weak self] in
                try? await Task.sleep(for: limit)
                self?.end(id, with: .failure(TimedOut()))
            }
        }
    }

    /// From the app delegate: the token or the failure of a registration.
    func deliver(_ result: Result<String, any Error>) {
        let all = lock.withLock { () -> [CheckedContinuation<String, any Error>] in
            defer { waiting = [:] }
            if waiting.isEmpty, case let .success(token) = result {
                kept = token
            }
            return Array(waiting.values)
        }
        for continuation in all {
            continuation.resume(with: result)
        }
    }

    /// The registration was ended: nobody waits for its token any more.
    func unregistered() {
        let all = lock.withLock { () -> [CheckedContinuation<String, any Error>] in
            defer {
                waiting = [:]
                kept = nil
            }
            return Array(waiting.values)
        }
        for continuation in all {
            continuation.resume(throwing: Ended())
        }
    }

    private func end(_ id: UUID, with result: Result<String, any Error>) {
        let continuation = lock.withLock { waiting.removeValue(forKey: id) }
        continuation?.resume(with: result)
    }
}

/// The registration with Apple's push service.
struct SystemPushRegistration: PushRegistration {
    /// How long `register()` waits for the token: the same limit as `PushSetup.timeLimit`.
    var timeLimit: Duration = .seconds(30)

    func isRegistered() async -> Bool {
        await MainActor.run { UIApplication.shared.isRegisteredForRemoteNotifications }
    }

    func register() async throws -> String {
        try await PushTokenBroker.shared.token(within: timeLimit) {
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    func unregister() async {
        PushTokenBroker.shared.unregistered()
        await MainActor.run { UIApplication.shared.unregisterForRemoteNotifications() }
    }
}

/// The app delegate (`@UIApplicationDelegateAdaptor`): the device token, and the tap on a notification. On the main
/// actor (as `UIApplicationDelegate` is); the notification center's callbacks are `nonisolated` and hop over with the
/// type, a `String`, only.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    /// Set by the app (on the main actor) once the `AppModel` exists: where a tapped notification's type goes. A tap
    /// that launched the app before that waits in `pendingTap` and is handed over when it is set.
    var openNotification: ((String?) -> Void)? {
        didSet {
            if let openNotification, let pending = pendingTap {
                pendingTap = nil
                openNotification(pending.type)
            }
        }
    }
    private var pendingTap: Tap?

    /// A tap kept until the app can take it (its type may be `nil`, so it needs a box of its own).
    private struct Tap {
        let type: String?
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        // The token as hexadecimal text; a credential: never logged.
        let token = deviceToken.map { String(format: "%02x", $0) }.joined()
        PushTokenBroker.shared.deliver(.success(token))
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: any Error) {
        PushTokenBroker.shared.deliver(.failure(error))
    }

    /// A tapped notification: its `type` alone decides the screen (`PushTarget`); no id is read. The response (not
    /// `Sendable`) stays here; only the `String` goes to the main actor. The form with the completion handler, not the
    /// `async` one: UIKit draws in the handler and must get it on the main thread, and the `async` form calls it on a
    /// thread of its own when the app was not in front (the app crashed: "Call must be made on main thread").
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping @Sendable () -> Void
    ) {
        let type = response.notification.request.content.userInfo["type"] as? String
        Task { @MainActor in
            self.tapped(type)
            completionHandler()
        }
    }

    /// A notification while the app is in front: shown as a banner (the server sent it on purpose).
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }

    private func tapped(_ type: String?) {
        if let openNotification {
            openNotification(type)
        } else {
            pendingTap = Tap(type: type)
        }
    }
}
