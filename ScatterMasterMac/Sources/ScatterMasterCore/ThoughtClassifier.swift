import Foundation

public struct ClassificationOutcome: Sendable, Equatable {
    public let bucket: BucketType
    public let confidence: Float
    public let ritualScore: Float
    public let rewardScore: Float
    public let matchedSignals: [String]
    public let reasoningSummary: String
    public let engine: String
    public let modelVersion: String
    public let suggestedTags: [String]
    public let latencyMs: Int64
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
    ]

    public init() {}

    public func classify(_ rawText: String) -> ClassificationOutcome {
        let start = DispatchTime.now().uptimeNanoseconds
        let normalized = rawText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let range = NSRange(normalized.startIndex..<normalized.endIndex, in: normalized)

        var ritualRaw: Float = 0.12
        var rewardRaw: Float = 0.10
        var ritualHits: [String] = []
        var rewardHits: [String] = []

        for rule in ritualRules {
            if let match = rule.pattern.firstMatch(in: normalized, range: range),
               let swiftRange = Range(match.range, in: normalized)
            {
                ritualRaw += rule.weight
                ritualHits.append("\(rule.label): '\(normalized[swiftRange])'")
            }
        }
        for rule in rewardRules {
            if let match = rule.pattern.firstMatch(in: normalized, range: range),
               let swiftRange = Range(match.range, in: normalized)
            {
                rewardRaw += rule.weight
                rewardHits.append("\(rule.label): '\(normalized[swiftRange])'")
            }
        }

        let total = max(0.01, ritualRaw + rewardRaw)
        let ritualScore = min(0.95, max(0.05, ritualRaw / total))
        let rewardScore = min(0.95, max(0.05, rewardRaw / total))
        let bucket: BucketType = rewardRaw > ritualRaw ? .milestoneReward : .dailyRitual
        let margin = abs(ritualScore - rewardScore)
        let confidence = min(0.96, max(0.52, 0.54 + margin * 0.48))

        let matchedSignals: [String]
        let reasoning: String
        switch bucket {
        case .dailyRitual:
            let combined = ritualHits + Array(rewardHits.prefix(1))
            matchedSignals = combined.isEmpty ? ["default action bias: repeatable personal note"] : combined
            if ritualHits.isEmpty {
                reasoning = "Classified as a Daily Ritual as a low-friction everyday habit candidate; adjust to Milestone Reward if meant as a gated treat."
            } else {
                reasoning = "Classified as a Daily Ritual because it expresses a repeatable micro-practice (\(ritualHits.prefix(2).joined(separator: ", ")))."
            }
        case .milestoneReward:
            let combined = rewardHits + Array(ritualHits.prefix(1))
            matchedSignals = combined.isEmpty ? ["reward phrasing bias"] : combined
            if rewardHits.isEmpty {
                reasoning = "Classified as a Milestone Reward based on reward-oriented phrasing."
            } else {
                reasoning = "Classified as a Milestone Reward because it points to an earned treat or milestone-gated outcome (\(rewardHits.prefix(2).joined(separator: ", ")))."
            }
        }

        var tags: [String] = []
        for (keyword, tag) in tagKeywords where normalized.contains(keyword) {
            if !tags.contains(tag) {
                tags.append(tag)
            }
            if tags.count >= 3 { break }
        }

        let elapsedMs = max(1, Int64((DispatchTime.now().uptimeNanoseconds - start) / 1_000_000))
        return ClassificationOutcome(
            bucket: bucket,
            confidence: confidence,
            ritualScore: ritualScore,
            rewardScore: rewardScore,
            matchedSignals: matchedSignals,
            reasoningSummary: reasoning,
            engine: "On-Device Scatterfocus Heuristic",
            modelVersion: "rules-v1.2",
            suggestedTags: tags,
            latencyMs: elapsedMs,
        )
    }
}

public final class GeminiFreeTierClassifier: Sendable {
    private let fallback: OnDeviceHeuristicClassifier

