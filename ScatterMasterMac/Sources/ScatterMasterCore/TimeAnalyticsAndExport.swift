import Foundation

public struct HourBucketStat: Identifiable, Sendable, Equatable {
    public var id: Int { hour }
    public let hour: Int
    public let totalCount: Int
    public let ritualCount: Int
    public let rewardCount: Int
    public let ideaCount: Int
    public let gratitudeCount: Int
    public var total: Int { totalCount }
}

public struct TimeBlockStat: Identifiable, Sendable, Equatable {
    public var id: String { block.rawValue }
    public let block: TimeBlock
    public let totalCount: Int
    public let ritualCount: Int
    public let rewardCount: Int
    public var total: Int { totalCount }
}

public struct BucketBreakdownStat: Identifiable, Sendable, Equatable {
    public var id: BucketType { bucket }
    public let bucket: BucketType
    public let count: Int
    public let fraction: Double
}

public struct DailyCountStat: Identifiable, Sendable, Equatable {
    public var id: String { dateIso }
    public let dateIso: String
    public let shortLabel: String
    public let count: Int
}

public struct TagCountStat: Identifiable, Sendable, Equatable {
    public var id: String { tag }
    public let tag: String
    public let count: Int
}

public struct TimeAnalyticsSummary: Sendable, Equatable {
    public let totalCaptures: Int
    public let ritualCaptures: Int
    public let rewardCaptures: Int
    public let ideaCaptures: Int
    public let gratitudeCaptures: Int
    public let otherCaptures: Int
    public let voiceCaptures: Int
    public let mediaCaptures: Int
    public let aiAnalyzedCount: Int
    public let activeDaysCount: Int
    public let longestStreakDays: Int
    public let peakTimeBlock: TimeBlock?
    public let peakHour: Int?
    public let topBucket: BucketType?
    public let hourlyStats: [HourBucketStat]
    public let timeBlockStats: [TimeBlockStat]
    public let bucketStats: [BucketBreakdownStat]
    public let dailyTrend: [DailyCountStat]
    public let topTags: [TagCountStat]
}

public enum TimeAnalyticsEngine {
    public static func summarize(entries: [CaptureEntry]) -> TimeAnalyticsSummary {
        summarize(items: entries.map { CaptureWithTrace(entry: $0, trace: nil) }, scope: .allTime)
    }

