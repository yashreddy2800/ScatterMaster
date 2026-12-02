import Foundation

public enum MacAiProvider: String, Codable, CaseIterable, Sendable {
    case groq = "GROQ"
    case gemini = "GEMINI"
    case openai = "OPENAI"
    case openrouter = "OPENROUTER"
    case unknown = "UNKNOWN"

    public var displayName: String {
        switch self {
        case .groq: "Groq"
        case .gemini: "Google Gemini"
        case .openai: "OpenAI"
        case .openrouter: "OpenRouter"
        case .unknown: "Not detected"
        }
    }

    public var baseUrl: String {
        switch self {
        case .groq: "https://api.groq.com/openai/v1"
        case .gemini: "https://generativelanguage.googleapis.com/v1beta"
        case .openai: "https://api.openai.com/v1"
        case .openrouter: "https://openrouter.ai/api/v1"
        case .unknown: ""
        }
    }

    public static func detect(apiKey: String) -> MacAiProvider {
        let k = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if k.hasPrefix("gsk_") { return .groq }
        if k.hasPrefix("AIza") { return .gemini }
        if k.hasPrefix("sk-or-") { return .openrouter }
        if k.hasPrefix("sk-") { return .openai }
        return .unknown
    }
}

public struct AiKeyVerificationResult: Sendable {
    public let verified: Bool
    public let provider: MacAiProvider
    public let selectedModel: String
    public let availableModels: [String]
    public let statusMessage: String
}

public struct ClassificationOutcome: Sendable, Equatable {
    public let bucket: BucketType
    public let confidence: Float
    public let ritualScore: Float
    public let rewardScore: Float
    public let ideaScore: Float
    public let gratitudeScore: Float
    public let assignedBuckets: [BucketType]
    public let bucketSpans: [BucketWordSpan]
    public let matchedSignals: [String]
    public let reasoningSummary: String
    public let engine: String
    public let modelVersion: String
    public let suggestedTags: [String]
    public let latencyMs: Int64
    public let crossReferencedEntryIds: [String]
    public let crossReferenceSummary: String?

    public init(
        bucket: BucketType,
        confidence: Float,
        ritualScore: Float,
        rewardScore: Float,
        ideaScore: Float = 0,
        gratitudeScore: Float = 0,
        assignedBuckets: [BucketType]? = nil,
        bucketSpans: [BucketWordSpan] = [],
        matchedSignals: [String],
        reasoningSummary: String,
        engine: String,
        modelVersion: String,
        suggestedTags: [String],
        latencyMs: Int64,
        crossReferencedEntryIds: [String] = [],
        crossReferenceSummary: String? = nil
    ) {
        self.bucket = bucket
        self.confidence = confidence
        self.ritualScore = ritualScore
        self.rewardScore = rewardScore
        self.ideaScore = ideaScore
        self.gratitudeScore = gratitudeScore
        let resolved = assignedBuckets ?? []
        self.assignedBuckets = resolved.isEmpty ? [bucket] : resolved
        self.bucketSpans = bucketSpans
        self.matchedSignals = matchedSignals
        self.reasoningSummary = reasoningSummary
        self.engine = engine
        self.modelVersion = modelVersion
        self.suggestedTags = suggestedTags
        self.latencyMs = latencyMs
        self.crossReferencedEntryIds = crossReferencedEntryIds
        self.crossReferenceSummary = crossReferenceSummary
    }
}

private struct SignalRule {
    let pattern: NSRegularExpression
    let weight: Float
    let label: String

    init(_ regex: String, _ weight: Float, _ label: String) {
        self.pattern = try! NSRegularExpression(pattern: regex, options: [.caseInsensitive])
        self.weight = weight
        self.label = label
    }
}

