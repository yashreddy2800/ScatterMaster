import AppKit
import Foundation

@MainActor
public final class ScatterStore: ObservableObject {
    @Published public var entries: [CaptureEntry] = []
    @Published public var traces: [ClassificationTrace] = []
    @Published public var rituals: [DailyRitual] = []
    @Published public var checkIns: [RitualCheckIn] = []
    @Published public var rewards: [MilestoneReward] = []
    @Published public var tombstones: [SyncTombstone] = []

    @Published public var themePreference: ThemePreference
    @Published public var geminiApiKey: String
    @Published public var geminiModel: String
    @Published public var aiProvider: MacAiProvider
    @Published public var aiAvailableModels: [String] = []
    @Published public var aiVerified: Bool = false
    @Published public var aiVerifyStatus: String = "Not detected"
    @Published public var isVerifyingAi: Bool = false
    @Published public var googleClientId: String
    @Published public var googleTokens: GoogleAuthTokens?
    @Published public var lastSyncEpochMs: Int64
    @Published public var lastSyncStatus: String
    @Published public var defaultNotebookPage: String

    @Published public var synthesisReport: AiSynthesisReport?
    @Published public var isSynthesizing: Bool = false
    @Published public var isSyncing: Bool = false
    @Published public var statusMessage: String?

    private let heuristic = OnDeviceHeuristicClassifier()
    private let gemini = GeminiFreeTierClassifier()
    private let oauthClient = GoogleOAuthDriveClient()
    private let defaults = UserDefaults.standard
    private let storeUrl: URL

    public init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let dir = appSupport.appendingPathComponent("ScatterMasterMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.storeUrl = dir.appendingPathComponent("scattermaster_store.json")

        self.themePreference = ThemePreference(rawValue: defaults.string(forKey: "themePreference") ?? "") ?? .system
        let initialKey = defaults.string(forKey: "geminiApiKey") ?? ""
        self.geminiApiKey = initialKey
        self.geminiModel = defaults.string(forKey: "geminiModel") ?? "gemini-2.5-flash"
        self.aiProvider = MacAiProvider(rawValue: defaults.string(forKey: "aiProvider") ?? "") ?? MacAiProvider.detect(apiKey: initialKey)
        self.aiAvailableModels = (defaults.array(forKey: "aiAvailableModels") as? [String]) ?? []
        self.aiVerified = defaults.bool(forKey: "aiVerified")
        self.aiVerifyStatus = defaults.string(forKey: "aiVerifyStatus") ?? "Not detected"
        self.googleClientId = defaults.string(forKey: "googleClientId") ?? ""
        self.lastSyncEpochMs = Int64(defaults.integer(forKey: "lastSyncEpochSec")) * 1000
        self.lastSyncStatus = defaults.string(forKey: "lastSyncStatus") ?? "Not connected"
        self.defaultNotebookPage = defaults.string(forKey: "defaultNotebookPage") ?? "p. 20"

        if let tokenData = defaults.data(forKey: "googleTokens"),
           let decoded = try? JSONDecoder().decode(GoogleAuthTokens.self, from: tokenData)
        {
            self.googleTokens = decoded
        } else {
            self.googleTokens = nil
        }

        loadFromDisk()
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
    }

    public func verifyAiKey(_ key: String, preferredModel: String = "") async {
        let cleanKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        self.geminiApiKey = cleanKey
        self.aiVerified = false
        self.aiProvider = .unknown
        self.aiVerifyStatus = cleanKey.isEmpty ? "Not detected" : "Testing key & loading models..."
        defaults.set(cleanKey, forKey: "geminiApiKey")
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
    }

    public func selectAiModel(_ model: String) {
        self.geminiModel = model
        defaults.set(model, forKey: "geminiModel")
        if aiVerified {
            self.aiVerifyStatus = "Verified \(aiProvider.displayName) · \(model)"
            defaults.set(aiVerifyStatus, forKey: "aiVerifyStatus")
        }
    }

    public func saveSettings(
        geminiKey: String,
        geminiModel: String,
        googleClientId: String,
        defaultPage: String
    ) {
        self.geminiApiKey = geminiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        self.geminiModel = geminiModel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "gemini-2.5-flash" : geminiModel
        self.googleClientId = googleClientId.trimmingCharacters(in: .whitespacesAndNewlines)
        self.defaultNotebookPage = defaultPage.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "p. 20" : defaultPage

        defaults.set(self.geminiApiKey, forKey: "geminiApiKey")
        defaults.set(self.geminiModel, forKey: "geminiModel")
        defaults.set(self.googleClientId, forKey: "googleClientId")
        defaults.set(self.defaultNotebookPage, forKey: "defaultNotebookPage")
    }