    public static func summarize(
        items: [CaptureWithTrace],
        scope: AnalyticsTimeScope = .allTime,
        now: Date = Date()
    ) -> TimeAnalyticsSummary {
        let cal = Calendar.current
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        let todayStr = df.string(from: now)
        let todayDate = cal.startOfDay(for: now)

        let scopedItems: [CaptureWithTrace] = {
            guard let days = scope.daysBack,
                  let minDate = cal.date(byAdding: .day, value: -(days - 1), to: todayDate)
            else { return items }
            let minStr = df.string(from: minDate)
            return items.filter { $0.entry.localDate >= minStr && $0.entry.localDate <= todayStr }
        }()

        let entries = scopedItems.map(\.entry)
        let hourly = (0...23).map { hr in
            let atHour = entries.filter { $0.hourOfDay == hr }
            return HourBucketStat(
                hour: hr,
                totalCount: atHour.count,
                ritualCount: atHour.filter { $0.bucket == .dailyRitual }.count,
                rewardCount: atHour.filter { $0.bucket == .milestoneReward }.count,
                ideaCount: atHour.filter { $0.bucket == .highValueIdeas }.count,
                gratitudeCount: atHour.filter { $0.bucket == .gratitude }.count
            )
        }

        let blocks = TimeBlock.allCases
            .filter { $0 != .unclassified }
            .map { block in
                let inBlock = entries.filter { $0.timeBlock == block }
                return TimeBlockStat(
                    block: block,
                    totalCount: inBlock.count,
                    ritualCount: inBlock.filter { $0.bucket == .dailyRitual }.count,
                    rewardCount: inBlock.filter { $0.bucket == .milestoneReward }.count
                )
            }

        let denom = Double(max(1, entries.count))
        let bucketStats = BucketType.allCases.map { bucket in
            let c = scopedItems.filter { item in
                item.entry.bucket == bucket || (item.trace?.assignedBuckets.contains(bucket) ?? false)
            }.count
            return BucketBreakdownStat(bucket: bucket, count: c, fraction: min(1, max(0, Double(c) / denom)))
        }

        let uniqueDates = Array(Set(entries.map(\.localDate))).sorted()
        let streak = computeLongestStreak(sortedDates: uniqueDates, formatter: df, calendar: cal)

        let trend = (0..<14).reversed().compactMap { offset -> DailyCountStat? in
            guard let d = cal.date(byAdding: .day, value: -offset, to: todayDate) else { return nil }
            let iso = df.string(from: d)
            let comps = cal.dateComponents([.month, .day], from: d)
            let label = "\(comps.month ?? 1)/\(comps.day ?? 1)"
            return DailyCountStat(
                dateIso: iso,
                shortLabel: label,
                count: entries.filter { $0.localDate == iso }.count
            )
        }

        var tagFreq: [String: Int] = [:]
        for e in entries {
            for t in e.tags {
                let clean = t.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if !clean.isEmpty { tagFreq[clean, default: 0] += 1 }
            }
        }
        let topTags = tagFreq
            .map { TagCountStat(tag: $0.key, count: $0.value) }
            .sorted { $0.count > $1.count }
            .prefix(8)
            .map { $0 }

        let aiCount = scopedItems.filter { item in
            let engine = item.trace?.engine ?? ""
            return !engine.isEmpty && !engine.localizedCaseInsensitiveContains("pending") && !engine.localizedCaseInsensitiveContains("fallback")
        }.count

        return TimeAnalyticsSummary(
            totalCaptures: entries.count,
            ritualCaptures: entries.filter { $0.bucket == .dailyRitual }.count,
            rewardCaptures: entries.filter { $0.bucket == .milestoneReward }.count,
            ideaCaptures: entries.filter { $0.bucket == .highValueIdeas }.count,
            gratitudeCaptures: entries.filter { $0.bucket == .gratitude }.count,
            otherCaptures: entries.filter { $0.bucket == .others }.count,
            voiceCaptures: entries.filter { $0.source.isVoice }.count,
            mediaCaptures: entries.filter { $0.source == .photoOcr || $0.source == .videoNote }.count,
            aiAnalyzedCount: aiCount,
            activeDaysCount: uniqueDates.count,
            longestStreakDays: streak,
            peakTimeBlock: blocks.filter { $0.total > 0 }.max(by: { $0.total < $1.total })?.block,
            peakHour: hourly.filter { $0.total > 0 }.max(by: { $0.total < $1.total })?.hour,
            topBucket: bucketStats.filter { $0.count > 0 }.max(by: { $0.count < $1.count })?.bucket,
            hourlyStats: hourly,
            timeBlockStats: blocks,
            bucketStats: bucketStats,
            dailyTrend: trend,
            topTags: Array(topTags)
        )
    }

    private static func computeLongestStreak(sortedDates: [String], formatter: DateFormatter, calendar: Calendar) -> Int {
        guard !sortedDates.isEmpty else { return 0 }
        let parsed = sortedDates.compactMap { formatter.date(from: $0) }
        guard !parsed.isEmpty else { return 0 }
        var best = 1
        var run = 1
        for idx in 1..<parsed.count {
            if let nextDay = calendar.date(byAdding: .day, value: 1, to: parsed[idx - 1]),
               calendar.isDate(nextDay, inSameDayAs: parsed[idx])
            {
                run += 1
                best = max(best, run)
            } else {
                run = 1
            }
        }
        return best
    }
}

