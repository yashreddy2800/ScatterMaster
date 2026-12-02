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