    public func previewClassify(_ text: String) -> ClassificationOutcome {
        heuristic.classify(text)
    }

    public func previewPlacement(_ text: String) -> DatePlacementResult {
        DateAndPlacementResolver.resolve(
            rawText: text,
            existingEntries: entries,
            rituals: rituals,
            rewards: rewards
        )
    }

    public func captureThought(
        rawText: String,
        source: CaptureSource = .macDesktop,
        bucketOverride: BucketType? = nil,
        resolveDatesAndPlacement: Bool = false,
        mediaSummary: String? = nil
    ) async {
        let cleaned = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return }

        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let placement = resolveDatesAndPlacement ? previewPlacement(cleaned) : nil
        let effectiveEpoch = placement?.resolvedEpochMs ?? now
        let outcome = await gemini.classify(
            rawText: cleaned,
            existingEntries: entries,
            rituals: rituals,
            rewards: rewards,
            targetEntryId: nil,
            targetTimestampMs: effectiveEpoch,
            apiKey: geminiApiKey,
            provider: aiProvider,
            model: geminiModel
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
            crossReferenceSummary: outcome.crossReferenceSummary
        )

        entries.insert(entry, at: 0)
        traces.append(trace)
        persistToDisk()
        statusMessage = resolveDatesAndPlacement
            ? "Imported to \(entry.localDate) (\(entry.bucket.displayName))"
            : "Captured to \(entry.bucket.displayName)"
    }

    public func reclassifyEntry(entryId: String) async {
        guard let eIdx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        let entry = entries[eIdx]
        let outcome = await gemini.classify(
            rawText: entry.rawText,
            existingEntries: entries,
            rituals: rituals,
            rewards: rewards,
            targetEntryId: entry.id,
            targetTimestampMs: entry.createdAtEpochMs,
            apiKey: geminiApiKey,
            provider: aiProvider,
            model: geminiModel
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
            crossReferenceSummary: outcome.crossReferenceSummary
        )
        traces.removeAll { $0.entryId == entryId }
        traces.append(updatedTrace)
        persistToDisk()
        statusMessage = "Analyzed by \(outcome.engine)"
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
            traces[tidx].wasManuallyOverridden = newBucket != traces[tidx].initialBucket
            traces[tidx].overrideReason = "Adjusted on macOS"
            traces[tidx].overriddenAtEpochMs = now
        }
        persistToDisk()
    }

    public func toggleNotebookSync(entryId: String, pageRef: String? = nil) {
        guard let idx = entries.firstIndex(where: { $0.id == entryId }) else { return }
        let nextSynced = !entries[idx].syncedToNotebook
        entries[idx].syncedToNotebook = nextSynced
        if nextSynced {
            entries[idx].notebookPageRef = (pageRef?.isEmpty == false) ? pageRef : defaultNotebookPage
        }
        entries[idx].updatedAtEpochMs = Int64(Date().timeIntervalSince1970 * 1000)
        persistToDisk()
    }

    public func deleteEntry(entryId: String) {
        entries.removeAll { $0.id == entryId }
        traces.removeAll { $0.entryId == entryId }
        tombstones.append(SyncTombstone(id: entryId, entityType: "entry", deletedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)))
        persistToDisk()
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
    }

    public func runSynthesis() async {
        guard !isSynthesizing else { return }
        isSynthesizing = true
        synthesisReport = await gemini.synthesize(
            entries: entries,
            rituals: rituals,
            rewards: rewards,
            apiKey: geminiApiKey,
            provider: aiProvider,
            model: geminiModel
        )
        isSynthesizing = false
    }

    public func connectGoogleAccount() async {
        isSyncing = true
        do {
            let tokens = try await oauthClient.signInWithLoopback(clientId: googleClientId) { url in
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
            let local = SyncEnvelope(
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
            let (merged, updatedTokens) = try await oauthClient.syncEnvelope(
                local: local,
                clientId: googleClientId,
                tokens: tokens
            )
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
            self.lastSyncStatus = "Synced \(merged.entries.count) thoughts with Google Drive"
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

    public func signOutGoogle() {
        googleTokens = nil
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

    private func saveTokens(_ tokens: GoogleAuthTokens) {
        if let data = try? JSONEncoder().encode(tokens) {
            defaults.set(data, forKey: "googleTokens")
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
}
