import CryptoKit
import Foundation
import Network
import Security

public enum ScatterSyncEngine {
    public static func merge(local: SyncEnvelope, remote: SyncEnvelope, deviceName: String) -> SyncEnvelope {
        var tombstoneMap: [String: SyncTombstone] = [:]
        for t in local.tombstones + remote.tombstones {
            if let existing = tombstoneMap[t.id] {
                if t.deletedAtEpochMs > existing.deletedAtEpochMs {
                    tombstoneMap[t.id] = t
                }
            } else {
                tombstoneMap[t.id] = t
            }
        }

        var entryMap: [String: CaptureEntry] = [:]
        for e in local.entries + remote.entries {
            if let existing = entryMap[e.id] {
                if e.updatedAtEpochMs > existing.updatedAtEpochMs {
                    entryMap[e.id] = e
                }
            } else {
                entryMap[e.id] = e
            }
        }
        let mergedEntries = entryMap.values.filter { entry in
            let deletedAt = tombstoneMap[entry.id]?.deletedAtEpochMs ?? -1
            return deletedAt <= entry.updatedAtEpochMs
        }.sorted { $0.createdAtEpochMs > $1.createdAtEpochMs }

        let liveEntryIds = Set(mergedEntries.map(\.id))
        var traceMap: [String: ClassificationTrace] = [:]
        for t in local.traces + remote.traces where liveEntryIds.contains(t.entryId) {
            let tStamp = max(t.classifiedAtEpochMs, t.overriddenAtEpochMs ?? 0)
            if let existing = traceMap[t.entryId] {
                let eStamp = max(existing.classifiedAtEpochMs, existing.overriddenAtEpochMs ?? 0)
                if tStamp > eStamp {
                    traceMap[t.entryId] = t
                }
            } else {
                traceMap[t.entryId] = t
            }
        }

        var ritualMap: [String: DailyRitual] = [:]
        for r in local.rituals + remote.rituals {
            if let existing = ritualMap[r.id] {
                if r.updatedAtEpochMs > existing.updatedAtEpochMs {
                    ritualMap[r.id] = r
                }
            } else {
                ritualMap[r.id] = r
            }
        }
        let mergedRituals = ritualMap.values.filter { r in
            let deletedAt = tombstoneMap[r.id]?.deletedAtEpochMs ?? -1
            return deletedAt <= r.updatedAtEpochMs
        }

        let liveRitualIds = Set(mergedRituals.map(\.id))
        var checkInMap: [String: RitualCheckIn] = [:]
        for c in local.checkIns + remote.checkIns where liveRitualIds.contains(c.ritualId) {
            let key = "\(c.ritualId)::\(c.dateIso)"
            if let existing = checkInMap[key] {
                if c.checkedInAtEpochMs > existing.checkedInAtEpochMs {
                    checkInMap[key] = c
                }
            } else {
                checkInMap[key] = c
            }
        }

        var rewardMap: [String: MilestoneReward] = [:]
        for rw in local.rewards + remote.rewards {
            if let existing = rewardMap[rw.id] {
                if rw.updatedAtEpochMs > existing.updatedAtEpochMs {
                    rewardMap[rw.id] = rw
                }
            } else {
                rewardMap[rw.id] = rw
            }
        }
        let mergedRewards = rewardMap.values.filter { rw in
            let deletedAt = tombstoneMap[rw.id]?.deletedAtEpochMs ?? -1
            return deletedAt <= rw.updatedAtEpochMs
        }

        let mergedSettings: SyncedUserSettings? = mergeSettings(local: local.syncedSettings, remote: remote.syncedSettings)

        return SyncEnvelope(
            schemaVersion: 2,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: deviceName,
            entries: mergedEntries,
            traces: Array(traceMap.values),
            rituals: mergedRituals,
            checkIns: Array(checkInMap.values),
            rewards: mergedRewards,
            tombstones: Array(tombstoneMap.values),
            syncedSettings: mergedSettings
        )
    }

