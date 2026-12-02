import Foundation

public enum ThemePreference: String, Codable, CaseIterable, Sendable {
    case system = "SYSTEM"
    case light = "LIGHT"
    case dark = "DARK"

    public var label: String {
        switch self {
        case .system: "System"
        case .light: "Light"
        case .dark: "Dark"
        }
    }
}

public enum BucketType: String, Codable, CaseIterable, Sendable {
    case dailyRitual = "DAILY_RITUAL"
    case milestoneReward = "MILESTONE_REWARD"

    public var displayName: String {
        switch self {
        case .dailyRitual: "Daily Ritual"
        case .milestoneReward: "Milestone Reward"
        }
    }
}

public enum CaptureSource: String, Codable, CaseIterable, Sendable {
    case voiceWake = "VOICE_WAKE"
    case earbud = "EARBUD"
    case floatingBubble = "FLOATING_BUBBLE"
    case assistantSwipe = "ASSISTANT_SWIPE"
    case gestureLeft = "GESTURE_LEFT"
    case gestureRight = "GESTURE_RIGHT"
    case quickTile = "QUICK_TILE"
    case manual = "MANUAL"
    case photoOcr = "PHOTO_OCR"
    case videoNote = "VIDEO_NOTE"
    case externalImport = "EXTERNAL_IMPORT"
    case macDesktop = "MAC_DESKTOP"

    public var displayName: String {
        switch self {
        case .voiceWake: "Voice Wake"
        case .earbud: "Earbuds"
        case .floatingBubble: "Floating Bubble"
        case .assistantSwipe: "Assistant Swipe"
        case .gestureLeft: "Bottom-Left Pull"
        case .gestureRight: "Bottom-Right Pull"
        case .quickTile: "Quick Tile"
        case .manual: "Notepad"
        case .photoOcr: "Photo Import"
        case .videoNote: "Video Import"
        case .externalImport: "Text Import"
        case .macDesktop: "macOS App"
        }
    }

    public var isVoice: Bool {
        self == .voiceWake || self == .earbud || self == .floatingBubble || self == .assistantSwipe || self == .videoNote
    }
}

public enum TimeBlock: String, Codable, CaseIterable, Sendable {
    case dawn = "DAWN"
    case morning = "MORNING"
    case midday = "MIDDAY"
    case afternoon = "AFTERNOON"
    case evening = "EVENING"
    case lateNight = "LATE_NIGHT"

    public var label: String {
        switch self {
        case .dawn: "Dawn"
        case .morning: "Morning"
        case .midday: "Midday"
        case .afternoon: "Afternoon"
        case .evening: "Evening"
        case .lateNight: "Late Night"
        }
    }

    public var hoursLabel: String {
        switch self {
        case .dawn: "04:00 - 06:59"
        case .morning: "07:00 - 11:59"
        case .midday: "12:00 - 13:59"
        case .afternoon: "14:00 - 17:59"
        case .evening: "18:00 - 21:59"
        case .lateNight: "22:00 - 03:59"
        }
    }

    public static func from(hour: Int) -> TimeBlock {
        switch hour {
        case 4...6: .dawn
        case 7...11: .morning
        case 12...13: .midday
        case 14...17: .afternoon
        case 18...21: .evening
        default: .lateNight
        }
    }
}

public enum RitualCheckStatus: String, Codable, CaseIterable, Sendable {
    case followed = "FOLLOWED"
    case partial = "PARTIAL"
    case missed = "MISSED"

    public var label: String {
        switch self {
        case .followed: "Followed"
        case .partial: "Partial"
        case .missed: "Missed"
        }
    }
}

public enum RewardStatus: String, Codable, CaseIterable, Sendable {
    case locked = "LOCKED"
    case readyToClaim = "READY_TO_CLAIM"
    case claimed = "CLAIMED"

    public var label: String {
        switch self {
        case .locked: "In Progress"
        case .readyToClaim: "Unlocked"
        case .claimed: "Claimed"
        }
    }
}

public enum NotebookExportFormat: String, CaseIterable, Sendable {
    case plainTextDigest = "Notebook Digest (.txt)"
    case structuredMarkdown = "Structured Markdown (.md)"
    case fullJson = "Full AI Analysis (.json)"

