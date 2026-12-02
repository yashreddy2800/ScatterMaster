import Foundation

public struct HourBucketStat: Identifiable, Sendable, Equatable {
    public var id: Int { hour }
    public let hour: Int
    public let ritualCount: Int
    public let rewardCount: Int
    public var total: Int { ritualCount + rewardCount }
}

public struct TimeBlockStat: Identifiable, Sendable, Equatable {
    public var id: String { block.rawValue }
    public let block: TimeBlock
    public let ritualCount: Int
    public let rewardCount: Int
    public var total: Int { ritualCount + rewardCount }
}

public struct TimeAnalyticsSummary: Sendable, Equatable {
    public let totalCaptures: Int
    public let ritualCaptures: Int
    public let rewardCaptures: Int
    public let voiceCaptures: Int
    public let gestureCaptures: Int
    public let syncedToNotebookCount: Int
    public let pendingNotebookCount: Int
    public let peakTimeBlock: TimeBlock?
    public let hourlyStats: [HourBucketStat]
    public let timeBlockStats: [TimeBlockStat]
}

public enum TimeAnalyticsEngine {
    public static func summarize(entries: [CaptureEntry]) -> TimeAnalyticsSummary {
        let hourly = (0...23).map { hr in
            let atHour = entries.filter { $0.hourOfDay == hr }
            return HourBucketStat(
                hour: hr,
                ritualCount: atHour.filter { $0.bucket == .dailyRitual }.count,
                rewardCount: atHour.filter { $0.bucket == .milestoneReward }.count
            )
        }
        let blocks = TimeBlock.allCases.map { block in
            let inBlock = entries.filter { $0.timeBlock == block }
            return TimeBlockStat(
                block: block,
                ritualCount: inBlock.filter { $0.bucket == .dailyRitual }.count,
                rewardCount: inBlock.filter { $0.bucket == .milestoneReward }.count
            )
        }
        let peak = blocks.filter { $0.total > 0 }.max(by: { $0.total < $1.total })?.block
        return TimeAnalyticsSummary(
            totalCaptures: entries.count,
            ritualCaptures: entries.filter { $0.bucket == .dailyRitual }.count,
            rewardCaptures: entries.filter { $0.bucket == .milestoneReward }.count,
            voiceCaptures: entries.filter { $0.source.isVoice }.count,
            gestureCaptures: entries.filter { $0.source == .gestureLeft || $0.source == .gestureRight }.count,
            syncedToNotebookCount: entries.filter(\.syncedToNotebook).count,
            pendingNotebookCount: entries.filter { !$0.syncedToNotebook }.count,
            peakTimeBlock: peak,
            hourlyStats: hourly,
            timeBlockStats: blocks
        )
    }
}

public enum NotebookBridgeExporter {
    public static func export(
        format: NotebookExportFormat,
        items: [CaptureWithTrace],
        rituals: [DailyRitual],
        checkIns: [RitualCheckIn],
        rewards: [MilestoneReward],
        includeTracesInMarkdown: Bool = true
    ) -> String {
        switch format {
        case .plainTextDigest:
            return buildPlainText(items: items)
        case .structuredMarkdown:
            return buildMarkdown(items: items, rituals: rituals, checkIns: checkIns, rewards: rewards, includeTraces: includeTracesInMarkdown)
        case .fullJson:
            return buildJson(items: items, rituals: rituals, checkIns: checkIns, rewards: rewards)
        }
    }