public final class OnDeviceHeuristicClassifier: Sendable {
    private let ritualRules: [SignalRule] = [
        SignalRule(#"\b(every (day|morning|evening|night)|daily|each (morning|day|night)|nightly|weekly)\b"#, 0.34, "recurring cadence"),
        SignalRule(#"\b(1%|one percent|micro[- ]habit|small habit|daily ritual|ritual|routine|practice)\b"#, 0.32, "1% ritual framing"),
        SignalRule(#"\b(before (bed|sleep|work|laptop|opening|checking)|after waking|right after)\b"#, 0.25, "daily habit anchor"),
        SignalRule(#"\b(walk|stretch|meditate|breathe|journal|write|read|hydrate|drink water|sunlight|review|declutter|floss|reflect)\b"#, 0.22, "actionable practice verb"),
        SignalRule(#"\b(\d+[- ]?(min|minute|minutes|pages|sentences|breaths))\b"#, 0.18, "bounded micro-scope"),
        SignalRule(#"\b(without (phone|screens|headphones)|no screens)\b"#, 0.18, "attention boundary"),
    ]

    private let rewardRules: [SignalRule] = [
        SignalRule(#"\b(reward|treat myself|celebrate|indulge|splurge|gift myself|earned)\b"#, 0.38, "explicit reward intent"),
        SignalRule(#"\b(after (finishing|shipping|completing|launching|submitting)|once i (hit|finish|ship|complete|reach)|when i (finish|complete|hit|unlock)|streak)\b"#, 0.34, "milestone completion gate"),
        SignalRule(#"\b(milestone|unlock|goal met|target reached|demo|release|launch)\b"#, 0.24, "milestone marker"),
        SignalRule(#"\b(coffee|pour[- ]over|espresso|ramen|dinner|dessert|gelato|movie|concert|game|bookshop|vinyl|massage|spa|day off|weekend trip|buy|order|pick up)\b"#, 0.26, "tangible treat or acquisition"),
        SignalRule(#"\b(fountain pen|ink|headphones|gadget|shoes|jacket|camera)\b"#, 0.22, "desired object reward"),
    ]

    private let ideaRules: [SignalRule] = [
        SignalRule(#"\b(idea|feature|option to|should have|what if|architecture|prototype|design|product|workflow|leverage|system|automate)\b"#, 0.34, "product/feature idea"),
        SignalRule(#"\b(hypothesis|model|concept|insight|strategy|improve|experiment|framework|refactor)\b"#, 0.28, "insight/hypothesis"),
    ]

    private let gratitudeRules: [SignalRule] = [
        SignalRule(#"\b(grateful|thankful|thanks|thank you|appreciate|appreciation|blessed|fortunate|lucky|kindness|helped me)\b"#, 0.38, "gratitude expression"),
        SignalRule(#"\b(glad|warmth|joy|cherish|wonderful|peaceful moment|shoutout)\b"#, 0.24, "savoring moment"),
    ]

    private let tagKeywords: [(String, String)] = [
        ("walk", "walk"),
        ("morning", "morning"),
        ("evening", "evening"),
        ("night", "evening"),
        ("notebook", "notebook"),
        ("journal", "notebook"),
        ("coffee", "coffee"),
        ("pour-over", "coffee"),
        ("read", "reading"),
        ("stretch", "movement"),
        ("breathe", "breathwork"),
        ("focus", "focus"),
        ("milestone", "milestone"),
        ("streak", "streak"),
        ("idea", "idea"),
        ("grateful", "gratitude"),
        ("thank", "gratitude"),
        ("copy", "copy"),
    ]

    public init() {}

    public func classify(
        _ rawText: String,
        promptSettings: DecisionPromptSettings = DecisionPromptSettings(),
        pendingReason: String? = nil
    ) -> ClassificationOutcome {
        let start = DispatchTime.now().uptimeNanoseconds
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = trimmed.lowercased()

        let ritualEval = evaluateBucket(.dailyRitual, rawText: trimmed, rules: ritualRules, settings: promptSettings)
        let rewardEval = evaluateBucket(.milestoneReward, rawText: trimmed, rules: rewardRules, settings: promptSettings)
        let ideaEval = evaluateBucket(.highValueIdeas, rawText: trimmed, rules: ideaRules, settings: promptSettings)
        let gratitudeEval = evaluateBucket(.gratitude, rawText: trimmed, rules: gratitudeRules, settings: promptSettings)

        let total = max(0.01, ritualEval.raw + rewardEval.raw + ideaEval.raw + gratitudeEval.raw)
        let ritualScore = min(0.95, max(0.02, ritualEval.raw / total))
        let rewardScore = min(0.95, max(0.02, rewardEval.raw / total))
        let ideaScore = min(0.95, max(0.02, ideaEval.raw / total))
        let gratitudeScore = min(0.95, max(0.02, gratitudeEval.raw / total))

        let ranked: [(BucketType, Float, [String])] = [
            (.dailyRitual, ritualEval.raw, ritualEval.hits),
            (.milestoneReward, rewardEval.raw, rewardEval.hits),
            (.highValueIdeas, ideaEval.raw, ideaEval.hits),
            (.gratitude, gratitudeEval.raw, gratitudeEval.hits),
        ].sorted { $0.1 > $1.1 }

        let qualifying = ranked.filter { $0.1 >= 0.22 }.map(\.0)
        let assignedBuckets: [BucketType] = qualifying.isEmpty ? [.others] : qualifying
        let primaryBucket: BucketType = assignedBuckets.first ?? .others

        let spans = (ritualEval.spans + rewardEval.spans + ideaEval.spans + gratitudeEval.spans)
            .filter { assignedBuckets.contains($0.bucket) }

        let topRaw = ranked.first?.1 ?? 0
        let confidence: Float = primaryBucket == .others
            ? 0.62
            : min(0.96, max(0.55, 0.56 + topRaw * 0.45))

        let allHits = (ranked.flatMap(\.2))
        let matchedSignals = allHits.isEmpty ? ["neutral memo / general note"] : Array(allHits.prefix(4))
        let reasoning: String = switch primaryBucket {
        case .dailyRitual:
            "Matched repeatable 1% ritual cues (\(ritualEval.hits.prefix(2).joined(separator: ", ")))."
        case .milestoneReward:
            "Matched milestone-gated reward phrasing (\(rewardEval.hits.prefix(2).joined(separator: ", ")))."
        case .highValueIdeas:
            "Matched high-value idea or product insight signals (\(ideaEval.hits.prefix(2).joined(separator: ", ")))."
        case .gratitude:
            "Matched expression of gratitude or appreciation (\(gratitudeEval.hits.prefix(2).joined(separator: ", ")))."
        case .others:
            "No strong Ritual, Reward, Idea, or Gratitude trigger matched; routed to Others."
        }

        var tags: [String] = []
        for (keyword, tag) in tagKeywords where normalized.contains(keyword) {
            if !tags.contains(tag) { tags.append(tag) }
            if tags.count >= 3 { break }
        }

        let elapsedMs = max(1, Int64((DispatchTime.now().uptimeNanoseconds - start) / 1_000_000))
        let engineLabel = (pendingReason?.isEmpty == false)
            ? "Pending AI Judgment (\(pendingReason!))"
            : "On-Device Scatterfocus Heuristic"
        return ClassificationOutcome(
            bucket: primaryBucket,
            confidence: confidence,
            ritualScore: ritualScore,
            rewardScore: rewardScore,
            ideaScore: ideaScore,
            gratitudeScore: gratitudeScore,
            assignedBuckets: assignedBuckets,
            bucketSpans: spans,
            matchedSignals: matchedSignals,
            reasoningSummary: reasoning,
            engine: engineLabel,
            modelVersion: "heuristic-fallback",
            suggestedTags: tags,
            latencyMs: elapsedMs
        )
    }

    private func evaluateBucket(
        _ bucket: BucketType,
        rawText: String,
        rules: [SignalRule],
        settings: DecisionPromptSettings
    ) -> (raw: Float, hits: [String], spans: [BucketWordSpan]) {
        var score: Float = 0.0
        var hits: [String] = []
        var spans: [BucketWordSpan] = []
        let nsRange = NSRange(rawText.startIndex..<rawText.endIndex, in: rawText)

        for rule in rules {
            if let match = rule.pattern.firstMatch(in: rawText, range: nsRange),
               let swiftRange = Range(match.range, in: rawText)
            {
                score += rule.weight
                let phrase = String(rawText[swiftRange])
                hits.append("\(rule.label): '\(phrase)'")
                let start = rawText.distance(from: rawText.startIndex, to: swiftRange.lowerBound)
                let end = rawText.distance(from: rawText.startIndex, to: swiftRange.upperBound)
                spans.append(BucketWordSpan(bucket: bucket, phrase: phrase, startIndex: start, endIndex: end, reason: rule.label))
            }
        }

        for term in DecisionPromptConfig.customTerms(for: bucket, settings: settings) {
            if let range = rawText.range(of: term, options: .caseInsensitive) {
                score += 0.25
                let phrase = String(rawText[range])
                hits.append("custom criterion: '\(phrase)'")
                let start = rawText.distance(from: rawText.startIndex, to: range.lowerBound)
                let end = rawText.distance(from: rawText.startIndex, to: range.upperBound)
                spans.append(BucketWordSpan(bucket: bucket, phrase: phrase, startIndex: start, endIndex: end, reason: "Matches user definition"))
            }
        }
        return (score, hits, spans)
    }
}

public final class GeminiFreeTierClassifier: Sendable {
    private let fallback: OnDeviceHeuristicClassifier

    public init(fallback: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier()) {
        self.fallback = fallback
    }

    private struct GeminiRequest: Encodable {
        struct Content: Encodable {
            struct Part: Encodable { let text: String }
            let parts: [Part]
        }
        struct GenerationConfig: Encodable {
            let temperature: Double
            let responseMimeType: String
        }
        let contents: [Content]
        let generationConfig: GenerationConfig
    }

    private struct OpenAiChatRequest: Encodable {
        struct Message: Encodable {
            let role: String
            let content: String
        }
        let model: String
        let messages: [Message]
        let temperature: Double
    }

    private struct SpanDTO: Decodable {
        let bucket: String?
        let phrase: String?
        let reason: String?
    }

    private struct ClassificationDTO: Decodable {
        let bucket: String?
        let buckets: [String]?
        let spans: [SpanDTO]?
        let confidence: Float?
        let ritualScore: Float?
        let rewardScore: Float?
        let ideaScore: Float?
        let gratitudeScore: Float?
        let matchedSignals: [String]?
        let reasoningSummary: String?
        let crossReferencedEntryIds: [String]?
        let crossReferenceSummary: String?
        let tags: [String]?
    }

    private struct SynthesisDTO: Decodable {
        let headline: String?
        let keyThemes: [String]?
        let timePatternInsight: String?
        let suggestedActions: [String]?
    }

    public func verifyAndFetchModels(apiKey: String, preferredModel: String = "") async -> AiKeyVerificationResult {
        let cleanKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanKey.isEmpty else {
            return AiKeyVerificationResult(
                verified: false,
                provider: .unknown,
                selectedModel: "",
                availableModels: [],
                statusMessage: "Not detected (paste Groq, Gemini, OpenAI, or OpenRouter AI key)"
            )
        }

        let detected = MacAiProvider.detect(apiKey: cleanKey)
        let candidates: [MacAiProvider] = detected == .unknown ? [.groq, .gemini, .openai, .openrouter] : [detected]
        var lastError = ""

        for provider in candidates {
            do {
                let models = try await fetchModels(apiKey: cleanKey, provider: provider)
                let chosen: String = {
                    let trimmed = preferredModel.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty, models.isEmpty || models.contains(trimmed) { return trimmed }
                    return defaultModel(for: provider, models: models)
                }()
                let testOut = try await completeJson(
                    apiKey: cleanKey,
                    provider: provider,
                    model: chosen,
                    systemPrompt: "Return valid JSON only.",
                    userPrompt: #"Respond with {"ok":true}"#
                )
                guard testOut.contains("{") else {
                    lastError = "Unexpected non-JSON AI output"
                    continue
                }
                return AiKeyVerificationResult(
                    verified: true,
                    provider: provider,
                    selectedModel: chosen,
                    availableModels: models,
                    statusMessage: "Verified \(provider.displayName) · \(chosen) (\(models.count) models)"
                )
            } catch {
                lastError = error.localizedDescription
            }
        }

        return AiKeyVerificationResult(
            verified: false,
            provider: .unknown,
            selectedModel: "",
            availableModels: [],
            statusMessage: lastError.isEmpty ? "Not detected" : "Not detected (\(lastError))"
        )
    }

    public func classify(
        rawText: String,
        existingEntries: [CaptureEntry] = [],
        rituals: [DailyRitual] = [],
        rewards: [MilestoneReward] = [],
        targetEntryId: String? = nil,
        targetTimestampMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        apiKey: String,
        provider: MacAiProvider = .unknown,
        model: String,
        promptSettings: DecisionPromptSettings = DecisionPromptSettings()
    ) async -> ClassificationOutcome {
        let cleanKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanKey.isEmpty else {
            return fallback.classify(rawText, promptSettings: promptSettings, pendingReason: "No AI Key Configured")
        }

        let resolvedProvider = provider == .unknown ? MacAiProvider.detect(apiKey: cleanKey) : provider
        let resolvedModel = model.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? defaultModel(for: resolvedProvider, models: [])
            : model

        let candidates = buildCrossReferenceCandidates(
            rawText: rawText,
            targetEntryId: targetEntryId,
            targetTimestampMs: targetTimestampMs,
            allEntries: existingEntries
        )
        let candidateIds = Set(candidates.map(\.id))
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm"

        let notesBlock = candidates.isEmpty ? "(none yet)" : candidates.map { e in
            let dt = df.string(from: Date(timeIntervalSince1970: Double(e.createdAtEpochMs) / 1000.0))
            return "- id=\"\(e.id)\" | \(dt) | bucket=\(e.bucket.rawValue) | text=\"\(e.rawText.prefix(180))\""
        }.joined(separator: "\n")

        let ritualsBlock = rituals.prefix(12).map { "- ritual=\"\($0.title.prefix(90))\" (streak=\($0.currentStreak))" }.joined(separator: "\n")
        let rewardsBlock = rewards.prefix(12).map { "- reward=\"\($0.title.prefix(80))\" milestone=\"\($0.milestoneTitle.prefix(80))\" (\($0.completedSteps)/\($0.targetSteps))" }.joined(separator: "\n")

        let start = DispatchTime.now().uptimeNanoseconds
        let systemPrompt = DecisionPromptConfig.buildSystemPrompt(settings: promptSettings)

        let userPrompt = """
        Target Thought:
        "\(rawText.replacingOccurrences(of: "\"", with: "'"))"

        Timeline Notes:
        \(notesBlock)

        Daily Rituals:
        \(ritualsBlock.isEmpty ? "(none)" : ritualsBlock)

        Milestone Rewards:
        \(rewardsBlock.isEmpty ? "(none)" : rewardsBlock)
        """

        do {
            let jsonText = try await completeJson(
                apiKey: cleanKey,
                provider: resolvedProvider,
                model: resolvedModel,
                systemPrompt: systemPrompt,
                userPrompt: userPrompt
            )
            guard let innerData = jsonText.data(using: .utf8) else {
                return fallback.classify(rawText, promptSettings: promptSettings, pendingReason: "Invalid JSON")
            }
            let dto = try JSONDecoder().decode(ClassificationDTO.self, from: innerData)
            let primary = parseBucket(dto.bucket) ?? .others
            let parsedAssigned = (dto.buckets ?? [])
                .compactMap(parseBucket)
                .reduce(into: [BucketType]()) { acc, b in if !acc.contains(b) { acc.append(b) } }
            let assigned = parsedAssigned.isEmpty ? [primary] : (parsedAssigned.contains(primary) ? parsedAssigned : [primary] + parsedAssigned)

            let resolvedSpans: [BucketWordSpan] = (dto.spans ?? []).compactMap { spanDto in
                guard let phrase = spanDto.phrase?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !phrase.isEmpty,
                      let bucket = parseBucket(spanDto.bucket)
                else { return nil }
                guard let r = rawText.range(of: phrase, options: .caseInsensitive) else { return nil }
                let sIdx = rawText.distance(from: rawText.startIndex, to: r.lowerBound)
                let eIdx = rawText.distance(from: rawText.startIndex, to: r.upperBound)
                return BucketWordSpan(
                    bucket: bucket,
                    phrase: String(rawText[r]),
                    startIndex: sIdx,
                    endIndex: eIdx,
                    reason: spanDto.reason ?? ""
                )
            }

            let elapsedMs = max(1, Int64((DispatchTime.now().uptimeNanoseconds - start) / 1_000_000))
            let validRefs = (dto.crossReferencedEntryIds ?? []).filter { candidateIds.contains($0) }

            return ClassificationOutcome(
                bucket: primary,
                confidence: min(0.99, max(0.1, dto.confidence ?? 0.85)),
                ritualScore: min(1, max(0, dto.ritualScore ?? 0)),
                rewardScore: min(1, max(0, dto.rewardScore ?? 0)),
                ideaScore: min(1, max(0, dto.ideaScore ?? 0)),
                gratitudeScore: min(1, max(0, dto.gratitudeScore ?? 0)),
                assignedBuckets: assigned,
                bucketSpans: resolvedSpans,
                matchedSignals: (dto.matchedSignals?.isEmpty == false) ? dto.matchedSignals! : ["semantic cross-reference judgment"],
                reasoningSummary: (dto.reasoningSummary?.isEmpty == false)
                    ? dto.reasoningSummary!
                    : "Classified by \(resolvedModel) with timeline cross-referencing.",
                engine: "\(resolvedProvider.displayName) Cross-Ref AI",
                modelVersion: resolvedModel,
                suggestedTags: Array((dto.tags ?? []).map { $0.lowercased() }.prefix(3)),
                latencyMs: elapsedMs,
                crossReferencedEntryIds: validRefs,
                crossReferenceSummary: (dto.crossReferenceSummary?.isEmpty == false)
                    ? dto.crossReferenceSummary
                    : (validRefs.isEmpty ? nil : "Cross-referenced \(validRefs.count) neighboring note(s).")
            )
        } catch {
            return fallback.classify(rawText, promptSettings: promptSettings, pendingReason: error.localizedDescription)
        }
    }

    private func parseBucket(_ raw: String?) -> BucketType? {
        guard let normalized = raw?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
              !normalized.isEmpty
        else { return nil }
        return BucketType(rawValue: normalized)
    }

    public func synthesize(
        entries: [CaptureEntry],
        rituals: [DailyRitual],
        rewards: [MilestoneReward],
        apiKey: String,
        provider: MacAiProvider = .unknown,
        model: String
    ) async -> AiSynthesisReport {
        let cleanKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanKey.isEmpty, !entries.isEmpty else {
            return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
        }
        let resolvedProvider = provider == .unknown ? MacAiProvider.detect(apiKey: cleanKey) : provider
        let resolvedModel = model.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? defaultModel(for: resolvedProvider, models: [])
            : model

        let digest = entries.prefix(30).map { entry in
            "- [\(entry.localDate) \(String(format: "%02d", entry.hourOfDay)):00 \(entry.timeBlock.label)] (\(entry.bucket.displayName), \(entry.source.displayName)): \(entry.rawText)"
        }.joined(separator: "\n")

        let sysPrompt = "You analyze personal habits, milestone rewards, and timeline patterns. Return valid JSON only."
        let userPrompt = """
        Analyze these scatterfocus captures, daily rituals (\(rituals.count)), and milestone rewards (\(rewards.count)).
        Return strict JSON with:
        - "headline": crisp 1-sentence synthesis
        - "keyThemes": 2-4 concise theme phrases
        - "timePatternInsight": 1 sentence about when insights occur
        - "suggestedActions": 2-3 concrete next steps

        Entries:
        \(digest)
        """

        do {
            let jsonText = try await completeJson(
                apiKey: cleanKey,
                provider: resolvedProvider,
                model: resolvedModel,
                systemPrompt: sysPrompt,
                userPrompt: userPrompt
            )
            guard let innerData = jsonText.data(using: .utf8) else {
                return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
            }
            let dto = try JSONDecoder().decode(SynthesisDTO.self, from: innerData)
            return AiSynthesisReport(
                generatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
                engine: "\(resolvedProvider.displayName) (\(resolvedModel))",
                headline: dto.headline ?? "Your captures balance steady micro-habits with earned milestone rewards.",
                keyThemes: dto.keyThemes ?? ["Daily grounding", "Earned rest"],
                timePatternInsight: dto.timePatternInsight ?? "Most thoughts surface during transition windows.",
                suggestedActions: dto.suggestedActions ?? ["Reconcile unsynced notes into your paper notebook."]
            )
        } catch {
            return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
        }
    }

    public func localSynthesis(
        entries: [CaptureEntry],
        rituals: [DailyRitual],
        rewards: [MilestoneReward]
    ) -> AiSynthesisReport {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        guard !entries.isEmpty else {
            return AiSynthesisReport(
                generatedAtEpochMs: now,
                engine: "On-Device Summary",
                headline: "No synced thoughts yet. Sync via Google Drive or import media/notes to begin reviewing patterns.",
                keyThemes: ["Ready for review"],
                timePatternInsight: "Timestamps will reveal your peak scatterfocus window once real entries arrive.",
                suggestedActions: ["Connect Google Sync and paste your AI Engine API key in Setup."]
            )
        }

        let ritualCount = entries.filter { $0.bucket == .dailyRitual }.count
        let rewardCount = entries.filter { $0.bucket == .milestoneReward }.count
        var blockCounts: [TimeBlock: Int] = [:]
        for entry in entries { blockCounts[entry.timeBlock, default: 0] += 1 }
        let peakBlock = blockCounts.max(by: { $0.value < $1.value })?.key

        var tagCounts: [String: Int] = [:]
        for entry in entries {
            for t in entry.tags { tagCounts[t, default: 0] += 1 }
        }
        let topTags = tagCounts.sorted(by: { $0.value > $1.value }).prefix(3).map(\.key)
        let readyRewards = rewards.filter { $0.status == .readyToClaim }.count
        let unpromotedRituals = entries.filter { $0.bucket == .dailyRitual && $0.promotedRitualId == nil }.count

        var actions: [String] = []
        if unpromotedRituals > 0 { actions.append("Promote \(unpromotedRituals) Daily Ritual capture(s) into tracked 1% habits.") }
        if readyRewards > 0 { actions.append("Claim \(readyRewards) unlocked Milestone Reward(s).") }
        if entries.count > 0 && actions.isEmpty { actions.append("Run tonight's End-of-Day Ritual check-in.") }
        if actions.isEmpty { actions.append("Capture your next scattered thought to start tracking.") }

        let peakInsight = peakBlock.map {
            "Peak capture activity lands in \($0.label) (\($0.hoursLabel)), with \(ritualCount) Daily Ritual and \(rewardCount) Milestone Reward thoughts."
        } ?? "\(ritualCount) Daily Ritual and \(rewardCount) Milestone Reward captures logged."

        return AiSynthesisReport(
            generatedAtEpochMs: now,
            engine: "On-Device Synthesis",
            headline: "Across \(entries.count) captures, your mind leans \(ritualCount >= rewardCount ? "toward 1% rituals" : "toward milestone rewards") (\(ritualCount) rituals, \(rewardCount) rewards).",
            keyThemes: topTags.isEmpty ? ["rituals", "clarity", "rewards"] : topTags,
            timePatternInsight: peakInsight,
            suggestedActions: actions
        )
    }

    private func fetchModels(apiKey: String, provider: MacAiProvider) async throws -> [String] {
        guard let url = URL(string: "\(provider.baseUrl)/models") else {
            throw URLError(.badURL)
        }
        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.timeoutInterval = 12
        if provider == .gemini {
            req.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
        } else {
            req.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
        }
        let (data, response) = try await URLSession.shared.data(for: req)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            throw NSError(domain: "ScatterMacAI", code: code, userInfo: [NSLocalizedDescriptionKey: "HTTP \(code)"])
        }
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [] }
        var ids: [String] = []
        if provider == .gemini {
            for item in (root["models"] as? [[String: Any]] ?? []) {
                if let name = item["name"] as? String {
                    let clean = name.replacingOccurrences(of: "models/", with: "")
                    let methods = item["supportedGenerationMethods"] as? [String] ?? []
                    if methods.isEmpty || methods.contains("generateContent") {
                        ids.append(clean)
                    }
                }
            }
        } else {
            for item in (root["data"] as? [[String: Any]] ?? []) {
                if let id = item["id"] as? String { ids.append(id) }
            }
        }
        return Array(Set(ids.filter { id in
            let l = id.lowercased()
            return !l.contains("whisper") && !l.contains("transcribe") && !l.contains("tts") && !l.contains("embedding") && !l.contains("guard")
        })).sorted()
    }

    private func completeJson(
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
            req.timeoutInterval = 18
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
            req.httpBody = try JSONEncoder().encode(
                GeminiRequest(
                    contents: [.init(parts: [.init(text: "\(systemPrompt)\n\n\(userPrompt)")])],
                    generationConfig: .init(temperature: 0.1, responseMimeType: "application/json")
                )
            )
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                throw NSError(domain: "ScatterMacAI", code: code, userInfo: [NSLocalizedDescriptionKey: "Gemini HTTP \(code)"])
            }
            guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let cands = root["candidates"] as? [[String: Any]],
                  let content = cands.first?["content"] as? [String: Any],
                  let parts = content["parts"] as? [[String: Any]]
            else {
                throw NSError(domain: "ScatterMacAI", code: -1, userInfo: [NSLocalizedDescriptionKey: "Empty response"])
            }
            let text = parts.compactMap { $0["text"] as? String }.joined()
            return extractJsonObject(text)
        } else {
            guard let url = URL(string: "\(provider.baseUrl)/chat/completions") else {
                throw URLError(.badURL)
            }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 18
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
            req.httpBody = try JSONEncoder().encode(
                OpenAiChatRequest(
                    model: model,
                    messages: [.init(role: "system", content: systemPrompt), .init(role: "user", content: userPrompt)],
                    temperature: 0.1
                )
            )
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                throw NSError(domain: "ScatterMacAI", code: code, userInfo: [NSLocalizedDescriptionKey: "\(provider.displayName) HTTP \(code)"])
            }
            guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let choices = root["choices"] as? [[String: Any]],
                  let msg = choices.first?["message"] as? [String: Any],
                  let content = msg["content"] as? String
            else {
                throw NSError(domain: "ScatterMacAI", code: -1, userInfo: [NSLocalizedDescriptionKey: "Empty response"])
            }
            return extractJsonObject(content)
        }
    }

    private func defaultModel(for provider: MacAiProvider, models: [String]) -> String {
        let preferred: [String] = switch provider {
        case .groq: ["openai/gpt-oss-120b", "llama-3.3-70b-versatile"]
        case .gemini: ["gemini-3.5-flash", "gemini-2.5-flash", "gemini-2.0-flash"]
        case .openai: ["gpt-4.1-mini", "gpt-4o-mini"]
        case .openrouter: ["google/gemini-2.5-flash", "openai/gpt-4o-mini"]
        case .unknown: []
        }
        return preferred.first(where: { p in models.contains(p) }) ?? models.first ?? preferred.first ?? "gemini-2.5-flash"
    }

    private func buildCrossReferenceCandidates(
        rawText: String,
        targetEntryId: String?,
        targetTimestampMs: Int64,
        allEntries: [CaptureEntry]
    ) -> [CaptureEntry] {
        let others = allEntries.filter { $0.id != targetEntryId }
        let sorted = others.sorted { $0.createdAtEpochMs < $1.createdAtEpochMs }
        let prev = Array(sorted.filter { $0.createdAtEpochMs <= targetTimestampMs }.suffix(5))
        let fwd = Array(sorted.filter { $0.createdAtEpochMs > targetTimestampMs }.prefix(4))
        let tokens = Set(rawText.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init).filter { $0.count >= 3 })
        let related = others.filter { e in
            let et = Set(e.rawText.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init))
            return !tokens.isDisjoint(with: et)
        }.prefix(5)
        var seen = Set<String>()
        var combined: [CaptureEntry] = []
        for e in (prev + fwd + related) where seen.insert(e.id).inserted {
            combined.append(e)
            if combined.count >= 14 { break }
        }
        return combined.sorted { $0.createdAtEpochMs < $1.createdAtEpochMs }
    }

    private func extractJsonObject(_ raw: String) -> String {
        let trimmed = raw
            .replacingOccurrences(of: "```json", with: "")
            .replacingOccurrences(of: "```", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if let start = trimmed.firstIndex(of: "{"), let end = trimmed.lastIndex(of: "}"), start < end {
            return String(trimmed[start...end])
        }
        return trimmed
    }
}