    public var fileExtension: String {
        switch self {
        case .plainTextDigest: "txt"
        case .structuredMarkdown: "md"
        case .fullJson: "json"
        }
    }
}

public struct ClassificationTrace: Codable, Identifiable, Equatable, Sendable {
    public var id: String
    public var entryId: String
    public var engine: String
    public var modelVersion: String
    public var initialBucket: BucketType
    public var finalBucket: BucketType
    public var confidence: Float
    public var ritualScore: Float
    public var rewardScore: Float
    public var matchedSignals: [String]
    public var reasoningSummary: String
    public var latencyMs: Int64
    public var classifiedAtEpochMs: Int64
    public var wasManuallyOverridden: Bool
    public var overrideReason: String?
    public var overriddenAtEpochMs: Int64?
    public var mentionedDateCue: String?
    public var dateResolutionSummary: String?
    public var placementSummary: String?
    public var crossReferencedEntryIds: [String]
    public var crossReferenceSummary: String?

    enum CodingKeys: String, CodingKey {
        case id, entryId, engine, modelVersion, initialBucket, finalBucket, confidence
        case ritualScore, rewardScore, matchedSignals, reasoningSummary, latencyMs
        case classifiedAtEpochMs, wasManuallyOverridden, overrideReason, overriddenAtEpochMs
        case mentionedDateCue, dateResolutionSummary, placementSummary
        case crossReferencedEntryIds, crossReferenceSummary
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        entryId = try c.decode(String.self, forKey: .entryId)
        engine = try c.decode(String.self, forKey: .engine)
        modelVersion = try c.decode(String.self, forKey: .modelVersion)
        initialBucket = try c.decode(BucketType.self, forKey: .initialBucket)
        finalBucket = try c.decode(BucketType.self, forKey: .finalBucket)
        confidence = try c.decode(Float.self, forKey: .confidence)
        ritualScore = try c.decode(Float.self, forKey: .ritualScore)
        rewardScore = try c.decode(Float.self, forKey: .rewardScore)
        matchedSignals = try c.decodeIfPresent([String].self, forKey: .matchedSignals) ?? []
        reasoningSummary = try c.decode(String.self, forKey: .reasoningSummary)
        latencyMs = try c.decode(Int64.self, forKey: .latencyMs)
        classifiedAtEpochMs = try c.decode(Int64.self, forKey: .classifiedAtEpochMs)
        wasManuallyOverridden = try c.decodeIfPresent(Bool.self, forKey: .wasManuallyOverridden) ?? false
        overrideReason = try c.decodeIfPresent(String.self, forKey: .overrideReason)
        overriddenAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .overriddenAtEpochMs)
        mentionedDateCue = try c.decodeIfPresent(String.self, forKey: .mentionedDateCue)
        dateResolutionSummary = try c.decodeIfPresent(String.self, forKey: .dateResolutionSummary)
        placementSummary = try c.decodeIfPresent(String.self, forKey: .placementSummary)
        crossReferencedEntryIds = try c.decodeIfPresent([String].self, forKey: .crossReferencedEntryIds) ?? []
        crossReferenceSummary = try c.decodeIfPresent(String.self, forKey: .crossReferenceSummary)
    }

    public init(
        id: String,
        entryId: String,
        engine: String,
        modelVersion: String,
        initialBucket: BucketType,
        finalBucket: BucketType,
        confidence: Float,
        ritualScore: Float,
        rewardScore: Float,
        matchedSignals: [String],
        reasoningSummary: String,
        latencyMs: Int64,
        classifiedAtEpochMs: Int64,
        wasManuallyOverridden: Bool = false,
        overrideReason: String? = nil,
        overriddenAtEpochMs: Int64? = nil,
        mentionedDateCue: String? = nil,
        dateResolutionSummary: String? = nil,
        placementSummary: String? = nil,
        crossReferencedEntryIds: [String] = [],
        crossReferenceSummary: String? = nil
    ) {
        self.id = id
        self.entryId = entryId
        self.engine = engine
        self.modelVersion = modelVersion
        self.initialBucket = initialBucket
        self.finalBucket = finalBucket
        self.confidence = confidence
        self.ritualScore = ritualScore
        self.rewardScore = rewardScore
        self.matchedSignals = matchedSignals
        self.reasoningSummary = reasoningSummary
        self.latencyMs = latencyMs
        self.classifiedAtEpochMs = classifiedAtEpochMs
        self.wasManuallyOverridden = wasManuallyOverridden
        self.overrideReason = overrideReason
        self.overriddenAtEpochMs = overriddenAtEpochMs
        self.mentionedDateCue = mentionedDateCue
        self.dateResolutionSummary = dateResolutionSummary
        self.placementSummary = placementSummary
        self.crossReferencedEntryIds = crossReferencedEntryIds
        self.crossReferenceSummary = crossReferenceSummary
    }
}

