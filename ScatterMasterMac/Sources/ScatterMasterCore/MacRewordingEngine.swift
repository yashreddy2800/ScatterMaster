import Foundation

public struct MacRewordingResult: Sendable {
    public let polishedText: String
    public let rawText: String
    public let wasReworded: Bool
    public let engineUsed: String
    public let rewordSucceeded: Bool
    public let failureReason: String?
}

/// Post-dictation / composer AI copy-editor mirroring Android's `TranscriptRewordingEngine`,
/// cycling through all synced Engine 2 keys cleanly (Gemini, Groq, OpenAI, OpenRouter).
public final class MacRewordingEngine: Sendable {
    public init() {}

    public func polish(
        rawText: String,
        recentEntries: [CaptureEntry] = [],
        apiKeys: [String],
        primaryProvider: MacAiProvider = .unknown,
        selectedModel: String = "",
        rewordingEnabled: Bool = true,
        customPrompt: String = ""
    ) async -> MacRewordingResult {
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard rewordingEnabled, trimmed.count >= 4 else {
            return MacRewordingResult(
                polishedText: trimmed,
                rawText: trimmed,
                wasReworded: false,
                engineUsed: rewordingEnabled ? "Too short" : "Disabled",
                rewordSucceeded: true,
                failureReason: nil
            )
        }

        let cleanKeys = apiKeys.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        guard !cleanKeys.isEmpty else {
            return MacRewordingResult(
                polishedText: trimmed,
                rawText: trimmed,
                wasReworded: false,
                engineUsed: "No Engine 2 Key",
                rewordSucceeded: false,
                failureReason: "Add an Engine 2 AI API key in Settings or sync with Android."
            )
        }

        let customHint = customPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
        var systemPrompt = "You are a concise voice dictation copy-editor. Fix punctuation, capitalization, spelling, " +
            "and obviously mistranscribed homophones or clipped words based on surrounding context. " +
            "Preserve the speaker's exact intent, tone, and personal wording. Never add new ideas, " +
            "explanations, titles, or surrounding quotes. Output ONLY the cleaned transcript text."
        if !customHint.isEmpty {
            systemPrompt += " User style instruction: \(customHint)"
        }

        let recentHint = recentEntries.prefix(6).map { String($0.rawText.prefix(60)) }.joined(separator: " | ")
        var userPrompt = ""
        if !recentHint.isEmpty {
            userPrompt += "Context hints (user terminology/names):\n\(String(recentHint.prefix(380)))\n\n"
        }
        userPrompt += "Raw transcript:\n\(trimmed)"

        var lastError: String?
        for (idx, key) in cleanKeys.enumerated() {
            let provider = idx == 0 && primaryProvider != .unknown ? primaryProvider : MacAiProvider.detect(apiKey: key)
            let resolvedProvider = provider == .unknown ? .groq : provider
            let modelForKey = resolveModel(
                provider: resolvedProvider,
                preferred: (idx == 0 && resolvedProvider == primaryProvider) ? selectedModel : ""
            )

            do {
                let rawCandidate = try await completePlainText(
                    apiKey: key,
                    provider: resolvedProvider,
                    model: modelForKey,
                    systemPrompt: systemPrompt,
                    userPrompt: userPrompt
                )
                let sanitized = Self.sanitizeOutput(rawCandidate, raw: trimmed)
                let changed = !sanitized.isEmpty && sanitized != trimmed
                return MacRewordingResult(
                    polishedText: sanitized.isEmpty ? trimmed : sanitized,
                    rawText: trimmed,
                    wasReworded: changed,
                    engineUsed: changed ? "\(resolvedProvider.displayName) Rewording" : "Raw preserved",
                    rewordSucceeded: true,
                    failureReason: nil
                )
            } catch {
                lastError = error.localizedDescription
            }
        }

        return MacRewordingResult(
            polishedText: trimmed,
            rawText: trimmed,
            wasReworded: false,
            engineUsed: "Pending Reword",
            rewordSucceeded: false,
            failureReason: lastError ?? "Cloud rewording failed"
        )
    }

