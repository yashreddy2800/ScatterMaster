import Foundation
import Testing
@testable import ScatterMasterCore

@Test func classifierDistinguishesRitualsAndRewardsWithSignals() {
    let classifier = OnDeviceHeuristicClassifier()
    let ritual = classifier.classify("Every morning take a 10-minute walk without phone")
    let reward = classifier.classify("Reward myself with espresso after finishing the sprint")

    #expect(ritual.bucket == .dailyRitual)
    #expect(!ritual.matchedSignals.isEmpty)
    #expect(reward.bucket == .milestoneReward)
    #expect(reward.rewardScore > reward.ritualScore)
}

@Test func dateResolverAnchorsExplicitAndRelativeDatesAndLinksRelatedThoughts() {
    let anchorNow: Int64 = 1_796_205_600_000 // 2026-12-02 UTC
    let existing = [
        CaptureEntry(
            id: "e-1",
            rawText: "Every morning take a 10-minute walk before email",
            createdAtEpochMs: anchorNow - 86_400_000,
            updatedAtEpochMs: anchorNow - 86_400_000,
            localDate: "2026-12-01",
            hourOfDay: 8,
            dayOfWeek: 2,
            timeBlock: .morning,
            source: .voiceWake,
            bucket: .dailyRitual,
            deviceOrigin: "Android"
        )
    ]

    let result = DateAndPlacementResolver.resolve(
        rawText: "Nov 28 morning: noticed two design breakthroughs during the 10-minute walk",
        existingEntries: existing,
        rituals: [],
        rewards: [],
        nowEpochMs: anchorNow,
        timeZone: TimeZone(secondsFromGMT: 0)!
    )

    #expect(result.resolvedLocalDate == "2026-11-28")
    #expect(result.resolvedHour == 8)
    #expect(result.relatedEntryIds.contains("e-1"))
}

@Test func syncEngineMergesLastWriteWinsAndHonorsTombstones() throws {
    let androidEntry = CaptureEntry(
        id: "1",
        rawText: "Draft on Android",
        createdAtEpochMs: 1000,
        updatedAtEpochMs: 1000,
        localDate: "2026-12-02",
        hourOfDay: 8,
        dayOfWeek: 3,
        timeBlock: .morning,
        source: .manual,
        bucket: .dailyRitual,
        deviceOrigin: "Android"
    )
    let macUpdated = CaptureEntry(
        id: "1",
        rawText: "Refined on macOS",
        createdAtEpochMs: 1000,
        updatedAtEpochMs: 5000,
        localDate: "2026-12-02",
        hourOfDay: 8,
        dayOfWeek: 3,
        timeBlock: .morning,
        source: .macDesktop,
        bucket: .dailyRitual,
        deviceOrigin: "macOS"
    )
    let deletedEntry = CaptureEntry(
        id: "2",
        rawText: "To delete",
        createdAtEpochMs: 1000,
        updatedAtEpochMs: 2000,
        localDate: "2026-12-02",
        hourOfDay: 9,
        dayOfWeek: 3,
        timeBlock: .morning,
        source: .manual,
        bucket: .dailyRitual
    )

    let local = SyncEnvelope(
        syncedAtEpochMs: 6000,
        originDevice: "macOS",
        entries: [macUpdated, deletedEntry]
    )
    let remote = SyncEnvelope(
        syncedAtEpochMs: 6500,
        originDevice: "Android",
        entries: [androidEntry],
        tombstones: [SyncTombstone(id: "2", entityType: "entry", deletedAtEpochMs: 4000)]
    )

    let merged = ScatterSyncEngine.merge(local: local, remote: remote, deviceName: "macOS")
    #expect(merged.entries.count == 1)
    #expect(merged.entries.first?.rawText == "Refined on macOS")

    let json = try JSONEncoder().encode(merged)
    let decoded = try JSONDecoder().decode(SyncEnvelope.self, from: json)
    #expect(decoded.entries == merged.entries)
}

@Test func classifierSupportsMultiCategoryIdeasGratitudeAndCustomPromptDefinitions() {
    let classifier = OnDeviceHeuristicClassifier()
    var custom = DecisionPromptSettings()
    custom.gratitudeDefinition = "Moments thanking mentor or family for kindness"

    let complex = classifier.classify(
        "Grateful to my mentor for sharing a product feature idea to copy individual notes",
        promptSettings: custom
    )
    #expect(complex.assignedBuckets.contains(.gratitude))
    #expect(complex.assignedBuckets.contains(.highValueIdeas))
    #expect(!complex.bucketSpans.isEmpty)

    let rendered = DecisionPromptConfig.buildSystemPrompt(settings: custom)
    #expect(rendered.contains("Moments thanking mentor or family for kindness"))
    #expect(!rendered.contains(DecisionPromptConfig.placeholderGratitude))
}

