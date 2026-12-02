import AppKit
import Foundation
import Observation

@MainActor
@Observable
public final class ScatterStore {
    public var entries: [CaptureEntry] = []
    public var traces: [ClassificationTrace] = []
    public var rituals: [DailyRitual] = []
    public var checkIns: [RitualCheckIn] = []
    public var rewards: [MilestoneReward] = []
    public var tombstones: [SyncTombstone] = []

    public var themePreference: ThemePreference
    public var geminiApiKey: String
    public var aiApiKeys: [String] = []
    public var visionApiKeys: [String] = []
    public var visionVerified: Bool = false
    public var visionVerifyStatus: String = "Inherits Engine 2 keys if empty"
    public var geminiModel: String
    public var aiProvider: MacAiProvider
    public var aiAvailableModels: [String] = []
    public var aiVerified: Bool = false
    public var aiVerifyStatus: String = "Not detected"
    public var isVerifyingAi: Bool = false
    public var googleClientId: String
    public var googleClientSecret: String
    public var googleTokens: GoogleAuthTokens?
    public var localLanUrl: String = ""
    public var lanSyncStatus: String = "Starting Wi-Fi peer..."
    public var discoveredAndroidPeers: [String] = []
    public var lastSyncEpochMs: Int64
    public var lastSyncStatus: String
    public var defaultNotebookPage: String
    public var promptSettings: DecisionPromptSettings
    public var showSidebarBucketCounts: Bool
    public var wakePhrase: String
    public var stopPhrase: String
    public var designPresetRaw: String
    public var rewordingEnabled: Bool
    public var rewordingCustomPrompt: String
    public var autoSaveHandsFreeEnabled: Bool
    public var settingsUpdatedAtEpochMs: Int64

    public var synthesisReport: AiSynthesisReport?
    public var isSynthesizing: Bool = false
    public var isSyncing: Bool = false
    public var statusMessage: String?

    @ObservationIgnored private let heuristic = OnDeviceHeuristicClassifier()
    @ObservationIgnored private let gemini = GeminiFreeTierClassifier()
    @ObservationIgnored private let rewordEngine = MacRewordingEngine()
    @ObservationIgnored private let oauthClient = GoogleOAuthDriveClient()
    @ObservationIgnored private let defaults = UserDefaults.standard
    @ObservationIgnored private let storeUrl: URL
    @ObservationIgnored private let keychainTokensAccount = "google_oauth_tokens"
    @ObservationIgnored private let keychainAiKeyAccount = "ai_engine_primary_key"
    @ObservationIgnored private let keychainAiPoolAccount = "ai_engine_key_pool"
    @ObservationIgnored private let keychainVisionPoolAccount = "vision_engine_key_pool"
    @ObservationIgnored private let keychainClientSecretAccount = "google_oauth_client_secret"
    @ObservationIgnored private var lanServer: LanSyncServer?
    @ObservationIgnored private var androidPeerClient: AndroidPeerSyncClient?
    @ObservationIgnored private var autoSyncTask: Task<Void, Never>?

    public var effectiveAiKeys: [String] {
        ([geminiApiKey] + aiApiKeys)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
    }

    public var effectiveVisionKeys: [String] {
        let dedicated = visionApiKeys
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return dedicated.isEmpty ? effectiveAiKeys : (dedicated + effectiveAiKeys).reduce(into: [String]()) { acc, k in
            if !acc.contains(k) { acc.append(k) }
        }
    }

