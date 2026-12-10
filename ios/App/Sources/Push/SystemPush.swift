// NOT COMPILED: this file was written on Linux, where there is no UIKit, no UserNotifications and no Xcode. It has
// never been built and never run. Push also needs the "Push Notifications" capability (the `aps-environment`
// entitlement), which only an account of the paid Apple Developer Program can sign (the owner's issue; see
// `project.yml`). The first build on a Mac is its first check.
//
// Push on the device behind the protocols of the package (`PushPermission`, `PushRegistration`; HLD §4.15, §6.5):
// - The permission is `UNUserNotificationCenter`'s, asked only by `ask()` (the button in the settings).
// - The registration is `UIApplication.registerForRemoteNotifications`; the device token arrives at the app delegate,
//   which hands it to `PushTokenBroker`, where `register()` waits for it.
// - A tapped notification: the delegate reads the notification's `type` from its `userInfo` and nothing else (never an
//   id into a route or a log) and hands it to `AppModel.openNotification(type:)`.

import Foundation
import os
import SmokeDetectorScreens
import UIKit
import UserNotifications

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
final class PushTokenBroker: @unchecked Sendable {
    static let shared = PushTokenBroker()

    private let lock = NSLock()
    private var waiting: [CheckedContinuation<String, any Error>] = []

    func wait() async throws -> String {
        try await withCheckedThrowingContinuation { continuation in
            lock.withLock { waiting.append(continuation) }
        }
    }

    func deliver(_ result: Result<String, any Error>) {
        let all = lock.withLock { () -> [CheckedContinuation<String, any Error>] in
            defer { waiting = [] }
            return waiting
        }
        for continuation in all {
            continuation.resume(with: result)
        }
    }
}

/// The registration with Apple's push service.
struct SystemPushRegistration: PushRegistration {
    func isRegistered() async -> Bool {
        await MainActor.run { UIApplication.shared.isRegisteredForRemoteNotifications }
    }

    func register() async throws -> String {
        async let token = PushTokenBroker.shared.wait()
        await MainActor.run { UIApplication.shared.registerForRemoteNotifications() }
        return try await token
    }

    func unregister() async {
        await MainActor.run { UIApplication.shared.unregisterForRemoteNotifications() }
    }
}

/// The app delegate (`@UIApplicationDelegateAdaptor`): the device token, and the tap on a notification.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    /// Set by the app once the `AppModel` exists: where a tapped notification's type goes. A tap that launched the app
    /// before that waits in `pendingType` and is handed over when it is set.
    @MainActor var openNotification: ((String?) -> Void)? {
        didSet {
            if let openNotification, let pending = pendingType {
                pendingType = nil
                openNotification(pending)
            }
        }
    }
    @MainActor private var pendingType: String??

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

    /// A tapped notification: its `type` alone decides the screen (`PushTarget`); no id is read.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let type = response.notification.request.content.userInfo["type"] as? String
        await MainActor.run {
            if let openNotification {
                openNotification(type)
            } else {
                pendingType = .some(type)
            }
        }
    }

    /// A notification while the app is in front: shown as a banner (the server sent it on purpose).
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }
}
