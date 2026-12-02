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
    case highValueIdeas = "HIGH_VALUE_IDEAS"
    case gratitude = "GRATITUDE"
    case others = "OTHERS"

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? ""
        self = BucketType(rawValue: raw) ?? .others
    }

    public var displayName: String {
        switch self {
        case .dailyRitual: "Daily Ritual"
        case .milestoneReward: "Milestone Reward"
        case .highValueIdeas: "High-Value Ideas"
        case .gratitude: "Gratitude"
        case .others: "Others"
        }
    }

    public var shortLabel: String {
        switch self {
        case .dailyRitual: "Rituals"
        case .milestoneReward: "Rewards"
        case .highValueIdeas: "Ideas"
        case .gratitude: "Gratitude"
        case .others: "Others"
        }
    }
}

public struct BucketWordSpan: Codable, Identifiable, Equatable, Sendable {
    public var bucket: BucketType
    public var phrase: String
    public var startIndex: Int
    public var endIndex: Int
    public var reason: String

    public var id: String { "\(bucket.rawValue):\(startIndex):\(endIndex):\(phrase)" }

    enum CodingKeys: String, CodingKey {
        case bucket, phrase, startIndex, endIndex, reason
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bucket = try c.decodeIfPresent(BucketType.self, forKey: .bucket) ?? .others
        phrase = try c.decodeIfPresent(String.self, forKey: .phrase) ?? ""
        startIndex = try c.decodeIfPresent(Int.self, forKey: .startIndex) ?? 0
        endIndex = try c.decodeIfPresent(Int.self, forKey: .endIndex) ?? 0
        reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? ""
    }

    public init(bucket: BucketType, phrase: String, startIndex: Int, endIndex: Int, reason: String = "") {
        self.bucket = bucket
        self.phrase = phrase
        self.startIndex = startIndex
        self.endIndex = endIndex
        self.reason = reason
    }
}

public struct DecisionPromptSettings: Codable, Equatable, Sendable {
    public var promptTemplate: String
    public var dailyRitualDefinition: String
    public var milestoneRewardDefinition: String
    public var highValueIdeasDefinition: String
    public var gratitudeDefinition: String
    public var othersDefinition: String