    public init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let dir = appSupport.appendingPathComponent("ScatterMasterMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.storeUrl = dir.appendingPathComponent("scattermaster_store.json")

        self.themePreference = ThemePreference(rawValue: defaults.string(forKey: "themePreference") ?? "") ?? .system
        let keychainAiKey = MacKeychainStore.loadData(account: "ai_engine_primary_key")
            .flatMap { String(data: $0, encoding: .utf8) } ?? ""
        let legacyKey = defaults.string(forKey: "geminiApiKey") ?? ""
        let initialKey = keychainAiKey.isEmpty ? legacyKey : keychainAiKey
        if !legacyKey.isEmpty, keychainAiKey.isEmpty, let keyData = legacyKey.data(using: .utf8) {
            MacKeychainStore.saveData(keyData, account: "ai_engine_primary_key")
            defaults.removeObject(forKey: "geminiApiKey")
        }
        let loadedAiPool = MacKeychainStore.loadData(account: "ai_engine_key_pool")
            .flatMap { try? JSONDecoder().decode([String].self, from: $0) } ?? []
        let normalizedAiPool = ([initialKey] + loadedAiPool)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        let primaryKey = normalizedAiPool.first ?? ""
        self.aiApiKeys = normalizedAiPool
        self.geminiApiKey = primaryKey

        let loadedVisionPool = MacKeychainStore.loadData(account: "vision_engine_key_pool")
            .flatMap { try? JSONDecoder().decode([String].self, from: $0) } ?? []
        let normalizedVisionPool = loadedVisionPool
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        self.visionApiKeys = normalizedVisionPool
        self.visionVerified = !normalizedVisionPool.isEmpty
        self.visionVerifyStatus = normalizedVisionPool.isEmpty
            ? "Uses Engine 2 / Vision keys"
            : "\(normalizedVisionPool.count) dedicated Engine 3 key(s)"

        self.geminiModel = defaults.string(forKey: "geminiModel") ?? "gemini-2.5-flash"
        self.aiProvider = MacAiProvider(rawValue: defaults.string(forKey: "aiProvider") ?? "") ?? MacAiProvider.detect(apiKey: primaryKey)
        self.aiAvailableModels = (defaults.array(forKey: "aiAvailableModels") as? [String]) ?? []
        self.aiVerified = defaults.bool(forKey: "aiVerified")
        self.aiVerifyStatus = defaults.string(forKey: "aiVerifyStatus") ?? "Not detected"
        let storedClientId = (defaults.string(forKey: "googleClientId") ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        self.googleClientId = storedClientId.isEmpty ? Self.loadLocalDesktopClientIdFallback() : storedClientId
        let kcSecret = MacKeychainStore.loadData(account: "google_oauth_client_secret")
            .flatMap { String(data: $0, encoding: .utf8) } ?? ""
        self.googleClientSecret = kcSecret.isEmpty ? Self.loadLocalDesktopClientSecretFallback() : kcSecret
        self.lastSyncEpochMs = Int64(defaults.integer(forKey: "lastSyncEpochSec")) * 1000
        self.lastSyncStatus = defaults.string(forKey: "lastSyncStatus") ?? "Not connected"
        let legacyDefaultPage = defaults.string(forKey: "defaultNotebookPage") ?? ""
        self.defaultNotebookPage = legacyDefaultPage == "p. 20" ? "" : legacyDefaultPage
        self.wakePhrase = defaults.string(forKey: "wakePhrase") ?? "hey notepad, hey notebook"
        self.stopPhrase = defaults.string(forKey: "stopPhrase") ?? "stop notepad, stop notebook"
        self.designPresetRaw = defaults.string(forKey: "designPresetRaw") ?? "MATERIAL_YOU"
        self.rewordingEnabled = defaults.object(forKey: "rewordingEnabled") as? Bool ?? true
        self.rewordingCustomPrompt = defaults.string(forKey: "rewordingCustomPrompt") ?? ""
        self.autoSaveHandsFreeEnabled = defaults.object(forKey: "autoSaveHandsFreeEnabled") as? Bool ?? true
        self.settingsUpdatedAtEpochMs = Int64(defaults.double(forKey: "settingsUpdatedAtEpochMs"))
        if let promptData = defaults.data(forKey: "decisionPromptSettings"),
           let decodedPrompt = try? JSONDecoder().decode(DecisionPromptSettings.self, from: promptData)
        {
            self.promptSettings = decodedPrompt
        } else {
            self.promptSettings = DecisionPromptSettings()
        }
        self.showSidebarBucketCounts = defaults.object(forKey: "showSidebarBucketCounts") as? Bool ?? true

        if let kcTokenData = MacKeychainStore.loadData(account: "google_oauth_tokens"),
           let decoded = try? JSONDecoder().decode(GoogleAuthTokens.self, from: kcTokenData)
        {
            self.googleTokens = decoded
        } else if let legacyTokenData = defaults.data(forKey: "googleTokens"),
                  let decoded = try? JSONDecoder().decode(GoogleAuthTokens.self, from: legacyTokenData)
        {
            MacKeychainStore.saveData(legacyTokenData, account: "google_oauth_tokens")
            defaults.removeObject(forKey: "googleTokens")
            self.googleTokens = decoded
        } else {
            self.googleTokens = nil
        }

        loadFromDisk()
        startLanSyncServer()
        startAndroidPeerBrowser()

        if self.googleTokens != nil {
            Task { await self.syncNow() }
        }
    }

    public var capturesWithTraces: [CaptureWithTrace] {
        let traceByEntry = Dictionary(uniqueKeysWithValues: traces.map { ($0.entryId, $0) })
        return entries
            .sorted { $0.createdAtEpochMs > $1.createdAtEpochMs }
            .map { CaptureWithTrace(entry: $0, trace: traceByEntry[$0.id]) }
    }

    public var analytics: TimeAnalyticsSummary {
        TimeAnalyticsEngine.summarize(entries: entries)
    }

    public func setTheme(_ pref: ThemePreference) {
        themePreference = pref
        defaults.set(pref.rawValue, forKey: "themePreference")
        markSettingsUpdated()
    }

    public func verifyAiKey(_ key: String, preferredModel: String = "") async {
        let cleanKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        self.geminiApiKey = cleanKey
        if !cleanKey.isEmpty {
            let updatedPool = ([cleanKey] + self.aiApiKeys.filter { $0 != cleanKey })
                .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
            self.aiApiKeys = updatedPool
            saveAiKeyPoolToKeychain(updatedPool)
        } else {
            self.aiApiKeys = []
            saveAiKeyPoolToKeychain([])
        }
        self.aiVerified = false
        self.aiProvider = .unknown
        self.aiVerifyStatus = cleanKey.isEmpty ? "Not detected" : "Testing key & loading models..."
        saveAiKeyToKeychain(cleanKey)
        defaults.set(false, forKey: "aiVerified")
        guard !cleanKey.isEmpty else { return }

        isVerifyingAi = true
        let res = await gemini.verifyAndFetchModels(apiKey: cleanKey, preferredModel: preferredModel)
        self.aiVerified = res.verified
        self.aiProvider = res.provider
        self.aiAvailableModels = res.availableModels
        if res.verified && !res.selectedModel.isEmpty {
            self.geminiModel = res.selectedModel
            defaults.set(res.selectedModel, forKey: "geminiModel")
        }
        self.aiVerifyStatus = res.statusMessage
        defaults.set(res.provider.rawValue, forKey: "aiProvider")
        defaults.set(res.availableModels, forKey: "aiAvailableModels")
        defaults.set(res.verified, forKey: "aiVerified")
        defaults.set(res.statusMessage, forKey: "aiVerifyStatus")
        isVerifyingAi = false
        statusMessage = res.statusMessage
        if res.verified { markSettingsUpdated() }
    }

    public func addAiKey(_ newKey: String) async {
        let clean = newKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let updated = (effectiveAiKeys + [clean]).reduce(into: [String]()) { acc, k in
            if !acc.contains(k) { acc.append(k) }
        }
        self.aiApiKeys = updated
        saveAiKeyPoolToKeychain(updated)
        await verifyAiKey(clean, preferredModel: geminiModel)
    }

    public func removeAiKey(_ keyToRemove: String) {
        let remaining = effectiveAiKeys.filter { $0 != keyToRemove }
        self.aiApiKeys = remaining
        self.geminiApiKey = remaining.first ?? ""
        saveAiKeyToKeychain(self.geminiApiKey)
        saveAiKeyPoolToKeychain(remaining)
        if remaining.isEmpty {
            self.aiVerified = false
            self.aiProvider = .unknown
            self.aiVerifyStatus = "Not detected"
            defaults.set(false, forKey: "aiVerified")
            defaults.set("Not detected", forKey: "aiVerifyStatus")
        } else if let primary = remaining.first {
            self.aiProvider = MacAiProvider.detect(apiKey: primary)
            defaults.set(self.aiProvider.rawValue, forKey: "aiProvider")
        }
        markSettingsUpdated()
    }

    public func promoteAiKey(_ key: String) async {
        let reordered = ([key] + effectiveAiKeys.filter { $0 != key })
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        self.aiApiKeys = reordered
        saveAiKeyPoolToKeychain(reordered)
        await verifyAiKey(key, preferredModel: geminiModel)
    }

    public func addVisionKey(_ newKey: String) {
        let clean = newKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let updated = (visionApiKeys + [clean]).reduce(into: [String]()) { acc, k in
            if !acc.contains(k) { acc.append(k) }
        }
        self.visionApiKeys = updated
        self.visionVerified = true
        let provider = MacAiProvider.detect(apiKey: clean)
        self.visionVerifyStatus = "\(updated.count) key(s) configured (\(provider.displayName))"
        saveVisionKeyPoolToKeychain(updated)
        statusMessage = "Saved Engine 3 Vision key"
        markSettingsUpdated()
    }

    public func removeVisionKey(_ keyToRemove: String) {
        let remaining = visionApiKeys.filter { $0 != keyToRemove }
        self.visionApiKeys = remaining
        self.visionVerified = !remaining.isEmpty
        self.visionVerifyStatus = remaining.isEmpty ? "Uses Engine 2 / Vision keys" : "\(remaining.count) dedicated Engine 3 key(s)"
        saveVisionKeyPoolToKeychain(remaining)
        markSettingsUpdated()
    }

    public func promoteVisionKey(_ key: String) {
        let reordered = ([key] + visionApiKeys.filter { $0 != key })
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        self.visionApiKeys = reordered
        saveVisionKeyPoolToKeychain(reordered)
        statusMessage = "Set primary Engine 3 Vision key"
        markSettingsUpdated()
    }

    public func setRewordingSettings(enabled: Bool, customPrompt: String) {
        self.rewordingEnabled = enabled
        self.rewordingCustomPrompt = customPrompt
        defaults.set(enabled, forKey: "rewordingEnabled")
        defaults.set(customPrompt, forKey: "rewordingCustomPrompt")
        markSettingsUpdated()
    }

    public func selectAiModel(_ model: String) {
        self.geminiModel = model
        defaults.set(model, forKey: "geminiModel")
        if aiVerified {
            self.aiVerifyStatus = "Verified \(aiProvider.displayName) · \(model)"
            defaults.set(aiVerifyStatus, forKey: "aiVerifyStatus")
        }
        markSettingsUpdated()
    }

    public func saveSettings(
        geminiKey: String,
        geminiModel: String,
        googleClientId: String,
        googleClientSecret: String = "",
        defaultPage: String
    ) {
        self.geminiApiKey = geminiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        self.geminiModel = geminiModel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "gemini-2.5-flash" : geminiModel
        self.googleClientId = googleClientId.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanSecret = googleClientSecret.trimmingCharacters(in: .whitespacesAndNewlines)
        self.googleClientSecret = cleanSecret
        if !cleanSecret.isEmpty, let data = cleanSecret.data(using: .utf8) {
            MacKeychainStore.saveData(data, account: keychainClientSecretAccount)
        } else {
            MacKeychainStore.delete(account: keychainClientSecretAccount)
        }
        self.defaultNotebookPage = defaultPage.trimmingCharacters(in: .whitespacesAndNewlines)

        let cleanPrimary = self.geminiApiKey
        if !cleanPrimary.isEmpty {
            let pool = ([cleanPrimary] + self.aiApiKeys.filter { $0 != cleanPrimary })
            self.aiApiKeys = pool
            saveAiKeyPoolToKeychain(pool)
        }
        saveAiKeyToKeychain(self.geminiApiKey)
        defaults.set(self.geminiModel, forKey: "geminiModel")
        defaults.set(self.googleClientId, forKey: "googleClientId")
        defaults.set(self.defaultNotebookPage, forKey: "defaultNotebookPage")
        markSettingsUpdated()
    }

    public func saveSyncedVoicePhrases(wake: String, stop: String) {
        let cleanWake = wake.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanStop = stop.trimmingCharacters(in: .whitespacesAndNewlines)
        self.wakePhrase = cleanWake.isEmpty ? "hey notepad, hey notebook" : cleanWake
        self.stopPhrase = cleanStop.isEmpty ? "stop notepad, stop notebook" : cleanStop
        defaults.set(self.wakePhrase, forKey: "wakePhrase")
        defaults.set(self.stopPhrase, forKey: "stopPhrase")
        markSettingsUpdated()
    }

    public func previewClassify(_ text: String) -> ClassificationOutcome {
        heuristic.classify(text, promptSettings: promptSettings)
    }

    public func bucketCount(for bucket: BucketType?) -> Int {
        guard let bucket else { return entries.count }
        return capturesWithTraces.filter { item in
            let assigned = item.trace?.assignedBuckets ?? []
            return item.entry.bucket == bucket || assigned.contains(bucket)
        }.count
    }

    public func filteredCaptures(bucketFilter: BucketType?, searchText: String) -> [CaptureWithTrace] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return capturesWithTraces.filter { item in
            let assigned = item.trace?.assignedBuckets ?? []
            let matchesBucket = bucketFilter == nil ||
                item.entry.bucket == bucketFilter ||
                (bucketFilter.map { assigned.contains($0) } ?? false)
            let matchesQuery = q.isEmpty ||
                item.entry.rawText.lowercased().contains(q) ||
                item.entry.tags.contains { $0.lowercased().contains(q) }
            return matchesBucket && matchesQuery
        }
    }

