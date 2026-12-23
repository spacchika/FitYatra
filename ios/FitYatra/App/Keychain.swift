import Foundation
import Security
import FitYatraCore

/** Stores the FitMonk API token (and the signed-in email and name) in the iOS Keychain. It never leaves the phone except to FitMonk. */
struct KeychainStore: SecretStore {
    private let service = "com.fityatra.app.apikeys"

    func get(_ provider: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: provider,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var out: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let data = out as? Data,
              let s = String(data: data, encoding: .utf8), !s.isEmpty else { return nil }
        return s
    }

    func set(_ provider: String, _ value: String?) {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: provider
        ]
        SecItemDelete(base as CFDictionary)
        guard let v = value?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty else { return }
        var add = base
        add[kSecValueData as String] = Data(v.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    func extra(_ provider: String, _ name: String) -> String? { get("\(name)_\(provider)") }
    func setExtra(_ provider: String, _ name: String, _ value: String?) { set("\(name)_\(provider)", value) }
}