    private static func mergeSettings(
        local: SyncedUserSettings?,
        remote: SyncedUserSettings?
    ) -> SyncedUserSettings? {
        guard let local else { return remote }
        guard let remote else { return local }
        let winner = remote.updatedAtEpochMs > local.updatedAtEpochMs ? remote : local
        let loser = remote.updatedAtEpochMs > local.updatedAtEpochMs ? local : remote
        var merged = winner
        let unionAiKeys = (winner.aiApiKeys + loser.aiApiKeys)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        merged.aiApiKeys = unionAiKeys
        merged.aiVerified = merged.aiVerified || (!unionAiKeys.isEmpty && loser.aiVerified)
        if merged.aiSelectedModel.isEmpty { merged.aiSelectedModel = loser.aiSelectedModel }
        if merged.aiDetectedProvider == "UNKNOWN" { merged.aiDetectedProvider = loser.aiDetectedProvider }
        if merged.aiAvailableModels.isEmpty { merged.aiAvailableModels = loser.aiAvailableModels }

        merged.visionApiKeys = (winner.visionApiKeys + loser.visionApiKeys)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }

        // Preserve Android's Engine 1 STT key pool without merging onto macOS Spokenly workflow
        if merged.transcriptionApiKeys.isEmpty && !loser.transcriptionApiKeys.isEmpty {
            merged.transcriptionApiKeys = loser.transcriptionApiKeys
        }
        return merged
    }
}

public struct GoogleAuthTokens: Codable, Sendable {
    public var email: String
    public var name: String
    public var accessToken: String
    public var refreshToken: String
    public var expiresAtEpochMs: Int64
}

public enum GoogleOAuthError: LocalizedError, Sendable {
    case missingClientId
    case missingTokens
    case authCancelled(String)
    case httpError(Int, String)

    public var errorDescription: String? {
        switch self {
        case .missingClientId: "Enter your Google Desktop OAuth Client ID first."
        case .missingTokens: "Connect your Google account first."
        case let .authCancelled(msg): msg
        case let .httpError(code, body): "Google API error (\(code)): \(body)"
        }
    }
}

public final class GoogleOAuthDriveClient: @unchecked Sendable {
    private let syncFileName = "scattermaster_sync_v1.json"
    private let scopes = "https://www.googleapis.com/auth/drive.appdata openid email profile"

    private struct TokenResponse: Decodable {
        let access_token: String
        let refresh_token: String?
        let expires_in: Int64
    }

    private struct UserInfoResponse: Decodable {
        let email: String?
        let name: String?
    }

    private struct DriveFileList: Decodable {
        struct FileItem: Decodable {
            let id: String
            let name: String
        }
        let files: [FileItem]
    }

    public init() {}

    public func signInWithLoopback(
        clientId: String,
        clientSecret: String = "",
        openUrl: @escaping @Sendable (URL) -> Void
    ) async throws -> GoogleAuthTokens {
        let cleanId = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanId.isEmpty else { throw GoogleOAuthError.missingClientId }
        let cleanSecret = clientSecret.trimmingCharacters(in: .whitespacesAndNewlines)

        let verifier = generateCodeVerifier()
        let challenge = generateCodeChallenge(for: verifier)

        let (port, code) = try await waitForLoopbackCallback { assignedPort in
            let redirectUri = "http://127.0.0.1:\(assignedPort)/oauth2callback"
            var comps = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
            comps.queryItems = [
                URLQueryItem(name: "client_id", value: cleanId),
                URLQueryItem(name: "redirect_uri", value: redirectUri),
                URLQueryItem(name: "response_type", value: "code"),
                URLQueryItem(name: "scope", value: self.scopes),
                URLQueryItem(name: "code_challenge", value: challenge),
                URLQueryItem(name: "code_challenge_method", value: "S256"),
                URLQueryItem(name: "access_type", value: "offline"),
                URLQueryItem(name: "prompt", value: "consent"),
            ]
            if let authUrl = comps.url {
                openUrl(authUrl)
            }
        }

        let redirectUri = "http://127.0.0.1:\(port)/oauth2callback"
        var req = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var bodyParams: [String: String] = [
            "code": code,
            "client_id": cleanId,
            "redirect_uri": redirectUri,
            "grant_type": "authorization_code",
            "code_verifier": verifier,
        ]
        if !cleanSecret.isEmpty {
            bodyParams["client_secret"] = cleanSecret
        }
        req.httpBody = formUrlEncoded(bodyParams).data(using: .utf8)

        let (data, response) = try await URLSession.shared.data(for: req)
        try ensureOk(response, data: data)
        let tokenRes = try JSONDecoder().decode(TokenResponse.self, from: data)
        let userInfo = try? await fetchUserInfo(accessToken: tokenRes.access_token)
        let expiryMs = Int64(Date().timeIntervalSince1970 * 1000) + max(60, tokenRes.expires_in - 60) * 1000

        return GoogleAuthTokens(
            email: userInfo?.email ?? "",
            name: userInfo?.name ?? "",
            accessToken: tokenRes.access_token,
            refreshToken: tokenRes.refresh_token ?? "",
            expiresAtEpochMs: expiryMs
        )
    }

