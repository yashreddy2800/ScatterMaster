import Foundation

/// Owner-only (`0700`/`0600`) private Application Support credential store for ScatterMasterMac.
/// Avoids legacy `login.keychain-db` ACL dialogs across ad-hoc local builds while keeping tokens
/// and API keys outside `UserDefaults`.
public enum MacKeychainStore {
    private static var credentialsDirectory: URL {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support", isDirectory: true)
        let dir = appSupport
            .appendingPathComponent("ScatterMasterMac", isDirectory: true)
            .appendingPathComponent(".credentials", isDirectory: true)
        if !FileManager.default.fileExists(atPath: dir.path) {
            try? FileManager.default.createDirectory(
                at: dir,
                withIntermediateDirectories: true,
                attributes: [.posixPermissions: NSNumber(value: 0o700)]
            )
        }
        return dir
    }

    private static func fileUrl(for account: String) -> URL {
        let safe = account.replacingOccurrences(of: #"[^a-zA-Z0-9._-]"#, with: "_", options: .regularExpression)
        return credentialsDirectory.appendingPathComponent("\(safe).bin")
    }

    public static func saveData(_ data: Data, account: String) {
        let url = fileUrl(for: account)
        try? data.write(to: url, options: [.atomic])
        try? FileManager.default.setAttributes([.posixPermissions: NSNumber(value: 0o600)], ofItemAtPath: url.path)
    }

    public static func loadData(account: String) -> Data? {
        let url = fileUrl(for: account)
        return try? Data(contentsOf: url)
    }

    public static func delete(account: String) {
        let url = fileUrl(for: account)
        try? FileManager.default.removeItem(at: url)
    }
}