    private func resolveModel(provider: MacAiProvider, preferred: String) -> String {
        let clean = preferred.trimmingCharacters(in: .whitespacesAndNewlines)
        if !clean.isEmpty { return clean }
        return switch provider {
        case .gemini: "gemini-2.5-flash"
        case .groq: "llama-3.3-70b-versatile"
        case .openai: "gpt-4o-mini"
        case .openrouter: "google/gemini-2.5-flash"
        case .unknown: "gemini-2.5-flash"
        }
    }

    private func completePlainText(
        apiKey: String,
        provider: MacAiProvider,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ) async throws -> String {
        if provider == .gemini {
            let cleanModel = model.replacingOccurrences(of: "models/", with: "")
            guard let url = URL(string: "\(provider.baseUrl)/models/\(cleanModel):generateContent") else {
                throw URLError(.badURL)
            }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 12
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
            let bodyObj: [String: Any] = [
                "contents": [["parts": [["text": "\(systemPrompt)\n\n\(userPrompt)"]]]],
                "generationConfig": ["temperature": 0.1]
            ]
            req.httpBody = try JSONSerialization.data(withJSONObject: bodyObj)
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200 ... 299).contains(http.statusCode) else {
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                throw NSError(domain: "ScatterMacReword", code: code, userInfo: [NSLocalizedDescriptionKey: "Gemini HTTP \(code)"])
            }
            guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let cands = root["candidates"] as? [[String: Any]],
                  let content = cands.first?["content"] as? [String: Any],
                  let parts = content["parts"] as? [[String: Any]]
            else {
                throw NSError(domain: "ScatterMacReword", code: -1, userInfo: [NSLocalizedDescriptionKey: "Empty Gemini response"])
            }
            return parts.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
        } else {
            guard let url = URL(string: "\(provider.baseUrl)/chat/completions") else {
                throw URLError(.badURL)
            }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 12
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
            if provider == .openrouter {
                req.setValue("https://scattermaster.app", forHTTPHeaderField: "HTTP-Referer")
                req.setValue("ScatterMasterMac", forHTTPHeaderField: "X-Title")
            }
            let bodyObj: [String: Any] = [
                "model": model,
                "messages": [
                    ["role": "system", "content": systemPrompt],
                    ["role": "user", "content": userPrompt]
                ],
                "temperature": 0.1
            ]
            req.httpBody = try JSONSerialization.data(withJSONObject: bodyObj)
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200 ... 299).contains(http.statusCode) else {
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                throw NSError(domain: "ScatterMacReword", code: code, userInfo: [NSLocalizedDescriptionKey: "\(provider.displayName) HTTP \(code)"])
            }
            guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let choices = root["choices"] as? [[String: Any]],
                  let msg = choices.first?["message"] as? [String: Any],
                  let content = msg["content"] as? String
            else {
                throw NSError(domain: "ScatterMacReword", code: -1, userInfo: [NSLocalizedDescriptionKey: "Empty response"])
            }
            return content.trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    public static func sanitizeOutput(_ candidate: String?, raw: String) -> String {
        guard let rawCand = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !rawCand.isEmpty else {
            return raw
        }
        var clean = rawCand
        if (clean.hasPrefix("\"") && clean.hasSuffix("\"")) || (clean.hasPrefix("'") && clean.hasSuffix("'")) {
            clean = String(clean.dropFirst().dropLast()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if clean.hasPrefix("Cleaned transcript:") {
            clean = String(clean.dropFirst("Cleaned transcript:".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if clean.hasPrefix("Transcript:") {
            clean = String(clean.dropFirst("Transcript:".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let maxAllowed = Int(Double(raw.count) * 2.5 + 80.0)
        let minAllowed = Int(Double(raw.count) * 0.35)
        if clean.isEmpty || clean.count > maxAllowed || clean.count < minAllowed {
            return raw
        }
        return clean
    }
}