    public func syncEnvelope(
        local: SyncEnvelope,
        clientId: String,
        clientSecret: String = "",
        tokens: GoogleAuthTokens
    ) async throws -> (merged: SyncEnvelope, updatedTokens: GoogleAuthTokens) {
        let validTokens = try await ensureValidToken(clientId: clientId, clientSecret: clientSecret, tokens: tokens)
        let fileId = try await findSyncFileId(accessToken: validTokens.accessToken)
        let remote: SyncEnvelope? = if let fileId {
            try? await downloadEnvelope(accessToken: validTokens.accessToken, fileId: fileId)
        } else {
            nil
        }

        let merged = if let remote {
            ScatterSyncEngine.merge(local: local, remote: remote, deviceName: "macOS")
        } else {
            SyncEnvelope(
                schemaVersion: 2,
                syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
                originDevice: "macOS",
                entries: local.entries,
                traces: local.traces,
                rituals: local.rituals,
                checkIns: local.checkIns,
                rewards: local.rewards,
                tombstones: local.tombstones,
                syncedSettings: local.syncedSettings
            )
        }

        try await uploadEnvelope(accessToken: validTokens.accessToken, existingFileId: fileId, envelope: merged)
        return (merged, validTokens)
    }

    private func ensureValidToken(
        clientId: String,
        clientSecret: String,
        tokens: GoogleAuthTokens
    ) async throws -> GoogleAuthTokens {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        if !tokens.accessToken.isEmpty && now < tokens.expiresAtEpochMs {
            return tokens
        }
        let cleanId = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !tokens.refreshToken.isEmpty, !cleanId.isEmpty else {
            throw GoogleOAuthError.missingTokens
        }
        let cleanSecret = clientSecret.trimmingCharacters(in: .whitespacesAndNewlines)
        var req = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var bodyParams: [String: String] = [
            "client_id": cleanId,
            "refresh_token": tokens.refreshToken,
            "grant_type": "refresh_token",
        ]
        if !cleanSecret.isEmpty {
            bodyParams["client_secret"] = cleanSecret
        }
        req.httpBody = formUrlEncoded(bodyParams).data(using: .utf8)

        let (data, response) = try await URLSession.shared.data(for: req)
        try ensureOk(response, data: data)
        let res = try JSONDecoder().decode(TokenResponse.self, from: data)
        var next = tokens
        next.accessToken = res.access_token
        next.expiresAtEpochMs = now + max(60, res.expires_in - 60) * 1000
        return next
    }

    private func fetchUserInfo(accessToken: String) async throws -> UserInfoResponse {
        var req = URLRequest(url: URL(string: "https://www.googleapis.com/oauth2/v3/userinfo")!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, response) = try await URLSession.shared.data(for: req)
        try ensureOk(response, data: data)
        return try JSONDecoder().decode(UserInfoResponse.self, from: data)
    }

    private func findSyncFileId(accessToken: String) async throws -> String? {
        var comps = URLComponents(string: "https://www.googleapis.com/drive/v3/files")!
        comps.queryItems = [
            URLQueryItem(name: "spaces", value: "appDataFolder"),
            URLQueryItem(name: "q", value: "name='\(syncFileName)'"),
            URLQueryItem(name: "fields", value: "files(id,name)"),
        ]
        var req = URLRequest(url: comps.url!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, response) = try await URLSession.shared.data(for: req)
        try ensureOk(response, data: data)
        let list = try JSONDecoder().decode(DriveFileList.self, from: data)
        return list.files.first?.id
    }

    private func downloadEnvelope(accessToken: String, fileId: String) async throws -> SyncEnvelope {
        var req = URLRequest(url: URL(string: "https://www.googleapis.com/drive/v3/files/\(fileId)?alt=media")!)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        let (data, response) = try await URLSession.shared.data(for: req)
        try ensureOk(response, data: data)
        return try JSONDecoder().decode(SyncEnvelope.self, from: data)
    }