    public func setShowSidebarBucketCounts(_ enabled: Bool) {
        showSidebarBucketCounts = enabled
        defaults.set(enabled, forKey: "showSidebarBucketCounts")
    }

    public func saveDecisionPromptSettings(_ next: DecisionPromptSettings) {
        promptSettings = next
        if let data = try? JSONEncoder().encode(next) {
            defaults.set(data, forKey: "decisionPromptSettings")
        }
        statusMessage = "Updated Decision Model prompt & personal meanings"
        markSettingsUpdated()
    }

    public func resetDecisionPromptSettings() {
        saveDecisionPromptSettings(DecisionPromptSettings())
    }

    public func copyToClipboard(_ text: String, status: String = "Copied note to clipboard") {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
        statusMessage = status
    }

    public func formatNotesForCopy(_ items: [CaptureWithTrace], includeReasoning: Bool = false) -> String {
        guard !items.isEmpty else { return "" }
        return items.map { item in
            let entry = item.entry
            let buckets = (item.trace?.assignedBuckets.isEmpty == false ? item.trace!.assignedBuckets : [entry.bucket])
                .map(\.displayName)
                .joined(separator: ", ")
            var block = "[\(entry.localDate) \(String(format: "%02d", entry.hourOfDay)):00 · \(buckets)] \(entry.rawText)"
            if includeReasoning, let trace = item.trace {
                block += "\nAI Reasoning (\(trace.engine)): \(trace.reasoningSummary)"
                if !trace.bucketSpans.isEmpty {
                    let spansLine = trace.bucketSpans.map { "\($0.bucket.shortLabel): \"\($0.phrase)\"" }.joined(separator: " | ")
                    block += "\nWord Spans: \(spansLine)"
                }
            }
            return block
        }.joined(separator: "\n\n")
    }

    public func previewPlacement(_ text: String) -> DatePlacementResult {
        DateAndPlacementResolver.resolve(
            rawText: text,
            existingEntries: entries,
            rituals: rituals,
            rewards: rewards
        )
    }

    public func previewReword(_ rawText: String) async -> MacRewordingResult {
        await rewordEngine.polish(
            rawText: rawText,
            recentEntries: entries,
            apiKeys: effectiveAiKeys,
            primaryProvider: aiProvider,
            selectedModel: geminiModel,
            rewordingEnabled: rewordingEnabled,
            customPrompt: rewordingCustomPrompt
        )
    }

    public func captureThought(
        rawText: String,
        source: CaptureSource = .macDesktop,
        bucketOverride: BucketType? = nil,
        resolveDatesAndPlacement: Bool = false,
        mediaSummary: String? = nil,
        applyRewording: Bool = true
    ) async {
        let initialClean = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !initialClean.isEmpty else { return }

        if let structuredBatch = StructuredPhysicalNoteParser.parseIfStructured(initialClean) {
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            for item in structuredBatch {
                let outcome = await classifyWithFailover(
                    rawText: item.text,
                    targetEntryId: nil,
                    targetTimestampMs: item.epochMs
                )
                let entryId = UUID().uuidString
                let finalBucket = bucketOverride ?? outcome.bucket
                let overridden = bucketOverride != nil && bucketOverride != outcome.bucket
                let mergedTags = (["Physical note"] + outcome.suggestedTags)
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty }
                    .reduce(into: [String]()) { acc, t in if !acc.contains(t) { acc.append(t) } }

                let entry = CaptureEntry(
                    id: entryId,
                    rawText: item.text,
                    createdAtEpochMs: item.epochMs,
                    updatedAtEpochMs: now,
                    localDate: item.localDate,
                    hourOfDay: -1,
                    dayOfWeek: item.dayOfWeek,
                    timeBlock: .unclassified,
                    source: .physicalNote,
                    audioDeviceName: nil,
                    bucket: finalBucket,
                    tags: mergedTags,
                    syncedToNotebook: false,
                    notebookPageRef: nil,
                    promotedRitualId: nil,
                    promotedRewardId: nil,
                    deviceOrigin: "macOS",
                    mediaSummary: mediaSummary ?? "Physical note",
                    relatedEntryIds: outcome.crossReferencedEntryIds
                )
                let trace = ClassificationTrace(
                    id: UUID().uuidString,
                    entryId: entryId,
                    engine: outcome.engine,
                    modelVersion: outcome.modelVersion,
                    initialBucket: outcome.bucket,
                    finalBucket: finalBucket,
                    confidence: outcome.confidence,
                    ritualScore: outcome.ritualScore,
                    rewardScore: outcome.rewardScore,
                    matchedSignals: outcome.matchedSignals,
                    reasoningSummary: outcome.reasoningSummary,
                    latencyMs: outcome.latencyMs,
                    classifiedAtEpochMs: now,
                    wasManuallyOverridden: overridden,
                    overrideReason: overridden ? "Adjusted during import" : nil,
                    overriddenAtEpochMs: overridden ? now : nil,
                    mentionedDateCue: item.localDate,
                    dateResolutionSummary: "Date tag \(item.localDate) (time unclassified)",
                    placementSummary: nil,
                    crossReferencedEntryIds: outcome.crossReferencedEntryIds,
                    crossReferenceSummary: outcome.crossReferenceSummary,
                    ideaScore: outcome.ideaScore,
                    gratitudeScore: outcome.gratitudeScore,
                    assignedBuckets: outcome.assignedBuckets,
                    bucketSpans: outcome.bucketSpans
                )
                entries.insert(entry, at: 0)
                traces.append(trace)
            }
            let dateCount = Set(structuredBatch.map(\.localDate)).count
            persistToDisk()
            statusMessage = "Captured \(structuredBatch.count) Physical notes across \(dateCount) date(s)"
            triggerAutoSync()
            return
        }