@Test func androidV153TraceWithBucketSpansRoundTripsThroughSyncEnvelope() throws {
    let json = """
    {
      "schemaVersion": 1,
      "syncedAtEpochMs": 1796230000000,
      "originDevice": "Android",
      "entries": [
        {
          "id": "e-idea-1",
          "rawText": "Add copy button for notes",
          "createdAtEpochMs": 1796229956679,
          "updatedAtEpochMs": 1796229956679,
          "localDate": "2026-12-02",
          "hourOfDay": 22,
          "dayOfWeek": 3,
          "timeBlock": "LATE_NIGHT",
          "source": "FLOATING_BUBBLE",
          "bucket": "HIGH_VALUE_IDEAS",
          "rewordPending": true,
          "rawUnrewordedText": "add copy btn"
        }
      ],
      "traces": [
        {
          "id": "t-1",
          "entryId": "e-idea-1",
          "engine": "Groq Cross-Ref AI",
          "modelVersion": "openai/gpt-oss-120b",
          "initialBucket": "HIGH_VALUE_IDEAS",
          "finalBucket": "HIGH_VALUE_IDEAS",
          "confidence": 0.96,
          "ritualScore": 0.02,
          "rewardScore": 0.01,
          "ideaScore": 0.94,
          "gratitudeScore": 0.01,
          "assignedBuckets": ["HIGH_VALUE_IDEAS", "GRATITUDE"],
          "bucketSpans": [
            {
              "bucket": "HIGH_VALUE_IDEAS",
              "phrase": "copy button",
              "startIndex": 4,
              "endIndex": 15,
              "reason": "feature suggestion"
            }
          ],
          "matchedSignals": ["feature"],
          "reasoningSummary": "Product idea",
          "latencyMs": 1200,
          "classifiedAtEpochMs": 1796229959056
        }
      ]
    }
    """.data(using: .utf8)!

    let decoded = try JSONDecoder().decode(SyncEnvelope.self, from: json)
    #expect(decoded.entries.first?.bucket == .highValueIdeas)
    #expect(decoded.entries.first?.rewordPending == true)
    #expect(decoded.traces.first?.assignedBuckets == [.highValueIdeas, .gratitude])
    #expect(decoded.traces.first?.bucketSpans.first?.phrase == "copy button")
}

@Test func syncEngineMergesSyncedSettingsAndNativeJsonBundleRoundTrips() throws {
    let older = SyncEnvelope(
        schemaVersion: 2,
        syncedAtEpochMs: 1000,
        originDevice: "Android",
        syncedSettings: SyncedUserSettings(updatedAtEpochMs: 1000, wakePhrase: "hey notepad")
    )
    let newer = SyncEnvelope(
        schemaVersion: 2,
        syncedAtEpochMs: 2000,
        originDevice: "macOS",
        syncedSettings: SyncedUserSettings(updatedAtEpochMs: 2000, wakePhrase: "hey assistant", stopPhrase: "stop assistant")
    )
    let merged = ScatterSyncEngine.merge(local: older, remote: newer, deviceName: "macOS")
    #expect(merged.syncedSettings?.wakePhrase == "hey assistant")
    #expect(merged.syncedSettings?.stopPhrase == "stop assistant")

    let entry = CaptureEntry(
        id: "e-mac-1",
        rawText: "Design clean native macOS chart",
        createdAtEpochMs: 1_796_229_956_679,
        updatedAtEpochMs: 1_796_229_956_679,
        localDate: "2026-12-02",
        hourOfDay: 14,
        dayOfWeek: 3,
        timeBlock: .afternoon,
        source: .macDesktop,
        bucket: .highValueIdeas,
        deviceOrigin: "macOS"
    )
    let jsonText = NotebookBridgeExporter.export(
        format: .fullJson,
        items: [CaptureWithTrace(entry: entry, trace: nil)],
        rituals: [],
        checkIns: [],
        rewards: []
    )
    let imported = try NotebookBridgeExporter.decodeImportEnvelope(from: Data(jsonText.utf8))
    #expect(imported.schemaVersion == 2)
    #expect(imported.entries.first?.id == "e-mac-1")
    #expect(imported.entries.first?.rawText == "Design clean native macOS chart")
}

