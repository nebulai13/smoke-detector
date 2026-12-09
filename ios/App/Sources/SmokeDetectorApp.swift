// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built.
// The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// A placeholder screen that only shows that the app links the core package (`ios/SmokeDetectorCore`). The
// screens, the Keychain `TokenStore`, the SwiftData `LogbookStore`, the `URLSessionTransport` wiring, the
// auto-sync events (`NWPathMonitor`, `scenePhase`) and `BGAppRefreshTask` come in later parts of step 9 (HLD §6.5).

import SmokeDetectorCore
import SwiftUI

@main
struct SmokeDetectorApp: App {
    var body: some Scene {
        WindowGroup {
            PlaceholderView()
        }
    }
}

struct PlaceholderView: View {
    var body: some View {
        VStack(spacing: 12) {
            Text(verbatim: "Smoke Detector")
                .font(.largeTitle)
            // Uses the package, so a missing link fails the build.
            Text(verbatim: "Core linked: up to \(Logbook.syncBatchSize) logs per sync.")
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
        .padding()
    }
}
