// NOT COMPILED: this file was written on Linux, where there is no SwiftUI, no Network framework and no Xcode. It has
// never been built. The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first
// check.
//
// The app: puts the parts together (HLD §6.5) and shows `RootView`.
// - The services of the core: `URLSessionTransport`, the Keychain `TokenStore`, `UserDefaults` flags, a file logbook
//   per user.
// - On the first launch after an install the Keychain item left by an earlier install is removed first
//   (`InstallMarker`), before anything reads it.
// - The connection: `NWPathMonitor` reports "the connection is back" to `AppModel.handle(_:)` (the offline start
//   tries again by itself).
// Not yet: `BGAppRefreshTask`, APNs and the scene phase (they come with the dashboard).

import Network
import os
import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

@main
struct SmokeDetectorApp: App {
    @State private var app: AppModel
    @State private var connection = ConnectionWatch()

    /// The API of the server (`api/openapi.yaml`, `servers`).
    private static let baseURL = URL(string: "https://smoke-detector.witch13.org/api/v1")!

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
            try FileLogbookStore(userId: userId, directory: FileLogbookStore.defaultDirectory())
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
                    connection.start { [app] in
                        Task { @MainActor in
                            await app.handle(.connectionRestored)
                        }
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