    private static func buildPlainText(items: [CaptureWithTrace]) -> String {
        var lines = [
            "SCATTERMASTER NOTEBOOK BRIDGE DIGEST",
            "Generated: \(ISO8601DateFormatter().string(from: Date()))",
            ""
        ]
        let grouped = Dictionary(grouping: items.sorted(by: { $0.entry.createdAtEpochMs < $1.entry.createdAtEpochMs }), by: \.entry.localDate)
        if grouped.isEmpty {
            lines.append("(No captured thoughts yet)")
            return lines.joined(separator: "\n")
        }
        let tf = DateFormatter()
        tf.dateFormat = "HH:mm"
        for date in grouped.keys.sorted() {
            lines.append("=== \(date) ===")
            for item in grouped[date] ?? [] {
                let d = Date(timeIntervalSince1970: TimeInterval(item.entry.createdAtEpochMs) / 1000.0)
                let clock = tf.string(from: d)
                let bucket = item.entry.bucket == .dailyRitual ? "RITUAL" : "REWARD"
                let sync = item.entry.syncedToNotebook ? "[x \(item.entry.notebookPageRef ?? "in book")]" : "[ ]"
                lines.append("\(sync) [\(clock)] [\(bucket)] \(item.entry.rawText)")
                lines.append("    Source: \(item.entry.source.displayName) (\(item.entry.deviceOrigin)) | Block: \(item.entry.timeBlock.label)")
            }
            lines.append("")
        }
        return lines.joined(separator: "\n")
    }

    private static func buildMarkdown(
        items: [CaptureWithTrace],
        rituals: [DailyRitual],
        checkIns: [RitualCheckIn],
        rewards: [MilestoneReward],
        includeTraces: Bool
    ) -> String {
        var lines = [
            "# ScatterMaster Synthesis & Notebook Reconciliation",
            "",
            "- Exported: `\(ISO8601DateFormatter().string(from: Date()))`",
            "- Total Captures: \(items.count)",
            "- Synced to Physical Notebook: \(items.filter(\.entry.syncedToNotebook).count) / \(items.count)",
            "",
            "## Captured Thoughts"
        ]
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm:ss"
        for item in items.sorted(by: { $0.entry.createdAtEpochMs > $1.entry.createdAtEpochMs }) {
            let e = item.entry
            let stamp = df.string(from: Date(timeIntervalSince1970: TimeInterval(e.createdAtEpochMs) / 1000.0))
            let check = e.syncedToNotebook ? "x" : " "
            let page = e.notebookPageRef.map { " (Notebook `\($0)`)" } ?? ""
            lines.append("- [\(check)] **\(stamp)** (\(e.timeBlock.label)) — **\(e.bucket.displayName)** — \(e.rawText)\(page)")
            lines.append("  - Capture source: \(e.source.displayName) on \(e.deviceOrigin)")
            if includeTraces, let trace = item.trace {
                lines.append("  - AI Trace (`\(trace.engine)`, confidence \(Int(trace.confidence * 100))%): \(trace.reasoningSummary)")
                if let dateSummary = trace.dateResolutionSummary {
                    lines.append("  - Date resolution: \(dateSummary)")
                }
                lines.append("  - Matched signals: \(trace.matchedSignals.joined(separator: "; "))")
            }
        }
        lines.append("")
        lines.append("## Active Daily Rituals (\(rituals.filter(\.isActive).count))")
        for r in rituals {
            lines.append("- **\(r.title)** — Cue: _\(r.cueWindow)_ | Streak: \(r.currentStreak)d (Best: \(r.bestStreak)d)")
        }
        lines.append("")
        lines.append("## Milestone Rewards (\(rewards.count))")
        for rw in rewards {
            lines.append("- **\(rw.title)** [\(rw.status.label)] — Milestone: \(rw.milestoneTitle) (\(rw.completedSteps)/\(rw.targetSteps))")
        }
        if !checkIns.isEmpty {
            lines.append("")
            lines.append("## Recent End-of-Day Check-Ins")
            for c in checkIns.prefix(14) {
                let note = c.reflectionNote.isEmpty ? "" : " — \"\(c.reflectionNote)\""
                lines.append("- \(c.dateIso): \(c.status.label)\(note)")
            }
        }
        return lines.joined(separator: "\n")
    }

    private static func buildJson(
        items: [CaptureWithTrace],
        rituals: [DailyRitual],
        checkIns: [RitualCheckIn],
        rewards: [MilestoneReward]
    ) -> String {
        let envelope = SyncEnvelope(
            schemaVersion: 1,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: "macOS",
            entries: items.map(\.entry),
            traces: items.compactMap(\.trace),
            rituals: rituals,
            checkIns: checkIns,
            rewards: rewards,
            tombstones: []
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(envelope), let str = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return str
    }
}
