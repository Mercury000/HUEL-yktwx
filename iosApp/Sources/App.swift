import SwiftUI
import Foundation
import CryptoKit
import Security
import Darwin
import CaiXiaoTongShared

final class UpdateSignatureVerifier: NSObject, IosUpdateSignatureVerifier {
    func verify(publicKey: Data, message: Data, signature: Data) -> Bool {
        do {
            let key = try Curve25519.Signing.PublicKey(rawRepresentation: publicKey)
            return key.isValidSignature(signature, for: message)
        } catch {
            return false
        }
    }
}

final class DisplayCipherBridge: NSObject, IosDisplayCipherBridge {
    private let service = "com.mercury.yktwx.display.aes.v1"
    private let account = "cache-key"
    private var cachedKey: SymmetricKey?
    private let lock = NSLock()

    private func readStoredKey() throws -> SymmetricKey? {
        let lookup: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(lookup as CFDictionary, &result)
        if status == errSecSuccess, let data = result as? Data, data.count == 32 {
            return SymmetricKey(data: data)
        }
        if status == errSecItemNotFound {
            return nil
        }
        if status != errSecSuccess {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(status))
        }
        throw NSError(domain: NSOSStatusErrorDomain, code: Int(errSecDecode))
    }

    private func key() throws -> SymmetricKey {
        lock.lock()
        defer { lock.unlock() }
        if let cachedKey {
            return cachedKey
        }
        if let stored = try readStoredKey() {
            cachedKey = stored
            return stored
        }
        var bytes = Data(count: 32)
        let randomStatus = bytes.withUnsafeMutableBytes { buffer in
            SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
        }
        if randomStatus != errSecSuccess {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(randomStatus))
        }
        let add: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: bytes
        ]
        let addStatus = SecItemAdd(add as CFDictionary, nil)
        if addStatus == errSecDuplicateItem {
            guard let stored = try readStoredKey() else {
                throw NSError(domain: NSOSStatusErrorDomain, code: Int(errSecDuplicateItem))
            }
            cachedKey = stored
            return stored
        }
        if addStatus != errSecSuccess {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(addStatus))
        }
        let loaded = SymmetricKey(data: bytes)
        cachedKey = loaded
        return loaded
    }

    func seal(bytes: Data, aad_ aad: Data) -> Data? {
        do {
            let box = try AES.GCM.seal(bytes, using: key(), authenticating: aad)
            return box.combined
        } catch {
            return nil
        }
    }

    func open(bytes: Data, aad_ aad: Data) -> Data? {
        do {
            let box = try AES.GCM.SealedBox(combined: bytes)
            return try AES.GCM.open(box, using: key(), authenticating: aad)
        } catch {
            return nil
        }
    }
}

final class ClientIpProvider: NSObject, IosClientIpProvider {
    func clientIp() -> String {
        var interfaces: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&interfaces) == 0, let first = interfaces else {
            return ""
        }
        defer { freeifaddrs(interfaces) }
        var current: UnsafeMutablePointer<ifaddrs>? = first
        while let item = current {
            defer { current = item.pointee.ifa_next }
            let flags = Int32(item.pointee.ifa_flags)
            guard flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0,
                  let address = item.pointee.ifa_addr else {
                continue
            }
            guard Int32(address.pointee.sa_family) == AF_INET else {
                continue
            }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            let result = getnameinfo(
                address,
                socklen_t(address.pointee.sa_len),
                &host,
                socklen_t(host.count),
                nil,
                0,
                NI_NUMERICHOST
            )
            if result == 0 {
                let value = String(cString: host)
                if !value.hasPrefix("127.") && !value.hasPrefix("169.254.") {
                    return value
                }
            }
        }
        return ""
    }
}

struct ComposeRootView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewControllerWithAnalytics(
            analyticsBackend: UmengAnalyticsBackend(),
            updateSignatureVerifier: UpdateSignatureVerifier(),
            displayCipher: DisplayCipherBridge(),
            clientIpProvider: ClientIpProvider()
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

private func excludeApplicationDataFromBackup() {
    let manager = FileManager.default
    guard var directory = manager.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
        return
    }
    directory.appendPathComponent("CaiXiaoTong", isDirectory: true)
    do {
        try manager.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try directory.setResourceValues(values)
    } catch {
        // Storage initialization will surface a usable error if the directory cannot be created.
    }
}

@main
struct CaiXiaoTongApp: App {
    init() {
        excludeApplicationDataFromBackup()
    }

    var body: some Scene {
        WindowGroup {
            ComposeRootView()
                .ignoresSafeArea(.all)
                .onOpenURL { url in
                    // Payment return schemes (e.g. yktwx://hellobike-pay/paysign/) bring the app back to foreground.
                    _ = url
                }
        }
    }
}
