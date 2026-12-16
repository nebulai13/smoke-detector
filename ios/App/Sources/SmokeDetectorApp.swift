// NOT COMPILED: this file was written on Linux, where there is no SwiftUI, no Network framework and no Xcode. It has
// never been built. The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first
// check.
//
// The app: puts the parts together (HLD §6.5) and shows `RootView`.
// - The services of the core: `URLSessionTransport`, the Keychain `TokenStore`, `UserDefaults` flags, a file logbook
//   per user.
// - On the first launch after an install the Keychain item left by an earlier install is removed first
//   (`InstallMarker`), before anything reads it, and never before the first unlock.
// - The connection: `NWPathMonitor` posts `.connectionRestored`; `AppModel.handle(_:)` hears it (the offline start
//   tries again by itself) and so does the dashboard (it sends what waits). The scene phase and the device's midnight
//   are the dashboard's (`DashboardView`).
// - Invite links (`AppModel.openLink(_:)`): the app's own scheme `smokedetector://invite#<code>` (`onOpenURL`, declared
//   in `project.yml`) and a universal link `https://<app>/invite#<code>` (`onContinueUserActivity`). A universal link
//   needs the associated domain and the server's `apple-app-site-association`: not set up (deployment checklist).
// - Push: `AppModel.push` (the system's permission, APNs, the device id and the owner in `UserDefaults`), the app
//   delegate for the device token and a tapped notification (`Push/SystemPush.swift`); storage problems are logged by
//   `LoggerStorageReporter`.
// - Sending the waiting logs in the background (`BackgroundRefresh.swift`): a `BGAppRefreshTask` asked for when the app
//   goes to the background while logs wait, run with the same `Services` as the screens.

import Network
import os
import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI
import UIKit

@main
struct SmokeDetectorApp: App {
    /// The device token of push, and the tap on a notification (`Push/SystemPush.swift`).
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var app: AppModel
    @State private var connection = ConnectionWatch()
    @Environment(\.scenePhase) private var scenePhase
    /// The background run's decisions, on the same `Services` and `LastAccountStore` as `app`.
    private let backgroundSend: BackgroundSend

    /// The API of the server this build talks to. No server is named in the code: the address comes from the build
    /// setting `SMOKE_DETECTOR_API_BASE_URL` (`project.yml` puts it into the Info.plist as `APIBaseURL`). A debug
    /// build talks to a server on the development machine; a release build has no default, so that a test run can
    /// never write into real accounts and a release without a server is noticed at its first start. NOT COMPILED.
    private static let baseURL: URL = {
        guard let text = Bundle.main.object(forInfoDictionaryKey: "APIBaseURL") as? String,
              !text.isEmpty, let url = URL(string: text) else {
            fatalError("This build names no server: set SMOKE_DETECTOR_API_BASE_URL (see ios/README.md).")
        }
        return url
    }()

    init() {
        let tokens = KeychainTokenStore()
        let flags = DefaultsDeviceFlags()
        InstallMarker.clearLeftoversOfAnEarlierInstall(tokens: tokens, flags: flags)
        let services = Services(
            baseURL: Self.baseURL,
            transport: URLSessionTransport(),
            tokenStore: tokens,
            flags: flags
        ) { userId in
            try LogbookFiles.open(userId: userId)
        }
        let lastAccount = DefaultsLastAccount()
        backgroundSend = BackgroundSend(services: services, lastAccount: lastAccount)
        let model = AppModel(
            services: services,
            lastAccount: lastAccount,
            accountData: DefaultsAccountData(),
            language: Self.deviceLanguage(),
            timeZone: TimeZone.current.identifier
        )
        // Set once, before the start: push on this device and where storage problems are logged.
        model.push = PushSetup(
            permission: SystemPushPermission(),
            registration: SystemPushRegistration(),
            device: DefaultsDeviceIdentity(),
            owner: DefaultsPushOwner()
        )
        model.storageReporter = LoggerStorageReporter()
        // A logbook that cannot be opened is deleted all the same at a logout and after a deletion (G1).
        model.eraseLogbookFiles = { userId in
            try LogbookFiles.erase(userId: userId)
        }
        _app = State(initialValue: model)
    }

    var body: some Scene {
        WindowGroup {
            RootView(app: app)
                .task { @MainActor in
                    // A tapped notification leads by its type alone, through the guards (held by the model while the
                    // account is not known yet, G6). Set on the main actor, where the delegate reads it.
                    appDelegate.openNotification = { [app] type in
                        app.openNotification(type: type)
                    }
                    connection.start {
                        Task { @MainActor in
                            NotificationCenter.default.post(name: .connectionRestored, object: nil)
                        }
                    }
                }
                .onReceive(NotificationCenter.default.publisher(for: .connectionRestored)) { _ in
                    Task { await app.handle(.connectionRestored) }
                }
                // A universal link may come through both `onOpenURL` and the activity: `AppModel.openLink` makes the same
                // link one question and one request (I4).
                .onOpenURL { url in
                    app.openLink(url)
                }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                    if let url = activity.webpageURL {
                        app.openLink(url)
                    }
                }
        }
        // Into the background: a background run is asked for while logs wait, and cancelled otherwise.
        .onChange(of: scenePhase) { _, phase in
            guard phase == .background else {
                return
            }
            Task { [backgroundSend] in
                await BackgroundRefresh.askIfWanted(backgroundSend)
            }
        }
        // Registered with the system by SwiftUI before the launch finishes; cancelled when the system's time is up.
        .backgroundTask(.appRefresh(BackgroundRefresh.identifier)) { [backgroundSend] in
            await BackgroundRefresh.run(backgroundSend)
        }
    }

    /// German when German comes before English in the preferred languages (as the web does with the browser's),
    /// English otherwise.
    private static func deviceLanguage() -> Language {
        for identifier in Locale.preferredLanguages {
            switch Locale(identifier: identifier).language.languageCode?.identifier {
            case "de":
                return .de
            case "en":
                return .en
            default:
                continue
            }
        }
        return .en
    }
}

extension Notification.Name {
    /// The connection is back (`ConnectionWatch`), posted on the main thread.
    static let connectionRestored = Notification.Name("smoke-detector.connection-restored")
}

/// Watches the network path and calls `onRestored` when it becomes `satisfied` after it was not. Started once, also
/// when the view's task runs again. `@unchecked`: `NWPathMonitor` is documented as safe to use from any queue, and
/// everything else here is behind a lock.
final class ConnectionWatch: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let started = OSAllocatedUnfairLock(initialState: false)
    /// Whether the last path was satisfied; `nil` before the first one.
    private let wasSatisfied = OSAllocatedUnfairLock<Bool?>(initialState: nil)

    func start(_ onRestored: @escaping @Sendable () -> Void) {
        let first = started.withLock { started -> Bool in
            defer { started = true }
            return !started
        }
        guard first else {
            return
        }
        monitor.pathUpdateHandler = { [wasSatisfied] path in
            let satisfied = path.status == .satisfied
            let restored = wasSatisfied.withLock { before -> Bool in
                defer { before = satisfied }
                return before == false && satisfied
            }
            if restored {
                onRestored()
            }
        }
        monitor.start(queue: DispatchQueue(label: "smoke-detector.connection"))
    }

    deinit {
        monitor.cancel()
    }
}