        var cleaned = initialClean
        if applyRewording && rewordingEnabled && !effectiveAiKeys.isEmpty {
            let polished = await previewReword(initialClean)
            if polished.rewordSucceeded && !polished.polishedText.isEmpty {
                cleaned = polished.polishedText
            }
        }

        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let placement = resolveDatesAndPlacement ? previewPlacement(cleaned) : nil
        let effectiveEpoch = placement?.resolvedEpochMs ?? now
        let outcome = await classifyWithFailover(
            rawText: cleaned,
            targetEntryId: nil,
            targetTimestampMs: effectiveEpoch
        )
        let dateObj = Date(timeIntervalSince1970: TimeInterval(effectiveEpoch) / 1000.0)

        let cal = Calendar.current
        let hour = cal.component(.hour, from: dateObj)
        let weekday = cal.component(.weekday, from: dateObj)
        let isoDow = weekday == 1 ? 7 : weekday - 1
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"

        let entryId = UUID().uuidString
        let finalBucket = bucketOverride ?? outcome.bucket
        let overridden = bucketOverride != nil && bucketOverride != outcome.bucket
        let mergedRelated = Array(Set((placement?.relatedEntryIds ?? []) + outcome.crossReferencedEntryIds))

        let entry = CaptureEntry(
            id: entryId,
            rawText: cleaned,
            createdAtEpochMs: effectiveEpoch,
            updatedAtEpochMs: now,
            localDate: df.string(from: dateObj),
            hourOfDay: hour,
            dayOfWeek: isoDow,
            timeBlock: TimeBlock.from(hour: hour),
            source: source,
            audioDeviceName: nil,
            bucket: finalBucket,
            tags: outcome.suggestedTags,
            syncedToNotebook: false,
            notebookPageRef: nil,
            promotedRitualId: nil,
            promotedRewardId: nil,
            deviceOrigin: "macOS",
            mediaSummary: mediaSummary,
            relatedEntryIds: mergedRelated
        )

        let trace = ClassificationTrace(
            id: UUID().uuidString,
            entryId: entryId,
            engine: outcome.engine,
            modelVersion: outcome.modelVersion,
            initialBucket: outcome.bucket,
            finalBucket: finalBucket,
            confidence: outcome.confidence,
            ritualScore: outcome.ritualScore,
            rewardScore: outcome.rewardScore,
            matchedSignals: outcome.matchedSignals,
            reasoningSummary: outcome.reasoningSummary,
            latencyMs: outcome.latencyMs,
            classifiedAtEpochMs: now,
            wasManuallyOverridden: overridden,
            overrideReason: overridden ? "Adjusted during capture" : nil,
            overriddenAtEpochMs: overridden ? now : nil,
            mentionedDateCue: placement?.mentionedDateCue,
            dateResolutionSummary: placement?.dateResolutionSummary,
            placementSummary: placement?.placementSummary,
            crossReferencedEntryIds: outcome.crossReferencedEntryIds,
            crossReferenceSummary: outcome.crossReferenceSummary,
            ideaScore: outcome.ideaScore,
            gratitudeScore: outcome.gratitudeScore,
            assignedBuckets: outcome.assignedBuckets,
            bucketSpans: outcome.bucketSpans
        )