public struct CaptureEntry: Codable, Identifiable, Equatable, Sendable {
    public var id: String
    public var rawText: String
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64
    public var localDate: String
    public var hourOfDay: Int
    public var dayOfWeek: Int
    public var timeBlock: TimeBlock
    public var source: CaptureSource
    public var audioDeviceName: String?
    public var bucket: BucketType
    public var tags: [String]
    public var syncedToNotebook: Bool
    public var notebookPageRef: String?
    public var promotedRitualId: String?
    public var promotedRewardId: String?
    public var deviceOrigin: String
    public var mediaSummary: String?
    public var relatedEntryIds: [String]
    public var audioFilePath: String?
    public var transcriptionEngine: String?

    public init(
        id: String,
        rawText: String,
        createdAtEpochMs: Int64,
        updatedAtEpochMs: Int64,
        localDate: String,
        hourOfDay: Int,
        dayOfWeek: Int,
        timeBlock: TimeBlock,
        source: CaptureSource,
        audioDeviceName: String? = nil,
        bucket: BucketType,
        tags: [String] = [],
        syncedToNotebook: Bool = false,
        notebookPageRef: String? = nil,
        promotedRitualId: String? = nil,
        promotedRewardId: String? = nil,
        deviceOrigin: String = "macOS",
        mediaSummary: String? = nil,
        relatedEntryIds: [String] = [],
        audioFilePath: String? = nil,
        transcriptionEngine: String? = nil
    ) {
        self.id = id
        self.rawText = rawText
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs
        self.localDate = localDate
        self.hourOfDay = hourOfDay
        self.dayOfWeek = dayOfWeek
        self.timeBlock = timeBlock
        self.source = source
        self.audioDeviceName = audioDeviceName
        self.bucket = bucket
        self.tags = tags
        self.syncedToNotebook = syncedToNotebook
        self.notebookPageRef = notebookPageRef
        self.promotedRitualId = promotedRitualId
        self.promotedRewardId = promotedRewardId
        self.deviceOrigin = deviceOrigin
        self.mediaSummary = mediaSummary
        self.relatedEntryIds = relatedEntryIds
        self.audioFilePath = audioFilePath
        self.transcriptionEngine = transcriptionEngine
    }
}

public struct CaptureWithTrace: Identifiable, Equatable, Sendable {
    public var id: String { entry.id }
    public var entry: CaptureEntry
    public var trace: ClassificationTrace?

    public init(entry: CaptureEntry, trace: ClassificationTrace?) {
        self.entry = entry
        self.trace = trace
    }
}

public struct DailyRitual: Codable, Identifiable, Equatable, Sendable {
    public var id: String
    public var title: String
    public var cueWindow: String
    public var sourceEntryId: String?
    public var currentStreak: Int
    public var bestStreak: Int
    public var isActive: Bool
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64

    public init(
        id: String,
        title: String,
        cueWindow: String,
        sourceEntryId: String? = nil,
        currentStreak: Int = 0,
        bestStreak: Int = 0,
        isActive: Bool = true,
        createdAtEpochMs: Int64,
        updatedAtEpochMs: Int64? = nil
    ) {
        self.id = id
        self.title = title
        self.cueWindow = cueWindow
        self.sourceEntryId = sourceEntryId
        self.currentStreak = currentStreak
        self.bestStreak = bestStreak
        self.isActive = isActive
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs ?? createdAtEpochMs
    }
}

public struct RitualCheckIn: Codable, Identifiable, Equatable, Sendable {
    public var id: String
    public var ritualId: String
    public var dateIso: String
    public var status: RitualCheckStatus
    public var reflectionNote: String
    public var checkedInAtEpochMs: Int64

