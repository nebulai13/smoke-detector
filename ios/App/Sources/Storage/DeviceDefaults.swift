// NOT COMPILED IN THE APP on the build machine of step 9 (Linux: no Xcode). Foundation only: it was compiled on Linux
// in a throwaway package against the core, but it has never run on a device. The first Mac build is its first check.
//
// The small notes of the device, in `UserDefaults` (HLD §6.5): the note "a logout is owed" (`DeviceFlags`, the core's),
// the account last signed in here (`LastAccountStore`) and what the app keeps per account (`AccountDeviceData`). None
// holds a token, a password or anything personal but the account's id. `UserDefaults.standard` is looked up at every
// call (it is safe from any thread), so these types hold nothing and are plainly `Sendable`.

import Foundation
import SmokeDetectorCore
import SmokeDetectorScreens

/// The keys, the same names as the web's `localStorage` keys where the web has the same note.
enum DefaultsKey {
    static let logoutOwed = "smoke-detector.logout-owed"
    static let lastAccount = "smoke-detector.last-account"
    /// Written on the first launch after an install, right after the Keychain item of the app was removed (see
    /// `InstallMarker`).
    static let installed = "smoke-detector.installed"
}

struct DefaultsDeviceFlags: DeviceFlags {
    func isLogoutOwed() -> Bool {
        UserDefaults.standard.bool(forKey: DefaultsKey.logoutOwed)
    }

    func setLogoutOwed(_ owed: Bool) {
        if owed {
            UserDefaults.standard.set(true, forKey: DefaultsKey.logoutOwed)
        } else {
            UserDefaults.standard.removeObject(forKey: DefaultsKey.logoutOwed)
        }
    }
}

/// The id of the account last signed in here, and nothing else (FR-LOG-02, NFR-03).
struct DefaultsLastAccount: LastAccountStore {
    func lastAccount() -> String? {
        guard let id = UserDefaults.standard.string(forKey: DefaultsKey.lastAccount), !id.isEmpty else {
            return nil
        }
        return id
    }

    func remember(_ userId: String) {
        UserDefaults.standard.set(userId, forKey: DefaultsKey.lastAccount)
    }

    func forget() {
        UserDefaults.standard.removeObject(forKey: DefaultsKey.lastAccount)
    }
}

/// What the app keeps per account besides the logbook: nothing yet (the dashboard will keep the product logged
/// last, the badges shown, …, under keys that end in the account's id, and forget them here).
struct DefaultsAccountData: AccountDeviceData {
    func forget(userId: String) async {}
}

/// The Keychain outlives the app, `UserDefaults` does not (README "What cannot be verified on Linux"). A refresh token
/// left from an earlier install has lost its note "a logout is owed", so on the first launch after an install
/// (the marker in `UserDefaults` is missing) the app's Keychain item is removed before anything reads it. When it
/// cannot be removed, the logout is noted as owed instead: then the next start delivers a logout for that token and
/// never renews it.
enum InstallMarker {
    static func clearLeftoversOfAnEarlierInstall(tokens: any TokenStore, flags: any DeviceFlags) {
        guard !UserDefaults.standard.bool(forKey: DefaultsKey.installed) else {
            return
        }
        do {
            try tokens.removeRefreshToken()
        } catch {
            flags.setLogoutOwed(true)
        }
        UserDefaults.standard.set(true, forKey: DefaultsKey.installed)
    }
}