public enum NotebookBridgeExporter {
    public static func resolveDateRange(
        preset: ExportDatePreset,
        customStart: Date = Date(),
        customEnd: Date = Date(),
        now: Date = Date()
    ) -> (startIso: String?, endIso: String?) {
        let cal = Calendar.current
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        let today = cal.startOfDay(for: now)
        let todayIso = df.string(from: today)

        switch preset {
        case .all:
            return (nil, nil)
        case .last30Days:
            let start = cal.date(byAdding: .day, value: -29, to: today) ?? today
            return (df.string(from: start), todayIso)
        case .last7Days:
            let start = cal.date(byAdding: .day, value: -6, to: today) ?? today
            return (df.string(from: start), todayIso)
        case .today:
            return (todayIso, todayIso)
        case .previousDay:
            let prev = cal.date(byAdding: .day, value: -1, to: today) ?? today
            let prevIso = df.string(from: prev)
            return (prevIso, prevIso)
        case .customRange:
            let sIso = df.string(from: customStart)
            let eIso = df.string(from: customEnd)
            return sIso <= eIso ? (sIso, eIso) : (eIso, sIso)
        }
    }

    public static func filterForExport(
        items: [CaptureWithTrace],
        preset: ExportDatePreset,
        customStart: Date = Date(),
        customEnd: Date = Date(),
        bucketFilter: BucketType? = nil,
        now: Date = Date()
    ) -> [CaptureWithTrace] {
        let range = resolveDateRange(preset: preset, customStart: customStart, customEnd: customEnd, now: now)
        return items.filter { item in
            let matchesBucket = bucketFilter == nil ||
                item.entry.bucket == bucketFilter ||
                (bucketFilter.map { item.trace?.assignedBuckets.contains($0) ?? false } ?? false)
            guard matchesBucket else { return false }
            if let s = range.startIso, item.entry.localDate < s { return false }
            if let e = range.endIso, item.entry.localDate > e { return false }
            return true
        }
    }

    public static func export(
        format: NotebookExportFormat,
        items: [CaptureWithTrace],
        rituals: [DailyRitual],
        checkIns: [RitualCheckIn],
        rewards: [MilestoneReward],
        includeTracesInMarkdown: Bool = true
    ) -> String {
        switch format {
        case .fullJson:
            return buildJson(items: items, rituals: rituals, checkIns: checkIns, rewards: rewards)
        case .jsonLines:
            return buildJsonLines(items: items, includeTrace: includeTracesInMarkdown)
        case .csvSpreadsheet:
            return buildCsv(items: items, includeTraces: includeTracesInMarkdown)
        case .structuredMarkdown:
            return buildMarkdown(items: items, rituals: rituals, checkIns: checkIns, rewards: rewards, includeTraces: includeTracesInMarkdown)
        case .plainTextDigest:
            return buildPlainText(items: items)
        }
    }