    public init(
        id: String,
        ritualId: String,
        dateIso: String,
        status: RitualCheckStatus,
        reflectionNote: String = "",
        checkedInAtEpochMs: Int64
    ) {
        self.id = id
        self.ritualId = ritualId
        self.dateIso = dateIso
        self.status = status
        self.reflectionNote = reflectionNote
        self.checkedInAtEpochMs = checkedInAtEpochMs
    }
}

public struct MilestoneReward: Codable, Identifiable, Equatable, Sendable {
    public var id: String
    public var title: String
    public var milestoneTitle: String
    public var targetSteps: Int
    public var completedSteps: Int
    public var linkedRitualId: String?
    public var status: RewardStatus
    public var sourceEntryId: String?
    public var createdAtEpochMs: Int64
    public var updatedAtEpochMs: Int64
    public var unlockedAtEpochMs: Int64?
    public var claimedAtEpochMs: Int64?

    public var progressFraction: Double {
        targetSteps <= 0 ? 0 : min(1, max(0, Double(completedSteps) / Double(targetSteps)))
    }

    public init(
        id: String,
        title: String,
        milestoneTitle: String,
        targetSteps: Int,
        completedSteps: Int,
        linkedRitualId: String? = nil,
        status: RewardStatus,
        sourceEntryId: String? = nil,
        createdAtEpochMs: Int64,
        updatedAtEpochMs: Int64? = nil,
        unlockedAtEpochMs: Int64? = nil,
        claimedAtEpochMs: Int64? = nil
    ) {
        self.id = id
        self.title = title
        self.milestoneTitle = milestoneTitle
        self.targetSteps = targetSteps
        self.completedSteps = completedSteps
        self.linkedRitualId = linkedRitualId
        self.status = status
        self.sourceEntryId = sourceEntryId
        self.createdAtEpochMs = createdAtEpochMs
        self.updatedAtEpochMs = updatedAtEpochMs ?? createdAtEpochMs
        self.unlockedAtEpochMs = unlockedAtEpochMs
        self.claimedAtEpochMs = claimedAtEpochMs
    }
}

public struct SyncTombstone: Codable, Equatable, Sendable {
    public var id: String
    public var entityType: String
    public var deletedAtEpochMs: Int64

    public init(id: String, entityType: String, deletedAtEpochMs: Int64) {
        self.id = id
        self.entityType = entityType
        self.deletedAtEpochMs = deletedAtEpochMs
    }
}

public struct SyncEnvelope: Codable, Equatable, Sendable {
    public var schemaVersion: Int
    public var syncedAtEpochMs: Int64
    public var originDevice: String
    public var entries: [CaptureEntry]
    public var traces: [ClassificationTrace]
    public var rituals: [DailyRitual]
    public var checkIns: [RitualCheckIn]
    public var rewards: [MilestoneReward]
    public var tombstones: [SyncTombstone]

    public init(
        schemaVersion: Int = 1,
        syncedAtEpochMs: Int64,
        originDevice: String,
        entries: [CaptureEntry] = [],
        traces: [ClassificationTrace] = [],
        rituals: [DailyRitual] = [],
        checkIns: [RitualCheckIn] = [],
        rewards: [MilestoneReward] = [],
        tombstones: [SyncTombstone] = []
    ) {
        self.schemaVersion = schemaVersion
        self.syncedAtEpochMs = syncedAtEpochMs
        self.originDevice = originDevice
        self.entries = entries
        self.traces = traces
        self.rituals = rituals
        self.checkIns = checkIns
        self.rewards = rewards
        self.tombstones = tombstones
    }
}

public struct AiSynthesisReport: Equatable, Sendable {
    public var generatedAtEpochMs: Int64
    public var engine: String
    public var headline: String
    public var keyThemes: [String]
    public var timePatternInsight: String
    public var suggestedActions: [String]

    public init(
        generatedAtEpochMs: Int64,
        engine: String,
        headline: String,
        keyThemes: [String],
        timePatternInsight: String,
        suggestedActions: [String]
    ) {
        self.generatedAtEpochMs = generatedAtEpochMs
        self.engine = engine
        self.headline = headline
        self.keyThemes = keyThemes
        self.timePatternInsight = timePatternInsight
        self.suggestedActions = suggestedActions
    }
}
