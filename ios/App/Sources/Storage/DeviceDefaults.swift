// NOT COMPILED IN THE APP on the build machine of step 9 (Linux: no Xcode). Foundation only: an earlier version was
// compiled on Linux in a throwaway package against the core; it has never run on a device. The first Mac build is its
// first check.
//
// The small notes of the device, in `UserDefaults` (HLD §6.5): the note "a logout is owed" (`DeviceFlags`, the core's),
// the account last signed in here (`LastAccountStore`), the product an account logged last (`LastProductStore`) and
// what the app keeps per account (`AccountDeviceData`). None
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

    /// The product an account logged last (the web: `smoke-detector.last-product.<userId>`).
    static func lastProduct(of userId: String) -> String {
        "smoke-detector.last-product.\(userId)"
    }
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

/// The product an account logged last on this device, per account (FR-LOG-01).
struct DefaultsLastProducts: LastProductStore {
    func lastProduct(of userId: String) -> ProductType? {
        UserDefaults.standard.string(forKey: DefaultsKey.lastProduct(of: userId)).flatMap(ProductType.init(rawValue:))
    }

    func remember(_ product: ProductType, of userId: String) {
        UserDefaults.standard.set(product.rawValue, forKey: DefaultsKey.lastProduct(of: userId))
    }

    func forget(userId: String) {
        UserDefaults.standard.removeObject(forKey: DefaultsKey.lastProduct(of: userId))
    }
}

/// What the app keeps per account besides the logbook: the product logged last (also forgotten by a logout of the
/// onboarding, which does not go through the dashboard). The badges shown and the like will be forgotten here too.
struct DefaultsAccountData: AccountDeviceData {
    func forget(userId: String) async {
        DefaultsLastProducts().forget(userId: userId)
    }
}
