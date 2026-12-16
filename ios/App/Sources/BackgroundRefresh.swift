// Sending the waiting logs in the background (FR-LOG-02, NFR-03; HLD §6 "Background sync", §6.5): the app's side of
// `BackgroundSend`. What is decided (for whom, whether at all, with which session) is the package's; here the task is
// asked for and run.
//
// - The task: a `BGAppRefreshTask` named `<bundle id>.send-logs` (`project.yml` permits it in the Info.plist as
//   `$(PRODUCT_BUNDLE_IDENTIFIER).send-logs`, with the background mode `fetch`). It is registered by SwiftUI's
//   `.backgroundTask(.appRefresh(_:))` on the app's scene (`SmokeDetectorApp`), before the launch finishes. The run
//   uses the app's one `Services`: one session and one logbook per account in the process.
// - Asked for when the app goes to the background, and only while logs wait for the remembered account; otherwise a
//   request still pending is cancelled. After a run, asked for again if something still waits. Not before about 15
//   minutes: the system decides when, if at all.
// - Expiration: SwiftUI cancels the run's task when the system's time is up; `BackgroundSend.run()` then ends at once
//   (what is in the air settles in the logbook only when its answer comes; everything else stays pending). SwiftUI
//   completes the system's task, once, when the closure returns.
// - Logged: the outcome's name only (`sent`, `nothingWaits`, `notSent`) and a fixed line when the request cannot be
//   made. Never an id, a token or a count.
// - Before the first unlock after a reboot: `UserDefaults` may read as empty (no remembered account: nothing to do),
//   the logbook file (`completeUntilFirstUserAuthentication`) cannot be opened and the Keychain item
//   (`AfterFirstUnlockThisDeviceOnly`) cannot be read: `BackgroundSend` answers `.notSent` without a request. The
//   install marker (`InstallMarker`) does nothing then either; a token left by an earlier install is never used here,
//   because the remembered account is written only by a sign-in of this install (its `UserDefaults` are new).
//
// UNVERIFIED on a device: that the system runs the task at all (it decides by the app's use, the battery and the
// network), and a run while the phone is locked.

import BackgroundTasks
import Foundation
import os
import SmokeDetectorScreens

enum BackgroundRefresh {
    /// The task's name: the bundle id and `.send-logs`, as in the Info.plist's `BGTaskSchedulerPermittedIdentifiers`.
    static let identifier = (Bundle.main.bundleIdentifier ?? "org.example.smokedetector") + ".send-logs"

    /// The earliest a run may begin after it is asked for.
    private static let delay: TimeInterval = 15 * 60

    private static let log = Logger(subsystem: Bundle.main.bundleIdentifier ?? "smoke-detector", category: "background")

    /// Asks the system for a run while logs wait for the remembered account; cancels a request otherwise.
    static func askIfWanted(_ sender: BackgroundSend) async {
        guard await sender.isWanted() else {
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: identifier)
            return
        }
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: delay)
        do {
            // Replaces a request of the same name that is still pending.
            try BGTaskScheduler.shared.submit(request)
        } catch {
            // The simulator answers "unavailable"; a device without Background App Refresh too. Nothing else to do.
            log.notice("background send: the system took no request")
        }
    }

    /// The run the system started (`.backgroundTask(.appRefresh(identifier))`).
    static func run(_ sender: BackgroundSend) async {
        let outcome = await sender.run()
        log.info("background send: \(outcome.rawValue, privacy: .public)")
        await askIfWanted(sender)
    }
}