    private func uploadEnvelope(accessToken: String, existingFileId: String?, envelope: SyncEnvelope) async throws {
        let jsonData = try JSONEncoder().encode(envelope)
        if let existingFileId {
            var req = URLRequest(url: URL(string: "https://www.googleapis.com/upload/drive/v3/files/\(existingFileId)?uploadType=media")!)
            req.httpMethod = "PATCH"
            req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = jsonData
            let (data, response) = try await URLSession.shared.data(for: req)
            try ensureOk(response, data: data)
        } else {
            let boundary = "ScatterMasterBoundary\(UUID().uuidString)"
            let metadata = "{\"name\":\"\(syncFileName)\",\"parents\":[\"appDataFolder\"]}"
            var body = Data()
            body.append("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n\(metadata)\r\n".data(using: .utf8)!)
            body.append("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".data(using: .utf8)!)
            body.append(jsonData)
            body.append("\r\n--\(boundary)--\r\n".data(using: .utf8)!)

            var req = URLRequest(url: URL(string: "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")!)
            req.httpMethod = "POST"
            req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
            req.setValue("multipart/related; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
            req.httpBody = body
            let (data, response) = try await URLSession.shared.data(for: req)
            try ensureOk(response, data: data)
        }
    }

    private final class LoopbackState: @unchecked Sendable {
        private let lock = NSLock()
        private var resumed = false
        private let listener: NWListener
        private let continuation: CheckedContinuation<(UInt16, String), Error>

        init(listener: NWListener, continuation: CheckedContinuation<(UInt16, String), Error>) {
            self.listener = listener
            self.continuation = continuation
        }

        func finish(_ result: Result<(UInt16, String), Error>) {
            lock.lock()
            defer { lock.unlock() }
            guard !resumed else { return }
            resumed = true
            listener.cancel()
            continuation.resume(with: result)
        }
    }

    private func waitForLoopbackCallback(
        onReady: @escaping @Sendable (UInt16) -> Void
    ) async throws -> (UInt16, String) {
        try await withCheckedThrowingContinuation { continuation in
            do {
                let params = NWParameters.tcp
                let listener = try NWListener(using: params, on: .any)
                let box = LoopbackState(listener: listener, continuation: continuation)

                listener.stateUpdateHandler = { state in
                    switch state {
                    case .ready:
                        if let port = listener.port?.rawValue {
                            onReady(port)
                        }
                    case let .failed(err):
                        box.finish(.failure(err))
                    default:
                        break
                    }
                }

                listener.newConnectionHandler = { conn in
                    conn.start(queue: .global(qos: .userInitiated))
                    conn.receive(minimumIncompleteLength: 1, maximumLength: 8192) { data, _, _, _ in
                        guard let data, let raw = String(data: data, encoding: .utf8),
                              let firstLine = raw.split(separator: "\r\n").first
                        else { return }
                        let parts = firstLine.split(separator: " ")
                        guard parts.count >= 2 else { return }
                        let path = String(parts[1])
                        let comps = URLComponents(string: "http://127.0.0.1\(path)")
                        let code = comps?.queryItems?.first(where: { $0.name == "code" })?.value
                        let err = comps?.queryItems?.first(where: { $0.name == "error" })?.value

                        let html = code != nil
                            ? "<html><body style='font-family:system-ui;padding:40px'><h2>ScatterMaster connected</h2><p>You may close this tab and return to ScatterMaster on macOS.</p></body></html>"
                            : "<html><body style='font-family:system-ui;padding:40px'><h2>Authorization incomplete</h2><p>Return to ScatterMaster and retry.</p></body></html>"
                        let resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n\(html)"
                        conn.send(content: resp.data(using: .utf8), completion: .contentProcessed { _ in
                            conn.cancel()
                        })

                        let port = listener.port?.rawValue ?? 0
                        if let code {
                            box.finish(.success((port, code)))
                        } else {
                            box.finish(.failure(GoogleOAuthError.authCancelled(err ?? "Google sign-in cancelled")))
                        }
                    }
                }

                listener.start(queue: .global(qos: .userInitiated))
            } catch {
                continuation.resume(throwing: error)
            }
        }
    }

    private func ensureOk(_ response: URLResponse, data: Data) throws {
        guard let http = response as? HTTPURLResponse else { return }
        guard (200...299).contains(http.statusCode) else {
            let text = String(data: data, encoding: .utf8) ?? ""
            throw GoogleOAuthError.httpError(http.statusCode, text)
        }
    }

    private func formUrlEncoded(_ params: [String: String]) -> String {
        params.map { key, val in
            let k = key.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? key
            let v = val.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? val
            return "\(k)=\(v)"
        }.joined(separator: "&")
    }

    private func generateCodeVerifier() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return base64Url(Data(bytes))
    }

    private func generateCodeChallenge(for verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return base64Url(Data(digest))
    }

    private func base64Url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}
