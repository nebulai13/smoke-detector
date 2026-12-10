// NOT COMPILED: this file was written on Linux, where there is no Security framework and no Xcode. It has never been
// built. The first build on a Mac (`cd ios/App && xcodegen generate`, then build in Xcode) is its first check.
//
// The refresh token in the Keychain (HLD §6 "Token storage", §6.5; NFR-06): one generic-password item of the app,
// readable after the first unlock (so a background refresh can use it) and on this device only (never in a backup,
// never on another device). Holds the refresh token and nothing else; the access token is never stored.

import Foundation
import Security
import SmokeDetectorCore

/// A Keychain call that failed, with its `OSStatus`. Never carries the token.
struct KeychainError: Error, Equatable {
    var status: OSStatus
}

struct KeychainTokenStore: TokenStore {
    /// The item's service: the bundle id, so that no other app's item is ever touched.
    private let service = (Bundle.main.bundleIdentifier ?? "smoke-detector") + ".refresh-token"
    private let account = "refresh-token"

    private var query: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
    }

    func refreshToken() throws -> String? {
        var search = query
        search[kSecReturnData as String] = true
        search[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        let status = SecItemCopyMatching(search as CFDictionary, &result)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw KeychainError(status: status)
        }
        guard let data = result as? Data, let token = String(data: data, encoding: .utf8), !token.isEmpty else {
            // Something that is no token: as good as none.
            return nil
        }
        return token
    }

    func setRefreshToken(_ token: String) throws {
        let data = Data(token.utf8)
        let update: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(query as CFDictionary, update as CFDictionary)
        if status == errSecSuccess {
            return
        }
        guard status == errSecItemNotFound else {
            throw KeychainError(status: status)
        }
        var add = query
        add.merge(update) { $1 }
        let added = SecItemAdd(add as CFDictionary, nil)
        guard added == errSecSuccess else {
            throw KeychainError(status: added)
        }
    }

    func removeRefreshToken() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainError(status: status)
        }
    }
}