@Test func exportPresetsCsvJsonLinesAndEngineKeyUnionWorkCleanly() throws {
    #expect(
        ExportDatePreset.allCases.map(\.rawValue) == [
            "All",
            "Last 30 Days",
            "Last 7 Days",
            "This Day",
            "Previous Day",
            "Custom Range",
        ]
    )

    let entryToday = CaptureEntry(
        id: "t-1",
        rawText: "Morning sprint with Spokenly Parakeet",
        createdAtEpochMs: 1_796_280_000_000,
        updatedAtEpochMs: 1_796_280_000_000,
        localDate: "2026-12-03",
        hourOfDay: 9,
        dayOfWeek: 4,
        timeBlock: .morning,
        source: .macDesktop,
        bucket: .highValueIdeas,
        deviceOrigin: "macOS"
    )
    let entryOld = CaptureEntry(
        id: "t-old",
        rawText: "Archive insight from two months ago",
        createdAtEpochMs: 1_790_000_000_000,
        updatedAtEpochMs: 1_790_000_000_000,
        localDate: "2026-09-25",
        hourOfDay: 18,
        dayOfWeek: 5,
        timeBlock: .evening,
        source: .voiceWake,
        bucket: .dailyRitual,
        deviceOrigin: "Android"
    )

    let csv = NotebookBridgeExporter.export(
        format: .csvSpreadsheet,
        items: [CaptureWithTrace(entry: entryToday, trace: nil)],
        rituals: [],
        checkIns: [],
        rewards: []
    )
    #expect(csv.contains("id,created_iso,local_date,hour,time_block,source,audio_device,primary_bucket"))
    #expect(csv.contains("Morning sprint with Spokenly Parakeet"))

    let jsonl = NotebookBridgeExporter.export(
        format: .jsonLines,
        items: [CaptureWithTrace(entry: entryToday, trace: nil), CaptureWithTrace(entry: entryOld, trace: nil)],
        rituals: [],
        checkIns: [],
        rewards: []
    )
    #expect(jsonl.split(separator: "\n").count == 2)

    let analytics = TimeAnalyticsEngine.summarize(items: [
        CaptureWithTrace(entry: entryToday, trace: nil),
        CaptureWithTrace(entry: entryOld, trace: nil),
    ], scope: .allTime)
    #expect(analytics.totalCaptures == 2)
    #expect(analytics.activeDaysCount == 2)

    let android = SyncEnvelope(
        schemaVersion: 2,
        syncedAtEpochMs: 1000,
        originDevice: "Android",
        syncedSettings: SyncedUserSettings(
            updatedAtEpochMs: 1000,
            aiApiKeys: ["gsk_android_1"],
            transcriptionApiKeys: ["gsk_stt_android"],
            visionApiKeys: ["AIza_vision_android"]
        )
    )
    let mac = SyncEnvelope(
        schemaVersion: 2,
        syncedAtEpochMs: 5000,
        originDevice: "macOS",
        syncedSettings: SyncedUserSettings(
            updatedAtEpochMs: 5000,
            aiApiKeys: ["sk-mac-2"],
            transcriptionApiKeys: [],
            visionApiKeys: ["AIza_vision_mac"]
        )
    )
    let merged = ScatterSyncEngine.merge(local: android, remote: mac, deviceName: "macOS")
    #expect(merged.syncedSettings?.aiApiKeys.contains("gsk_android_1") == true)
    #expect(merged.syncedSettings?.aiApiKeys.contains("sk-mac-2") == true)
    #expect(merged.syncedSettings?.transcriptionApiKeys == ["gsk_stt_android"])
    #expect(merged.syncedSettings?.visionApiKeys.contains("AIza_vision_android") == true)

    #expect(MacRewordingEngine.sanitizeOutput("\"Cleaned thought.\"", raw: "cleaned thought") == "Cleaned thought.")
}

@Test func structuredPhysicalNoteParserSplitsDatesAndPreservesSubBullets() {
    let sample = """
    "Date: 26/11/26

    1. Pre-chop veggies at night.

    2. Pre-soak dal overnight.

    3. Study social media apps.
       - Examples: X, Reddit, Claude, Discord.

    ---

    Date: 27/11/26

    1. Reduce cold friction in morning.

    ---

    Date: 30/11/26

    1. Speak with industry analysts first.

    2. Business model unit economics:
       a. Not enough lead volume yet
       b. No marketing budget

       Second paragraph still inside pointer 2.

    ---

    Date: 01/12/26

    1. Clean physical environment with music."
    """

    let parsed = StructuredPhysicalNoteParser.parseIfStructured(sample)
    #expect(parsed?.count == 7)
    #expect(parsed?[0].localDate == "2026-11-26")
    #expect(parsed?[2].localDate == "2026-11-26")
    #expect(parsed?[2].text.contains("Examples: X, Reddit, Claude, Discord.") == true)
    #expect(parsed?[3].localDate == "2026-11-27")
    #expect(parsed?[5].localDate == "2026-11-30")
    #expect(parsed?[5].text.contains("a. Not enough lead volume yet") == true)
    #expect(parsed?[5].text.contains("Second paragraph still inside pointer 2.") == true)
    #expect(parsed?[6].localDate == "2026-12-01")
}
