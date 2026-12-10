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
// Not yet: `BGAppRefreshTask` and APNs.

import Network
import os
import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

@main
struct SmokeDetectorApp: App {
    @State private var app: AppModel
    @State private var connection = ConnectionWatch()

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
        _app = State(initialValue: AppModel(
            services: services,
            lastAccount: DefaultsLastAccount(),
            accountData: DefaultsAccountData(),
            language: Self.deviceLanguage(),
            timeZone: TimeZone.current.identifier
        ))
    }

    var body: some Scene {
        WindowGroup {
            RootView(app: app)
                .task {
                    connection.start {
                        Task { @MainActor in
                            NotificationCenter.default.post(name: .connectionRestored, object: nil)
                        }
                    }
                }
                .onReceive(NotificationCenter.default.publisher(for: .connectionRestored)) { _ in
                    Task { await app.handle(.connectionRestored) }
                }
                .onOpenURL { url in
                    app.openLink(url)
                }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                    if let url = activity.webpageURL {
                        app.openLink(url)
                    }
                }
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