    public init(
        promptTemplate: String = DecisionPromptConfig.defaultPromptTemplate,
        dailyRitualDefinition: String = DecisionPromptConfig.defaultDailyRitualDef,
        milestoneRewardDefinition: String = DecisionPromptConfig.defaultMilestoneRewardDef,
        highValueIdeasDefinition: String = DecisionPromptConfig.defaultHighValueIdeasDef,
        gratitudeDefinition: String = DecisionPromptConfig.defaultGratitudeDef,
        othersDefinition: String = DecisionPromptConfig.defaultOthersDef
    ) {
        self.promptTemplate = promptTemplate
        self.dailyRitualDefinition = dailyRitualDefinition
        self.milestoneRewardDefinition = milestoneRewardDefinition
        self.highValueIdeasDefinition = highValueIdeasDefinition
        self.gratitudeDefinition = gratitudeDefinition
        self.othersDefinition = othersDefinition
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
    case physicalNote = "PHYSICAL_NOTE"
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
        case .physicalNote: "Physical note"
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
    case unclassified = "UNCLASSIFIED"
    case dawn = "DAWN"
    case morning = "MORNING"
    case midday = "MIDDAY"
    case afternoon = "AFTERNOON"
    case evening = "EVENING"
    case lateNight = "LATE_NIGHT"

    public var label: String {
        switch self {
        case .unclassified: "Time Unclassified"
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
        case .unclassified: "Date only"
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
        case 0...3, 22...23: .lateNight
        default: .unclassified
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
    case fullJson = "Native JSON (.json)"
    case jsonLines = "JSON Lines (.jsonl)"
    case csvSpreadsheet = "CSV Spreadsheet (.csv)"
    case structuredMarkdown = "Structured Markdown (.md)"
    case plainTextDigest = "Plain Text Digest (.txt)"

    public var fileExtension: String {
        switch self {
        case .fullJson: "json"
        case .jsonLines: "jsonl"
        case .csvSpreadsheet: "csv"
        case .structuredMarkdown: "md"
        case .plainTextDigest: "txt"
        }
    }
}

public enum ExportDatePreset: String, CaseIterable, Sendable, Identifiable {
    case all = "All"
    case last30Days = "Last 30 Days"
    case last7Days = "Last 7 Days"
    case today = "This Day"
    case previousDay = "Previous Day"
    case customRange = "Custom Range"

    public var id: String { rawValue }
}

public enum AnalyticsTimeScope: String, CaseIterable, Sendable, Identifiable {
    case allTime = "All Time"
    case thirtyDays = "30 Days"
    case sevenDays = "7 Days"
    case today = "Today"

    public var id: String { rawValue }

    public var daysBack: Int? {
        switch self {
        case .allTime: nil
        case .thirtyDays: 30
        case .sevenDays: 7
        case .today: 1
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
    public var ideaScore: Float
    public var gratitudeScore: Float
    public var assignedBuckets: [BucketType]
    public var bucketSpans: [BucketWordSpan]

    enum CodingKeys: String, CodingKey {
        case id, entryId, engine, modelVersion, initialBucket, finalBucket, confidence
        case ritualScore, rewardScore, matchedSignals, reasoningSummary, latencyMs
        case classifiedAtEpochMs, wasManuallyOverridden, overrideReason, overriddenAtEpochMs
        case mentionedDateCue, dateResolutionSummary, placementSummary
        case crossReferencedEntryIds, crossReferenceSummary
        case ideaScore, gratitudeScore, assignedBuckets, bucketSpans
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
        ritualScore = try c.decodeIfPresent(Float.self, forKey: .ritualScore) ?? 0
        rewardScore = try c.decodeIfPresent(Float.self, forKey: .rewardScore) ?? 0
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
        ideaScore = try c.decodeIfPresent(Float.self, forKey: .ideaScore) ?? 0
        gratitudeScore = try c.decodeIfPresent(Float.self, forKey: .gratitudeScore) ?? 0
        let decodedAssigned = try c.decodeIfPresent([BucketType].self, forKey: .assignedBuckets) ?? []
        assignedBuckets = decodedAssigned.isEmpty ? [finalBucket] : decodedAssigned
        bucketSpans = try c.decodeIfPresent([BucketWordSpan].self, forKey: .bucketSpans) ?? []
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
        crossReferenceSummary: String? = nil,
        ideaScore: Float = 0,
        gratitudeScore: Float = 0,
        assignedBuckets: [BucketType]? = nil,
        bucketSpans: [BucketWordSpan] = []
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
        self.ideaScore = ideaScore
        self.gratitudeScore = gratitudeScore
        let resolved = assignedBuckets ?? []
        self.assignedBuckets = resolved.isEmpty ? [finalBucket] : resolved
        self.bucketSpans = bucketSpans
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
    public var rewordPending: Bool
    public var rawUnrewordedText: String?

    enum CodingKeys: String, CodingKey {
        case id, rawText, createdAtEpochMs, updatedAtEpochMs, localDate, hourOfDay, dayOfWeek
        case timeBlock, source, audioDeviceName, bucket, tags, syncedToNotebook, notebookPageRef
        case promotedRitualId, promotedRewardId, deviceOrigin, mediaSummary, relatedEntryIds
        case audioFilePath, transcriptionEngine, rewordPending, rawUnrewordedText
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        rawText = try c.decode(String.self, forKey: .rawText)
        createdAtEpochMs = try c.decode(Int64.self, forKey: .createdAtEpochMs)
        updatedAtEpochMs = try c.decode(Int64.self, forKey: .updatedAtEpochMs)
        localDate = try c.decode(String.self, forKey: .localDate)
        hourOfDay = try c.decode(Int.self, forKey: .hourOfDay)
        dayOfWeek = try c.decode(Int.self, forKey: .dayOfWeek)
        timeBlock = try c.decode(TimeBlock.self, forKey: .timeBlock)
        source = try c.decode(CaptureSource.self, forKey: .source)
        audioDeviceName = try c.decodeIfPresent(String.self, forKey: .audioDeviceName)
        bucket = try c.decode(BucketType.self, forKey: .bucket)
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        syncedToNotebook = try c.decodeIfPresent(Bool.self, forKey: .syncedToNotebook) ?? false
        notebookPageRef = try c.decodeIfPresent(String.self, forKey: .notebookPageRef)
        promotedRitualId = try c.decodeIfPresent(String.self, forKey: .promotedRitualId)
        promotedRewardId = try c.decodeIfPresent(String.self, forKey: .promotedRewardId)
        deviceOrigin = try c.decodeIfPresent(String.self, forKey: .deviceOrigin) ?? "Android"
        mediaSummary = try c.decodeIfPresent(String.self, forKey: .mediaSummary)
        relatedEntryIds = try c.decodeIfPresent([String].self, forKey: .relatedEntryIds) ?? []
        audioFilePath = try c.decodeIfPresent(String.self, forKey: .audioFilePath)
        transcriptionEngine = try c.decodeIfPresent(String.self, forKey: .transcriptionEngine)
        rewordPending = try c.decodeIfPresent(Bool.self, forKey: .rewordPending) ?? false
        rawUnrewordedText = try c.decodeIfPresent(String.self, forKey: .rawUnrewordedText)
    }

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
        transcriptionEngine: String? = nil,
        rewordPending: Bool = false,
        rawUnrewordedText: String? = nil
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
        self.rewordPending = rewordPending
        self.rawUnrewordedText = rawUnrewordedText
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

public struct SyncedUserSettings: Codable, Equatable, Sendable {
    public var updatedAtEpochMs: Int64
    public var themePreference: String
    public var designPreset: String
    public var defaultNotebookPage: String
    public var wakePhrase: String
    public var stopPhrase: String
    public var rewordingEnabled: Bool
    public var rewordingCustomPrompt: String
    public var autoSaveHandsFreeEnabled: Bool
    public var aiDetectedProvider: String
    public var aiSelectedModel: String
    public var aiAvailableModels: [String]
    public var aiVerified: Bool
    public var aiApiKeys: [String]
    public var transcriptionApiKeys: [String]
    public var visionApiKeys: [String]
    public var decisionPromptTemplate: String
    public var dailyRitualDefinition: String
    public var milestoneRewardDefinition: String
    public var highValueIdeasDefinition: String
    public var gratitudeDefinition: String
    public var othersDefinition: String

    public init(
        updatedAtEpochMs: Int64 = 0,
        themePreference: String = "SYSTEM",
        designPreset: String = "MATERIAL_YOU",
        defaultNotebookPage: String = "",
        wakePhrase: String = "hey notepad, hey notebook",
        stopPhrase: String = "stop notepad, stop notebook",
        rewordingEnabled: Bool = true,
        rewordingCustomPrompt: String = "",
        autoSaveHandsFreeEnabled: Bool = true,
        aiDetectedProvider: String = "UNKNOWN",
        aiSelectedModel: String = "",
        aiAvailableModels: [String] = [],
        aiVerified: Bool = false,
        aiApiKeys: [String] = [],
        transcriptionApiKeys: [String] = [],
        visionApiKeys: [String] = [],
        decisionPromptTemplate: String = "",
        dailyRitualDefinition: String = "",
        milestoneRewardDefinition: String = "",
        highValueIdeasDefinition: String = "",
        gratitudeDefinition: String = "",
        othersDefinition: String = ""
    ) {
        self.updatedAtEpochMs = updatedAtEpochMs
        self.themePreference = themePreference
        self.designPreset = designPreset
        self.defaultNotebookPage = defaultNotebookPage
        self.wakePhrase = wakePhrase
        self.stopPhrase = stopPhrase
        self.rewordingEnabled = rewordingEnabled
        self.rewordingCustomPrompt = rewordingCustomPrompt
        self.autoSaveHandsFreeEnabled = autoSaveHandsFreeEnabled
        self.aiDetectedProvider = aiDetectedProvider
        self.aiSelectedModel = aiSelectedModel
        self.aiAvailableModels = aiAvailableModels
        self.aiVerified = aiVerified
        self.aiApiKeys = aiApiKeys
        self.transcriptionApiKeys = transcriptionApiKeys
        self.visionApiKeys = visionApiKeys
        self.decisionPromptTemplate = decisionPromptTemplate
        self.dailyRitualDefinition = dailyRitualDefinition
        self.milestoneRewardDefinition = milestoneRewardDefinition
        self.highValueIdeasDefinition = highValueIdeasDefinition
        self.gratitudeDefinition = gratitudeDefinition
        self.othersDefinition = othersDefinition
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
    public var syncedSettings: SyncedUserSettings?

    enum CodingKeys: String, CodingKey {
        case schemaVersion, syncedAtEpochMs, originDevice, entries, traces, rituals, checkIns, rewards, tombstones, syncedSettings
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schemaVersion = try c.decodeIfPresent(Int.self, forKey: .schemaVersion) ?? 1
        syncedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .syncedAtEpochMs) ?? 0
        originDevice = try c.decodeIfPresent(String.self, forKey: .originDevice) ?? "Android"
        entries = try c.decodeIfPresent([CaptureEntry].self, forKey: .entries) ?? []
        traces = try c.decodeIfPresent([ClassificationTrace].self, forKey: .traces) ?? []
        rituals = try c.decodeIfPresent([DailyRitual].self, forKey: .rituals) ?? []
        checkIns = try c.decodeIfPresent([RitualCheckIn].self, forKey: .checkIns) ?? []
        rewards = try c.decodeIfPresent([MilestoneReward].self, forKey: .rewards) ?? []
        tombstones = try c.decodeIfPresent([SyncTombstone].self, forKey: .tombstones) ?? []
        syncedSettings = try c.decodeIfPresent(SyncedUserSettings.self, forKey: .syncedSettings)
    }

    public init(
        schemaVersion: Int = 2,
        syncedAtEpochMs: Int64,
        originDevice: String,
        entries: [CaptureEntry] = [],
        traces: [ClassificationTrace] = [],
        rituals: [DailyRitual] = [],
        checkIns: [RitualCheckIn] = [],
        rewards: [MilestoneReward] = [],
        tombstones: [SyncTombstone] = [],
        syncedSettings: SyncedUserSettings? = nil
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
        self.syncedSettings = syncedSettings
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