    public init(fallback: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier()) {
        self.fallback = fallback
    }

    private struct GeminiRequest: Encodable {
        struct Content: Encodable {
            struct Part: Encodable {
                let text: String
            }
            let parts: [Part]
        }
        struct GenerationConfig: Encodable {
            let temperature: Double
            let responseMimeType: String
        }
        let contents: [Content]
        let generationConfig: GenerationConfig
    }

    private struct GeminiResponse: Decodable {
        struct Candidate: Decodable {
            struct Content: Decodable {
                struct Part: Decodable {
                    let text: String?
                }
                let parts: [Part]?
            }
            let content: Content?
        }
        let candidates: [Candidate]?
    }

    private struct ClassificationDTO: Decodable {
        let bucket: String?
        let confidence: Float?
        let ritualScore: Float?
        let rewardScore: Float?
        let matchedSignals: [String]?
        let reasoningSummary: String?
        let tags: [String]?
    }

    private struct SynthesisDTO: Decodable {
        let headline: String?
        let keyThemes: [String]?
        let timePatternInsight: String?
        let suggestedActions: [String]?
    }

    public func classify(rawText: String, apiKey: String, model: String) async -> ClassificationOutcome {
        let cleanKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanKey.isEmpty else {
            return fallback.classify(rawText)
        }

        let start = DispatchTime.now().uptimeNanoseconds
        let prompt = """
        You classify personal scatterfocus thoughts into one of two buckets:
        1) DAILY_RITUAL: 1% daily habits, micro-routines, attention boundaries, or daily reflection practices.
        2) MILESTONE_REWARD: treats, purchases, restorative breaks, or celebrations earned after completing a milestone or streak.

        Return strict JSON with keys:
        - "bucket": "DAILY_RITUAL" or "MILESTONE_REWARD"
        - "confidence": number 0.0..1.0
        - "ritualScore": number 0.0..1.0
        - "rewardScore": number 0.0..1.0
        - "matchedSignals": array of 2-4 short exact phrases or cues from the thought explaining why
        - "reasoningSummary": 1-2 clear sentences explaining the classification trace without jargon
        - "tags": up to 3 short lowercase topic tags

        Thought: "\(rawText.replacingOccurrences(of: "\"", with: "'"))"
        """

        guard let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models/\(model.replacingOccurrences(of: "models/", with: "")):generateContent") else {
            return fallback.classify(rawText)
        }

        do {
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 15
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue(cleanKey, forHTTPHeaderField: "x-goog-api-key")
            let body = GeminiRequest(
                contents: [.init(parts: [.init(text: prompt)])],
                generationConfig: .init(temperature: 0.15, responseMimeType: "application/json")
            )
            req.httpBody = try JSONEncoder().encode(body)

            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                return fallback.classify(rawText)
            }
            let decoded = try JSONDecoder().decode(GeminiResponse.self, from: data)
            guard let jsonText = decoded.candidates?.first?.content?.parts?.first?.text,
                  let innerData = jsonText.data(using: .utf8)
            else {
                return fallback.classify(rawText)
            }
            let dto = try JSONDecoder().decode(ClassificationDTO.self, from: innerData)
            let bucket: BucketType = (dto.bucket ?? "").uppercased() == "MILESTONE_REWARD" ? .milestoneReward : .dailyRitual
            let elapsedMs = max(1, Int64((DispatchTime.now().uptimeNanoseconds - start) / 1_000_000))