    private static func buildPlainText(items: [CaptureWithTrace]) -> String {
        var lines = [
            "SCATTERMASTER THOUGHT DIGEST",
            "Generated: \(ISO8601DateFormatter().string(from: Date()))",
            ""
        ]
        let grouped = Dictionary(grouping: items.sorted(by: { $0.entry.createdAtEpochMs < $1.entry.createdAtEpochMs }), by: \.entry.localDate)
        if grouped.isEmpty {
            lines.append("(No captured thoughts in this range)")
            return lines.joined(separator: "\n")
        }
        let tf = DateFormatter()
        tf.dateFormat = "HH:mm"
        for date in grouped.keys.sorted() {
            lines.append("=== \(date) ===")
            for item in grouped[date] ?? [] {
                let d = Date(timeIntervalSince1970: TimeInterval(item.entry.createdAtEpochMs) / 1000.0)
                let clock = (item.entry.hourOfDay < 0 || item.entry.timeBlock == .unclassified) ? "Time unclassified" : tf.string(from: d)
                let bucketTag = item.entry.bucket.shortLabel.uppercased()
                lines.append("[\(clock)] [\(bucketTag)] \(item.entry.rawText)")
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
            "# ScatterMaster Thought Synthesis",
            "",
            "- Exported: `\(ISO8601DateFormatter().string(from: Date()))`",
            "- Total Captures: \(items.count)",
            "",
            "## Captured Thoughts"
        ]
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd HH:mm:ss"
        for item in items.sorted(by: { $0.entry.createdAtEpochMs > $1.entry.createdAtEpochMs }) {
            let e = item.entry
            let stamp = (e.hourOfDay < 0 || e.timeBlock == .unclassified)
                ? e.localDate
                : df.string(from: Date(timeIntervalSince1970: TimeInterval(e.createdAtEpochMs) / 1000.0))
            lines.append("- **\(stamp)** (\(e.timeBlock.label)) — **\(e.bucket.displayName)** — \(e.rawText)")
            lines.append("  - Capture source: \(e.source.displayName)\(e.audioDeviceName.map { " (\($0))" } ?? "") · \(e.deviceOrigin)")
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

    private static func buildCsv(items: [CaptureWithTrace], includeTraces: Bool) -> String {
        let iso = ISO8601DateFormatter()
        var lines = ["id,created_iso,local_date,hour,time_block,source,audio_device,primary_bucket,all_buckets,tags,raw_text,ai_reasoning,confidence"]
        for item in items.sorted(by: { $0.entry.createdAtEpochMs < $1.entry.createdAtEpochMs }) {
            let e = item.entry
            let createdIso = iso.string(from: Date(timeIntervalSince1970: TimeInterval(e.createdAtEpochMs) / 1000.0))
            let buckets = (item.trace?.assignedBuckets.isEmpty == false ? item.trace!.assignedBuckets : [e.bucket])
                .map(\.rawValue)
                .joined(separator: "|")
            let cols = [
                e.id,
                createdIso,
                e.localDate,
                e.hourOfDay < 0 ? "" : "\(e.hourOfDay)",
                e.timeBlock.rawValue,
                e.source.rawValue,
                e.audioDeviceName ?? "",
                e.bucket.rawValue,
                buckets,
                e.tags.joined(separator: "|"),
                e.rawText,
                includeTraces ? (item.trace?.reasoningSummary ?? "") : "",
                includeTraces ? (item.trace.map { String(format: "%.2f", $0.confidence) } ?? "") : ""
            ]
            lines.append(cols.map(csvEscape).joined(separator: ","))
        }
        return lines.joined(separator: "\n")
    }

    private static func csvEscape(_ raw: String) -> String {
        let clean = raw.replacingOccurrences(of: "\r\n", with: "\n")
        if clean.contains(",") || clean.contains("\"") || clean.contains("\n") {
            return "\"" + clean.replacingOccurrences(of: "\"", with: "\"\"") + "\""
        }
        return clean
    }

    private static func buildJsonLines(items: [CaptureWithTrace], includeTrace: Bool) -> String {
        let iso = ISO8601DateFormatter()
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return items.sorted(by: { $0.entry.createdAtEpochMs < $1.entry.createdAtEpochMs }).compactMap { item in
            let dto = toEntryDto(item, includeTrace: includeTrace, iso: iso)
            guard let data = try? encoder.encode(dto) else { return nil }
            return String(data: data, encoding: .utf8)
        }.joined(separator: "\n")
    }

    public static func decodeImportEnvelope(from data: Data) throws -> SyncEnvelope {
        let decoder = JSONDecoder()
        if let envelope = try? decoder.decode(SyncEnvelope.self, from: data),
           !envelope.entries.isEmpty || !envelope.rituals.isEmpty || !envelope.rewards.isEmpty || envelope.syncedSettings != nil
        {
            return envelope
        }
        let bundle = try decoder.decode(FullExportBundleDTO.self, from: data)
        var importedEntries: [CaptureEntry] = []
        var importedTraces: [ClassificationTrace] = []

        for row in bundle.entries {
            let epoch = row.createdAtEpochMs ?? Int64(Date().timeIntervalSince1970 * 1000)
            let hour = row.hourOfDay ?? 12
            let df = DateFormatter()
            df.dateFormat = "yyyy-MM-dd"
            let dateStr = row.localDate ?? df.string(from: Date(timeIntervalSince1970: TimeInterval(epoch) / 1000.0))
            let bucket = BucketType(rawValue: row.bucket ?? "") ?? .others
            let timeBlock = TimeBlock(rawValue: row.timeBlock ?? "") ?? TimeBlock.from(hour: hour)
            let source = CaptureSource(rawValue: row.source ?? "") ?? .externalImport

            importedEntries.append(
                CaptureEntry(
                    id: row.id,
                    rawText: row.rawText,
                    createdAtEpochMs: epoch,
                    updatedAtEpochMs: epoch,
                    localDate: dateStr,
                    hourOfDay: hour,
                    dayOfWeek: 1,
                    timeBlock: timeBlock,
                    source: source,
                    audioDeviceName: row.audioDeviceName,
                    bucket: bucket,
                    tags: row.tags ?? [],
                    syncedToNotebook: row.syncedToNotebook ?? false,
                    notebookPageRef: row.notebookPageRef,
                    deviceOrigin: "Imported JSON"
                )
            )
            if let trace = row.classificationTrace {
                importedTraces.append(trace)
            }
        }

        return SyncEnvelope(
            schemaVersion: 2,
            syncedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
            originDevice: "JSON Import",
            entries: importedEntries,
            traces: importedTraces,
            rituals: bundle.dailyRituals ?? [],
            checkIns: bundle.recentCheckIns ?? [],
            rewards: bundle.milestoneRewards ?? [],
            tombstones: []
        )
    }

    private struct FullExportEntryDTO: Codable {
        let id: String
        let rawText: String
        let createdAtIso: String?
        let createdAtEpochMs: Int64?
        let localDate: String?
        let hourOfDay: Int?
        let timeBlock: String?
        let source: String?
        let audioDeviceName: String?
        let bucket: String?
        let tags: [String]?
        let syncedToNotebook: Bool?
        let notebookPageRef: String?
        let classificationTrace: ClassificationTrace?
    }

    private struct FullExportBundleDTO: Codable {
        let exportedAtIso: String?
        let schemaVersion: Int?
        let totalEntries: Int?
        let entries: [FullExportEntryDTO]
        let dailyRituals: [DailyRitual]?
        let recentCheckIns: [RitualCheckIn]?
        let milestoneRewards: [MilestoneReward]?
    }

    private static func toEntryDto(_ item: CaptureWithTrace, includeTrace: Bool, iso: ISO8601DateFormatter) -> FullExportEntryDTO {
        let e = item.entry
        return FullExportEntryDTO(
            id: e.id,
            rawText: e.rawText,
            createdAtIso: iso.string(from: Date(timeIntervalSince1970: TimeInterval(e.createdAtEpochMs) / 1000.0)),
            createdAtEpochMs: e.createdAtEpochMs,
            localDate: e.localDate,
            hourOfDay: e.hourOfDay,
            timeBlock: e.timeBlock.rawValue,
            source: e.source.rawValue,
            audioDeviceName: e.audioDeviceName,
            bucket: e.bucket.rawValue,
            tags: e.tags,
            syncedToNotebook: e.syncedToNotebook,
            notebookPageRef: e.notebookPageRef,
            classificationTrace: includeTrace ? item.trace : nil
        )
    }

    private static func buildJson(
        items: [CaptureWithTrace],
        rituals: [DailyRitual],
        checkIns: [RitualCheckIn],
        rewards: [MilestoneReward]
    ) -> String {
        let iso = ISO8601DateFormatter()
        let entryDtos = items.map { toEntryDto($0, includeTrace: true, iso: iso) }
        let bundle = FullExportBundleDTO(
            exportedAtIso: iso.string(from: Date()),
            schemaVersion: 2,
            totalEntries: entryDtos.count,
            entries: entryDtos,
            dailyRituals: rituals,
            recentCheckIns: checkIns,
            milestoneRewards: rewards
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(bundle), let str = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return str
    }
}
