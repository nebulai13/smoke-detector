// Run in the simulator. UNVERIFIED: the early launch (before the first unlock) needs a device (README "What only a
// device can show").
//
// The Keychain outlives the app, `UserDefaults` does not (README "What cannot be verified on Linux"). A refresh token
// left from an earlier install has lost its note "a logout is owed", so on the first launch after an install (the
// marker in `UserDefaults` is missing) the app's Keychain item is removed before anything reads it.
//
// UNVERIFIED, and the reason for the care below: iOS may launch the app before the first unlock after a reboot
// (prewarming, a background launch). Then the protected data is not available: `UserDefaults` may read as empty (the
// marker looks missing) and the Keychain item, readable after the first unlock only, answers
// `errSecInteractionNotAllowed`. Taking that for a fresh install would wipe or log out a valid session. So: while the
// protected data is not available nothing is done, and a Keychain that says "not now" is "cannot tell"; the marker is
// written only once the question was really answered, or when somebody signs in (`noteLogin`): after a launch that
// could not tell, the token of that login would look like a leftover at the next one. The question is not asked again
// in such a process after the unlock: its `UserDefaults` may go on reading as empty.

import Foundation
import Security
import SmokeDetectorCore
import UIKit

enum InstallMarker {
    /// Somebody signed in here: from now on the token in the Keychain is this install's own.
    static func noteLogin() {
        UserDefaults.standard.set(true, forKey: DefaultsKey.installed)
    }

    @MainActor
    static func clearLeftoversOfAnEarlierInstall(tokens: any TokenStore, flags: any DeviceFlags) {
        // Before the first unlock nothing here can be trusted: the next launch asks again.
        guard UIApplication.shared.isProtectedDataAvailable else {
            return
        }
        guard !UserDefaults.standard.bool(forKey: DefaultsKey.installed) else {
            return
        }
        do {
            try tokens.removeRefreshToken()
        } catch let error as KeychainError where error.status == errSecInteractionNotAllowed {
            // "Not now": cannot tell. Nothing is removed, nothing is noted, the marker stays unwritten.
            return
        } catch {
            // It cannot be removed: the logout is noted as owed instead, so the next start delivers a logout for that
            // token and never renews it.
            flags.setLogoutOwed(true)
        }
        UserDefaults.standard.set(true, forKey: DefaultsKey.installed)
    }
}