            return ClassificationOutcome(
                bucket: bucket,
                confidence: min(0.99, max(0.05, dto.confidence ?? 0.85)),
                ritualScore: min(1, max(0, dto.ritualScore ?? 0.8)),
                rewardScore: min(1, max(0, dto.rewardScore ?? 0.2)),
                matchedSignals: (dto.matchedSignals?.isEmpty == false) ? dto.matchedSignals! : ["gemini semantic intent"],
                reasoningSummary: (dto.reasoningSummary?.isEmpty == false) ? dto.reasoningSummary! : "Classified by \(model) based on semantic habit vs. reward intent.",
                engine: "Gemini 3 Cloud",
                modelVersion: model,
                suggestedTags: Array((dto.tags ?? []).map { $0.lowercased() }.prefix(3)),
                latencyMs: elapsedMs
            )
        } catch {
            return fallback.classify(rawText)
        }
    }

    public func synthesize(
        entries: [CaptureEntry],
        rituals: [DailyRitual],
        rewards: [MilestoneReward],
        apiKey: String,
        model: String
    ) async -> AiSynthesisReport {
        let cleanKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanKey.isEmpty, !entries.isEmpty,
              let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models/\(model.replacingOccurrences(of: "models/", with: "")):generateContent")
        else {
            return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
        }

        let digest = entries.prefix(25).map { entry in
            "- [\(entry.localDate) \(String(format: "%02d", entry.hourOfDay)):00 \(entry.timeBlock.label)] (\(entry.bucket.displayName), \(entry.source.displayName)): \(entry.rawText)"
        }.joined(separator: "\n")

        let prompt = """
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
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.timeoutInterval = 18
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue(cleanKey, forHTTPHeaderField: "x-goog-api-key")
            req.httpBody = try JSONEncoder().encode(
                GeminiRequest(
                    contents: [.init(parts: [.init(text: prompt)])],
                    generationConfig: .init(temperature: 0.25, responseMimeType: "application/json")
                )
            )
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
            }
            let decoded = try JSONDecoder().decode(GeminiResponse.self, from: data)
            guard let jsonText = decoded.candidates?.first?.content?.parts?.first?.text,
                  let innerData = jsonText.data(using: .utf8)
            else {
                return localSynthesis(entries: entries, rituals: rituals, rewards: rewards)
            }
            let dto = try JSONDecoder().decode(SynthesisDTO.self, from: innerData)
            return AiSynthesisReport(
                generatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
                engine: "Gemini 3 Cloud (\(model))",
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
                engine: "On-Device Synthesis",
                headline: "Capture or import a thought to begin surfacing themes and rhythms.",
                keyThemes: ["Fresh slate"],
                timePatternInsight: "Timestamps will reveal your peak scatterfocus window once notes arrive.",
                suggestedActions: ["Drop a notebook photo, paste an AI note, or jot a quick thought."]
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
        let unsynced = entries.filter { !$0.syncedToNotebook }.count
        let readyRewards = rewards.filter { $0.status == .readyToClaim }.count
        let unpromotedRituals = entries.filter { $0.bucket == .dailyRitual && $0.promotedRitualId == nil }.count

        var actions: [String] = []
        if unpromotedRituals > 0 { actions.append("Promote \(unpromotedRituals) Daily Ritual capture(s) into tracked 1% habits.") }
        if readyRewards > 0 { actions.append("Claim \(readyRewards) unlocked Milestone Reward(s).") }
        if unsynced > 0 { actions.append("Transcribe \(unsynced) unsynced note(s) via Physical Notebook Bridge.") }
        if actions.isEmpty { actions.append("Run tonight's End-of-Day Ritual check-in.") }

        let peakInsight = peakBlock.map {
            "Peak capture activity lands in \($0.label) (\($0.hoursLabel)), with \(ritualCount) Daily Ritual and \(rewardCount) Milestone Reward thoughts."
        } ?? "\(ritualCount) Daily Ritual and \(rewardCount) Milestone Reward captures logged."

        return AiSynthesisReport(
            generatedAtEpochMs: now,
            engine: "On-Device Synthesis",
            headline: "Across \(entries.count) captures, your mind leans \(ritualCount >= rewardCount ? "toward 1% rituals" : "toward milestone rewards") (\(ritualCount) rituals, \(rewardCount) rewards).",
            keyThemes: topTags.isEmpty ? ["walks", "habit cues", "rewards"] : topTags,
            timePatternInsight: peakInsight,
            suggestedActions: actions
        )
    }
}