        entries.insert(entry, at: 0)
        traces.append(trace)
        persistToDisk()
        statusMessage = resolveDatesAndPlacement
            ? "Imported to \(entry.localDate) (\(entry.bucket.displayName))"
            : "Captured to \(entry.bucket.displayName)"
        triggerAutoSync()
    }

    public func reclassifyEntry(entryId: String) async {
        guard let eIdx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        let entry = entries[eIdx]
        let outcome = await classifyWithFailover(
            rawText: entry.rawText,
            targetEntryId: entry.id,
            targetTimestampMs: entry.createdAtEpochMs
        )
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        entries[eIdx].bucket = outcome.bucket
        entries[eIdx].tags = outcome.suggestedTags.isEmpty ? entry.tags : outcome.suggestedTags
        entries[eIdx].relatedEntryIds = Array(Set(entry.relatedEntryIds + outcome.crossReferencedEntryIds))
        entries[eIdx].updatedAtEpochMs = now

        let existingTrace = traces.first(where: { $0.entryId == entryId })
        let updatedTrace = ClassificationTrace(
            id: existingTrace?.id ?? UUID().uuidString,
            entryId: entryId,
            engine: outcome.engine,
            modelVersion: outcome.modelVersion,
            initialBucket: outcome.bucket,
            finalBucket: outcome.bucket,
            confidence: outcome.confidence,
            ritualScore: outcome.ritualScore,
            rewardScore: outcome.rewardScore,
            matchedSignals: outcome.matchedSignals,
            reasoningSummary: outcome.reasoningSummary,
            latencyMs: outcome.latencyMs,
            classifiedAtEpochMs: now,
            wasManuallyOverridden: false,
            overrideReason: nil,
            overriddenAtEpochMs: nil,
            mentionedDateCue: existingTrace?.mentionedDateCue,
            dateResolutionSummary: existingTrace?.dateResolutionSummary,
            placementSummary: existingTrace?.placementSummary,
            crossReferencedEntryIds: outcome.crossReferencedEntryIds,
            crossReferenceSummary: outcome.crossReferenceSummary,
            ideaScore: outcome.ideaScore,
            gratitudeScore: outcome.gratitudeScore,
            assignedBuckets: outcome.assignedBuckets,
            bucketSpans: outcome.bucketSpans
        )
        traces.removeAll { $0.entryId == entryId }
        traces.append(updatedTrace)
        persistToDisk()
        statusMessage = "Analyzed by \(outcome.engine)"
        triggerAutoSync()
    }

    public func rewordAndUpdateEntry(entryId: String) async {
        guard let idx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        let res = await rewordEngine.polish(
            rawText: entries[idx].rawText,
            recentEntries: entries,
            apiKeys: effectiveAiKeys,
            primaryProvider: aiProvider,
            selectedModel: geminiModel,
            rewordingEnabled: true,
            customPrompt: rewordingCustomPrompt
        )
        if res.rewordSucceeded && !res.polishedText.isEmpty {
            entries[idx].rawText = res.polishedText
            entries[idx].updatedAtEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
            persistToDisk()
            await reclassifyEntry(entryId: entryId)
            statusMessage = res.wasReworded ? "Reworded via \(res.engineUsed)" : "Transcript already clean"
        } else {
            statusMessage = res.failureReason ?? "Rewording failed"
        }
    }

    private func classifyWithFailover(
        rawText: String,
        targetEntryId: String?,
        targetTimestampMs: Int64
    ) async -> ClassificationOutcome {
        let keys = effectiveAiKeys
        guard !keys.isEmpty else {
            return heuristic.classify(rawText, promptSettings: promptSettings, pendingReason: "No AI Key Configured")
        }
        var lastOutcome: ClassificationOutcome?
        for (idx, key) in keys.enumerated() {
            let provider = idx == 0 && aiProvider != .unknown ? aiProvider : MacAiProvider.detect(apiKey: key)
            let resolvedProvider = provider == .unknown ? .groq : provider
            let resolvedModel = (idx == 0 && resolvedProvider == aiProvider && !geminiModel.isEmpty) ? geminiModel : ""
            let outcome = await gemini.classify(
                rawText: rawText,
                existingEntries: entries,
                rituals: rituals,
                rewards: rewards,
                targetEntryId: targetEntryId,
                targetTimestampMs: targetTimestampMs,
                apiKey: key,
                provider: resolvedProvider,
                model: resolvedModel,
                promptSettings: promptSettings
            )
            lastOutcome = outcome
            let isFallback = outcome.engine.localizedCaseInsensitiveContains("Pending") ||
                outcome.engine.localizedCaseInsensitiveContains("Heuristic")
            if !isFallback {
                return outcome
            }
        }
        return lastOutcome ?? heuristic.classify(rawText, promptSettings: promptSettings, pendingReason: "Classification unavailable")
    }

    public func reclassifyPendingEntries() async {
        let pendingIds = traces.filter {
            $0.engine.localizedCaseInsensitiveContains("Pending") || $0.engine.localizedCaseInsensitiveContains("Heuristic")
        }.map(\.entryId)
        for id in pendingIds {
            await reclassifyEntry(entryId: id)
        }
    }

    public func overrideBucket(entryId: String, newBucket: BucketType) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        if let idx = entries.firstIndex(where: { $0.id == entryId }) {
            entries[idx].bucket = newBucket
            entries[idx].updatedAtEpochMs = now
        }
        if let tidx = traces.firstIndex(where: { $0.entryId == entryId }) {
            traces[tidx].finalBucket = newBucket
            let remaining = traces[tidx].assignedBuckets.filter { $0 != .others && $0 != newBucket }
            traces[tidx].assignedBuckets = [newBucket] + remaining
            traces[tidx].wasManuallyOverridden = newBucket != traces[tidx].initialBucket
            traces[tidx].overrideReason = "Adjusted on macOS"
            traces[tidx].overriddenAtEpochMs = now
        }
        persistToDisk()
        triggerAutoSync()
    }

    public func toggleAssignedBucket(entryId: String, bucket: BucketType) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        guard let eIdx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        guard let tIdx = traces.firstIndex(where: { $0.entryId == entryId }) else {
            overrideBucket(entryId: entryId, newBucket: bucket)
            return
        }
        let current = traces[tIdx].assignedBuckets.isEmpty ? [entries[eIdx].bucket] : traces[tIdx].assignedBuckets
        var nextList: [BucketType]
        if current.contains(bucket) {
            nextList = current.filter { $0 != bucket }
            if nextList.isEmpty { nextList = [.others] }
        } else {
            nextList = (current.filter { $0 != .others } + [bucket]).reduce(into: [BucketType]()) { acc, b in
                if !acc.contains(b) { acc.append(b) }
            }
        }
        let nextPrimary = nextList.first ?? .others
        entries[eIdx].bucket = nextPrimary
        entries[eIdx].updatedAtEpochMs = now
        traces[tIdx].finalBucket = nextPrimary
        traces[tIdx].assignedBuckets = nextList
        traces[tIdx].wasManuallyOverridden = true
        traces[tIdx].overrideReason = "Multi-bucket adjusted on macOS"
        traces[tIdx].overriddenAtEpochMs = now
        persistToDisk()
        triggerAutoSync()
    }

    public func toggleNotebookSync(entryId: String, pageRef: String? = nil) {
        guard let idx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        let nextSynced = !entries[idx].syncedToNotebook
        entries[idx].syncedToNotebook = nextSynced
        if nextSynced {
            entries[idx].notebookPageRef = (pageRef?.isEmpty == false) ? pageRef : nil
        }
        entries[idx].updatedAtEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        persistToDisk()
        triggerAutoSync()
    }

    public func deleteEntry(entryId: String) {
        entries.removeAll { $0.id == entryId }
        traces.removeAll { $0.entryId == entryId }
        tombstones.append(SyncTombstone(id: entryId, entityType: "entry", deletedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)))
        persistToDisk()
        triggerAutoSync()
    }

    public func promoteToRitual(entry: CaptureEntry, cueWindow: String? = nil) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let ritual = DailyRitual(
            id: UUID().uuidString,
            title: entry.rawText,
            cueWindow: cueWindow ?? entry.timeBlock.label,
            sourceEntryId: entry.id,
            createdAtEpochMs: now,
            updatedAtEpochMs: now
        )
        rituals.insert(ritual, at: 0)
        if let idx = entries.firstIndex(where: { $0.id == entry.id }) {
            entries[idx].bucket = .dailyRitual
            entries[idx].promotedRitualId = ritual.id
            entries[idx].updatedAtEpochMs = now
        }
        persistToDisk()
        statusMessage = "Added to Daily Rituals"
        triggerAutoSync()
    }

    public func createRitual(title: String, cueWindow: String) {
        let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        rituals.insert(
            DailyRitual(
                id: UUID().uuidString,
                title: clean,
                cueWindow: cueWindow.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Anytime daily" : cueWindow,
                createdAtEpochMs: now,
                updatedAtEpochMs: now
            ),
            at: 0
        )
        persistToDisk()
        triggerAutoSync()
    }

    public func recordCheckIn(ritual: DailyRitual, status: RitualCheckStatus, note: String) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        let todayIso = df.string(from: Date())
        let previousStatus = checkIns.first(where: { $0.ritualId == ritual.id && $0.dateIso == todayIso })?.status

        if let idx = checkIns.firstIndex(where: { $0.ritualId == ritual.id && $0.dateIso == todayIso }) {
            checkIns[idx].status = status
            checkIns[idx].reflectionNote = note
            checkIns[idx].checkedInAtEpochMs = now
        } else {
            checkIns.insert(
                RitualCheckIn(
                    id: UUID().uuidString,
                    ritualId: ritual.id,
                    dateIso: todayIso,
                    status: status,
                    reflectionNote: note,
                    checkedInAtEpochMs: now
                ),
                at: 0
            )
        }

        if let ridx = rituals.firstIndex(where: { $0.id == ritual.id }) {
            let streak = computeStreak(ritualId: ritual.id, anchorDate: todayIso)
            rituals[ridx].currentStreak = streak
            rituals[ridx].bestStreak = max(rituals[ridx].bestStreak, streak)
            rituals[ridx].updatedAtEpochMs = now
        }

        if status == .followed && previousStatus != .followed {
            for i in rewards.indices where rewards[i].linkedRitualId == ritual.id && rewards[i].status == .locked {
                let next = min(rewards[i].targetSteps, rewards[i].completedSteps + 1)
                rewards[i].completedSteps = next
                if next >= rewards[i].targetSteps {
                    rewards[i].status = .readyToClaim
                    rewards[i].unlockedAtEpochMs = now
                }
                rewards[i].updatedAtEpochMs = now
            }
        }
        persistToDisk()
        triggerAutoSync()
    }

    public func createReward(title: String, milestoneTitle: String, targetSteps: Int, linkedRitualId: String? = nil) {
        let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        rewards.insert(
            MilestoneReward(
                id: UUID().uuidString,
                title: clean,
                milestoneTitle: milestoneTitle.isEmpty ? "Complete core milestone" : milestoneTitle,
                targetSteps: max(1, targetSteps),
                completedSteps: 0,
                linkedRitualId: linkedRitualId,
                status: .locked,
                createdAtEpochMs: now,
                updatedAtEpochMs: now
            ),
            at: 0
        )
        persistToDisk()
        triggerAutoSync()
    }

    public func promoteToReward(entry: CaptureEntry, milestoneTitle: String, targetSteps: Int, linkedRitualId: String?) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let reward = MilestoneReward(
            id: UUID().uuidString,
            title: entry.rawText,
            milestoneTitle: milestoneTitle,
            targetSteps: max(1, targetSteps),
            completedSteps: 0,
            linkedRitualId: linkedRitualId,
            status: .locked,
            sourceEntryId: entry.id,
            createdAtEpochMs: now,
            updatedAtEpochMs: now
        )
        rewards.insert(reward, at: 0)
        if let idx = entries.firstIndex(where: { $0.id == entry.id }) {
            entries[idx].bucket = .milestoneReward
            entries[idx].promotedRewardId = reward.id
            entries[idx].updatedAtEpochMs = now
        }
        persistToDisk()
        statusMessage = "Added to Milestone Rewards"
        triggerAutoSync()
    }

    public func incrementRewardStep(_ reward: MilestoneReward) {
        guard let idx = rewards.firstIndex(where: { $0.id == reward.id }), rewards[idx].status == .locked else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let next = min(rewards[idx].targetSteps, rewards[idx].completedSteps + 1)
        rewards[idx].completedSteps = next
        if next >= rewards[idx].targetSteps {
            rewards[idx].status = .readyToClaim
            rewards[idx].unlockedAtEpochMs = now
        }
        rewards[idx].updatedAtEpochMs = now
        persistToDisk()
        triggerAutoSync()
    }

    public func claimReward(_ reward: MilestoneReward) {
        guard let idx = rewards.firstIndex(where: { $0.id == reward.id }) else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        rewards[idx].completedSteps = rewards[idx].targetSteps
        rewards[idx].status = .claimed
        rewards[idx].unlockedAtEpochMs = rewards[idx].unlockedAtEpochMs ?? now
        rewards[idx].claimedAtEpochMs = now
        rewards[idx].updatedAtEpochMs = now
        persistToDisk()
        triggerAutoSync()
    }

    public func runSynthesis() async {
        guard !isSynthesizing else { return }
        isSynthesizing = true
        let activeKey = effectiveAiKeys.first ?? ""
        let resolvedProv = aiProvider == .unknown ? MacAiProvider.detect(apiKey: activeKey) : aiProvider
        synthesisReport = await gemini.synthesize(
            entries: entries,
            rituals: rituals,
            rewards: rewards,
            apiKey: activeKey,
            provider: resolvedProv,
            model: geminiModel
        )
        isSynthesizing = false
    }

    public func connectGoogleAccount() async {
        isSyncing = true
        do {
            let tokens = try await oauthClient.signInWithLoopback(
                clientId: googleClientId,
                clientSecret: googleClientSecret
            ) { url in
                DispatchQueue.main.async {
                    NSWorkspace.shared.open(url)
                }
            }
            self.googleTokens = tokens
            saveTokens(tokens)
            lastSyncStatus = "Connected as \(tokens.email.isEmpty ? "Google Account" : tokens.email)"
            defaults.set(lastSyncStatus, forKey: "lastSyncStatus")
            await syncNow()
        } catch {
            lastSyncStatus = error.localizedDescription
            defaults.set(lastSyncStatus, forKey: "lastSyncStatus")
            statusMessage = error.localizedDescription
        }
        isSyncing = false
    }

    public func syncNow() async {
        guard let tokens = googleTokens else {
            statusMessage = "Connect your Google account first"
            return
        }
        isSyncing = true
        do {
            let local = buildCurrentEnvelope()
            let (merged, updatedTokens) = try await oauthClient.syncEnvelope(
                local: local,
                clientId: googleClientId,
                clientSecret: googleClientSecret,
                tokens: tokens
            )
            if let remoteSettings = merged.syncedSettings {
                applyRemoteSyncedSettings(remoteSettings)
            }
            self.entries = merged.entries
            self.traces = merged.traces
            self.rituals = merged.rituals
            self.checkIns = merged.checkIns
            self.rewards = merged.rewards
            self.tombstones = merged.tombstones
            self.googleTokens = updatedTokens
            saveTokens(updatedTokens)

            let nowSec = Int(Date().timeIntervalSince1970)
            self.lastSyncEpochMs = Int64(nowSec) * 1000
            self.lastSyncStatus = "Synced \(merged.entries.count) thoughts & settings with Google Drive"
            defaults.set(nowSec, forKey: "lastSyncEpochSec")
            defaults.set(lastSyncStatus, forKey: "lastSyncStatus")
            persistToDisk()
            statusMessage = lastSyncStatus
        } catch {
            lastSyncStatus = "Sync error: \(error.localizedDescription)"
            defaults.set(lastSyncStatus, forKey: "lastSyncStatus")
            statusMessage = lastSyncStatus
        }
        isSyncing = false
    }

    public func importNativeJson(from data: Data) throws -> Int {
        let imported = try NotebookBridgeExporter.decodeImportEnvelope(from: data)
        let local = SyncEnvelope(
            schemaVersion: 2,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: "macOS",
            entries: entries,
            traces: traces,
            rituals: rituals,
            checkIns: checkIns,
            rewards: rewards,
            tombstones: tombstones,
            syncedSettings: toSyncedSettings()
        )
        let merged = ScatterSyncEngine.merge(local: local, remote: imported, deviceName: "macOS")
        self.entries = merged.entries
        self.traces = merged.traces
        self.rituals = merged.rituals
        self.checkIns = merged.checkIns
        self.rewards = merged.rewards
        self.tombstones = merged.tombstones
        if let s = merged.syncedSettings { applyRemoteSyncedSettings(s) }
        persistToDisk()
        statusMessage = "Imported \(imported.entries.count) thoughts from native JSON"
        triggerAutoSync()
        return imported.entries.count
    }

    public func exportFullJsonString() -> String {
        NotebookBridgeExporter.export(
            format: .fullJson,
            items: capturesWithTraces,
            rituals: rituals,
            checkIns: checkIns,
            rewards: rewards,
            includeTracesInMarkdown: true
        )
    }

    public func signOutGoogle() {
        googleTokens = nil
        MacKeychainStore.delete(account: keychainTokensAccount)
        defaults.removeObject(forKey: "googleTokens")
        lastSyncStatus = "Signed out"
        defaults.set(lastSyncStatus, forKey: "lastSyncStatus")
    }

    private func computeStreak(ritualId: String, anchorDate: String) -> Int {
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        guard var cursor = df.date(from: anchorDate) else { return 0 }
        let byDate = Dictionary(uniqueKeysWithValues: checkIns.filter { $0.ritualId == ritualId }.map { ($0.dateIso, $0.status) })
        var streak = 0
        while true {
            let key = df.string(from: cursor)
            if byDate[key] == .followed || byDate[key] == .partial {
                streak += 1
                cursor = Calendar.current.date(byAdding: .day, value: -1, to: cursor) ?? cursor
            } else {
                break
            }
        }
        return streak
    }

    private func markSettingsUpdated() {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        settingsUpdatedAtEpochMs = now
        defaults.set(Double(now), forKey: "settingsUpdatedAtEpochMs")
        triggerAutoSync()
    }

    public func triggerAutoSync(immediate: Bool = false) {
        autoSyncTask?.cancel()
        autoSyncTask = Task { [weak self] in
            if !immediate {
                try? await Task.sleep(for: .milliseconds(400))
            }
            guard !Task.isCancelled, let self else { return }
            await self.pushAutoSyncCycle()
        }
    }

    private func pushAutoSyncCycle() async {
        // 1. Instant LAN push to discovered Android peers
        if let peerClient = androidPeerClient, !peerClient.currentPeerNames.isEmpty {
            let local = buildCurrentEnvelope()
            if let remoteMerged = await peerClient.pushEnvelope(local) {
                let remerged = ScatterSyncEngine.merge(local: buildCurrentEnvelope(), remote: remoteMerged, deviceName: "macOS")
                if let s = remerged.syncedSettings { applyRemoteSyncedSettings(s) }
                self.entries = remerged.entries
                self.traces = remerged.traces
                self.rituals = remerged.rituals
                self.checkIns = remerged.checkIns
                self.rewards = remerged.rewards
                self.tombstones = remerged.tombstones
                let nowSec = Int(Date().timeIntervalSince1970)
                self.lastSyncEpochMs = Int64(nowSec) * 1000
                self.lastSyncStatus = "Instant LAN synced \(remerged.entries.count) thoughts"
                self.lanSyncStatus = "Auto-synced with \(peerClient.currentPeerNames.joined(separator: ", "))"
                persistToDisk()
            }
        }
        // 2. Push to Google Drive if connected
        if googleTokens != nil {
            await syncNow()
        }
    }

    private func toSyncedSettings() -> SyncedUserSettings {
        SyncedUserSettings(
            updatedAtEpochMs: settingsUpdatedAtEpochMs > 0 ? settingsUpdatedAtEpochMs : Int64(Date().timeIntervalSince1970 * 1000),
            themePreference: themePreference.rawValue.uppercased(),
            designPreset: designPresetRaw,
            defaultNotebookPage: defaultNotebookPage,
            wakePhrase: wakePhrase,
            stopPhrase: stopPhrase,
            rewordingEnabled: rewordingEnabled,
            rewordingCustomPrompt: rewordingCustomPrompt,
            autoSaveHandsFreeEnabled: autoSaveHandsFreeEnabled,
            aiDetectedProvider: aiProvider.rawValue.uppercased(),
            aiSelectedModel: geminiModel,
            aiAvailableModels: aiAvailableModels,
            aiVerified: aiVerified,
            aiApiKeys: effectiveAiKeys,
            transcriptionApiKeys: [],
            visionApiKeys: visionApiKeys,
            decisionPromptTemplate: promptSettings.promptTemplate,
            dailyRitualDefinition: promptSettings.dailyRitualDefinition,
            milestoneRewardDefinition: promptSettings.milestoneRewardDefinition,
            highValueIdeasDefinition: promptSettings.highValueIdeasDefinition,
            gratitudeDefinition: promptSettings.gratitudeDefinition,
            othersDefinition: promptSettings.othersDefinition
        )
    }

    private func applyRemoteSyncedSettings(_ remote: SyncedUserSettings) {
        let mergedAiKeys = (remote.aiApiKeys + effectiveAiKeys)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        if mergedAiKeys != aiApiKeys, !mergedAiKeys.isEmpty {
            aiApiKeys = mergedAiKeys
            saveAiKeyPoolToKeychain(mergedAiKeys)
            if let first = mergedAiKeys.first {
                geminiApiKey = first
                saveAiKeyToKeychain(first)
                aiProvider = MacAiProvider.detect(apiKey: first)
                defaults.set(aiProvider.rawValue, forKey: "aiProvider")
            }
        }

        let mergedVisionKeys = (remote.visionApiKeys + visionApiKeys)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .reduce(into: [String]()) { acc, k in if !acc.contains(k) { acc.append(k) } }
        if mergedVisionKeys != visionApiKeys {
            visionApiKeys = mergedVisionKeys
            visionVerified = !mergedVisionKeys.isEmpty
            visionVerifyStatus = mergedVisionKeys.isEmpty ? "Uses Engine 2 / Vision keys" : "\(mergedVisionKeys.count) Engine 3 key(s)"
            saveVisionKeyPoolToKeychain(mergedVisionKeys)
        }

        guard remote.updatedAtEpochMs > settingsUpdatedAtEpochMs else { return }
        settingsUpdatedAtEpochMs = remote.updatedAtEpochMs
        defaults.set(Double(remote.updatedAtEpochMs), forKey: "settingsUpdatedAtEpochMs")

        if let theme = ThemePreference.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(remote.themePreference) == .orderedSame }) {
            themePreference = theme
            defaults.set(theme.rawValue, forKey: "themePreference")
        }
        if !remote.designPreset.isEmpty {
            designPresetRaw = remote.designPreset
            defaults.set(designPresetRaw, forKey: "designPresetRaw")
        }
        if !remote.defaultNotebookPage.isEmpty && remote.defaultNotebookPage != "p. 20" {
            defaultNotebookPage = remote.defaultNotebookPage
            defaults.set(defaultNotebookPage, forKey: "defaultNotebookPage")
        }
        if !remote.wakePhrase.isEmpty {
            wakePhrase = remote.wakePhrase
            defaults.set(wakePhrase, forKey: "wakePhrase")
        }
        if !remote.stopPhrase.isEmpty {
            stopPhrase = remote.stopPhrase
            defaults.set(stopPhrase, forKey: "stopPhrase")
        }
        rewordingEnabled = remote.rewordingEnabled
        defaults.set(rewordingEnabled, forKey: "rewordingEnabled")
        rewordingCustomPrompt = remote.rewordingCustomPrompt
        defaults.set(rewordingCustomPrompt, forKey: "rewordingCustomPrompt")
        autoSaveHandsFreeEnabled = remote.autoSaveHandsFreeEnabled
        defaults.set(autoSaveHandsFreeEnabled, forKey: "autoSaveHandsFreeEnabled")

        if !remote.aiSelectedModel.isEmpty {
            geminiModel = remote.aiSelectedModel
            defaults.set(geminiModel, forKey: "geminiModel")
        }
        if !remote.aiAvailableModels.isEmpty {
            aiAvailableModels = remote.aiAvailableModels
            defaults.set(aiAvailableModels, forKey: "aiAvailableModels")
        }
        if remote.aiVerified {
            aiVerified = true
            defaults.set(true, forKey: "aiVerified")
            aiVerifyStatus = "Synced \(aiProvider.displayName) · \(geminiModel)"
            defaults.set(aiVerifyStatus, forKey: "aiVerifyStatus")
        }

        let nextPrompt = DecisionPromptSettings(
            promptTemplate: remote.decisionPromptTemplate.isEmpty ? promptSettings.promptTemplate : remote.decisionPromptTemplate,
            dailyRitualDefinition: remote.dailyRitualDefinition.isEmpty ? promptSettings.dailyRitualDefinition : remote.dailyRitualDefinition,
            milestoneRewardDefinition: remote.milestoneRewardDefinition.isEmpty ? promptSettings.milestoneRewardDefinition : remote.milestoneRewardDefinition,
            highValueIdeasDefinition: remote.highValueIdeasDefinition.isEmpty ? promptSettings.highValueIdeasDefinition : remote.highValueIdeasDefinition,
            gratitudeDefinition: remote.gratitudeDefinition.isEmpty ? promptSettings.gratitudeDefinition : remote.gratitudeDefinition,
            othersDefinition: remote.othersDefinition.isEmpty ? promptSettings.othersDefinition : remote.othersDefinition
        )
        promptSettings = nextPrompt
        if let pData = try? JSONEncoder().encode(nextPrompt) {
            defaults.set(pData, forKey: "decisionPromptSettings")
        }
    }

    private func saveAiKeyToKeychain(_ key: String) {
        if key.isEmpty {
            MacKeychainStore.delete(account: keychainAiKeyAccount)
        } else if let data = key.data(using: .utf8) {
            MacKeychainStore.saveData(data, account: keychainAiKeyAccount)
        }
    }

    private func saveAiKeyPoolToKeychain(_ keys: [String]) {
        if keys.isEmpty {
            MacKeychainStore.delete(account: keychainAiPoolAccount)
        } else if let data = try? JSONEncoder().encode(keys) {
            MacKeychainStore.saveData(data, account: keychainAiPoolAccount)
        }
    }

    private func saveVisionKeyPoolToKeychain(_ keys: [String]) {
        if keys.isEmpty {
            MacKeychainStore.delete(account: keychainVisionPoolAccount)
        } else if let data = try? JSONEncoder().encode(keys) {
            MacKeychainStore.saveData(data, account: keychainVisionPoolAccount)
        }
    }

    private func saveTokens(_ tokens: GoogleAuthTokens) {
        if let data = try? JSONEncoder().encode(tokens) {
            MacKeychainStore.saveData(data, account: keychainTokensAccount)
        }
    }

    private func persistToDisk() {
        let envelope = SyncEnvelope(
            schemaVersion: 1,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: "macOS",
            entries: entries,
            traces: traces,
            rituals: rituals,
            checkIns: checkIns,
            rewards: rewards,
            tombstones: tombstones
        )
        if let data = try? JSONEncoder().encode(envelope) {
            try? data.write(to: storeUrl, options: [.atomic])
        }
    }

    private func loadFromDisk() {
        guard let data = try? Data(contentsOf: storeUrl),
              let envelope = try? JSONDecoder().decode(SyncEnvelope.self, from: data)
        else { return }
        let legacyEntryTexts: Set<String> = [
            "Every morning take a 10-minute walk before checking notifications so scatterfocus ideas surface naturally",
            "Reward myself with a slow single-origin pour-over at the corner cafe once I hit a 5-day morning walk streak",
            "Write two unedited sentences in the paper notebook at 21:30 before shutting the desk lamp off",
            "Pick up a bottle of deep indigo fountain pen ink after finishing the weekly scatterfocus notebook review"
        ]
        let legacyRitualTitles: Set<String> = [
            "10-minute morning walk without headphones",
            "Two-sentence notebook wind-down before bed"
        ]
        let legacyRewardTitles: Set<String> = [
            "Single-origin pour-over & quiet hour at neighborhood cafe",
            "Japanese brass fountain pen ink refill"
        ]
        self.entries = envelope.entries.filter { !legacyEntryTexts.contains($0.rawText) }
        let keptIds = Set(self.entries.map(\.id))
        self.traces = envelope.traces.filter { keptIds.contains($0.entryId) }
        self.rituals = envelope.rituals.filter { !legacyRitualTitles.contains($0.title) }
        self.checkIns = envelope.checkIns
        self.rewards = envelope.rewards.filter { !legacyRewardTitles.contains($0.title) }
        self.tombstones = envelope.tombstones
    }

    /// Reads optional git-ignored `~/.scattermaster/oauth.local.json` for personal Desktop OAuth Client IDs.
    private static func loadLocalDesktopClientIdFallback() -> String {
        let home = FileManager.default.homeDirectoryForCurrentUser
        let url = home.appendingPathComponent(".scattermaster/oauth.local.json")
        guard let data = try? Data(contentsOf: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let id = (json["googleDesktopClientId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        else { return "" }
        return id
    }

    private static func loadLocalDesktopClientSecretFallback() -> String {
        let home = FileManager.default.homeDirectoryForCurrentUser
        let url = home.appendingPathComponent(".scattermaster/oauth.local.json")
        guard let data = try? Data(contentsOf: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let sec = (json["googleDesktopClientSecret"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        else { return "" }
        return sec
    }

    private func buildCurrentEnvelope() -> SyncEnvelope {
        SyncEnvelope(
            schemaVersion: 2,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: "macOS",
            entries: entries,
            traces: traces,
            rituals: rituals,
            checkIns: checkIns,
            rewards: rewards,
            tombstones: tombstones,
            syncedSettings: toSyncedSettings()
        )
    }

    private func startLanSyncServer() {
        let server = LanSyncServer { [weak self] remote in
            await MainActor.run {
                guard let self else { return remote }
                let local = self.buildCurrentEnvelope()
                let merged = ScatterSyncEngine.merge(local: local, remote: remote, deviceName: "macOS")
                if let s = merged.syncedSettings { self.applyRemoteSyncedSettings(s) }
                self.entries = merged.entries
                self.traces = merged.traces
                self.rituals = merged.rituals
                self.checkIns = merged.checkIns
                self.rewards = merged.rewards
                self.tombstones = merged.tombstones
                let nowSec = Int(Date().timeIntervalSince1970)
                self.lastSyncEpochMs = Int64(nowSec) * 1000
                self.lastSyncStatus = "Wi-Fi synced \(merged.entries.count) thoughts with \(remote.originDevice)"
                self.lanSyncStatus = "Last Wi-Fi sync with \(remote.originDevice)"
                self.statusMessage = self.lastSyncStatus
                self.defaults.set(nowSec, forKey: "lastSyncEpochSec")
                self.defaults.set(self.lastSyncStatus, forKey: "lastSyncStatus")
                self.persistToDisk()
                return merged
            }
        }
        self.lanServer = server
        server.start(
            onReady: { [weak self] endpoint in
                Task { @MainActor in
                    self?.localLanUrl = endpoint
                    self?.lanSyncStatus = "Ready on Wi-Fi (\(endpoint))"
                }
            },
            onError: { [weak self] errMsg in
                Task { @MainActor in
                    self?.lanSyncStatus = errMsg
                }
            }
        )
    }

    private func startAndroidPeerBrowser() {
        let client = AndroidPeerSyncClient()
        self.androidPeerClient = client
        client.start { [weak self] names in
            Task { @MainActor in
                let prevEmpty = self?.discoveredAndroidPeers.isEmpty ?? true
                self?.discoveredAndroidPeers = names
                if prevEmpty && !names.isEmpty {
                    self?.triggerAutoSync(immediate: true)
                }
            }
        }
    }
}
