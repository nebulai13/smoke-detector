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

    /// The badges this account was shown on this device (the web: `smoke-detector.shown-badges.<userId>`).
    static func shownBadges(of userId: String) -> String {
        "smoke-detector.shown-badges.\(userId)"
    }

    /// Whose choice the push registration of this installation is: an account id, nothing else.
    static let pushOwner = "smoke-detector.push-owner"
    /// The id of this installation (a UUID made once). Names the installation, not a user.
    static let deviceId = "smoke-detector.device-id"
}

// What is forgotten at a logout or an account deletion (`DefaultsAccountData.forget`): the product the account logged
// last and the badges it was shown. The push owner is forgotten by the logout itself (`AppModel`), before the session
// ends. Kept: the device id (it names the installation, not a user), the install marker, the note "a logout is owed"
// (the core's), and the account last signed in (removed by `AppModel` whenever the session ends).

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
/// onboarding, which does not go through the dashboard) and the badges shown.
struct DefaultsAccountData: AccountDeviceData {
    func forget(userId: String) async {
        DefaultsLastProducts().forget(userId: userId)
        DefaultsShownBadges().forget(userId: userId)
    }
}

/// The badges this account was shown on this device (FR-GAME-06), per account.
struct DefaultsShownBadges: ShownBadgesStore {
    func shown(of userId: String) -> Set<BadgeKey> {
        let keys = UserDefaults.standard.stringArray(forKey: DefaultsKey.shownBadges(of: userId)) ?? []
        return Set(keys.compactMap(BadgeKey.init(rawValue:)))
    }

    func remember(_ badges: Set<BadgeKey>, of userId: String) {
        let all = shown(of: userId).union(badges)
        UserDefaults.standard.set(all.map(\.rawValue).sorted(), forKey: DefaultsKey.shownBadges(of: userId))
    }

    func forget(userId: String) {
        UserDefaults.standard.removeObject(forKey: DefaultsKey.shownBadges(of: userId))
    }
}

/// Whose choice the push registration of this installation is (the account id), and nothing else.
struct DefaultsPushOwner: PushOwnerStore {
    func owner() -> String? {
        UserDefaults.standard.string(forKey: DefaultsKey.pushOwner)
    }

    func setOwner(_ userId: String?) {
        if let userId {
            UserDefaults.standard.set(userId, forKey: DefaultsKey.pushOwner)
        } else {
            UserDefaults.standard.removeObject(forKey: DefaultsKey.pushOwner)
        }
    }
}

/// The id of this installation, made once (a UUID, lowercase) and kept. No logout and no deletion forgets it.
struct DefaultsDeviceIdentity: DeviceIdentity {
    func deviceId() -> String {
        if let kept = UserDefaults.standard.string(forKey: DefaultsKey.deviceId), !kept.isEmpty {
            return kept
        }
        let made = UUID().uuidString.lowercased()
        UserDefaults.standard.set(made, forKey: DefaultsKey.deviceId)
        return made
    }
}
