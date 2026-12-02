import ScatterMasterCore
import SwiftUI

struct TraceInspectorPane: View {
    @Bindable var store: ScatterStore
    let item: CaptureWithTrace
    var onSelectEntryId: (String) -> Void = { _ in }
    var onRequestDelete: (CaptureEntry) -> Void = { _ in }

    var body: some View {
        let entry = item.entry
        let trace = item.trace
        let assignedBuckets = (trace?.assignedBuckets.isEmpty == false ? trace!.assignedBuckets : [entry.bucket])

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text("Classification & trace")
                        .font(.system(.title3, design: .serif))
                        .foregroundStyle(ScatterTheme.ink)
                    Spacer()
                    Button {
                        store.copyToClipboard(entry.rawText)
                    } label: {
                        Label("Copy Note", systemImage: "doc.on.doc")
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)

                    Button {
                        store.copyToClipboard(
                            store.formatNotesForCopy([item], includeReasoning: true),
                            status: "Copied note & AI trace"
                        )
                    } label: {
                        Label("Copy + Trace", systemImage: "sparkles")
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }

                Text("\(entry.localDate) · \(entry.hourOfDay < 0 || entry.timeBlock == .unclassified ? "Time unclassified" : String(format: "%02d:00", entry.hourOfDay)) · \(entry.source.displayName)")
                    .font(.caption)
                    .foregroundStyle(ScatterTheme.graphite)

                Text(BucketTextHighlighter.attributedText(rawText: entry.rawText, spans: trace?.bucketSpans ?? []))
                    .font(.body)
                    .textSelection(.enabled)
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 10))

                VStack(alignment: .leading, spacing: 8) {
                    Text("Assigned Categories (toggle to include in multiple buckets)")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(ScatterTheme.graphite)
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 115), spacing: 6)], spacing: 6) {
                        ForEach(BucketType.allCases, id: \.self) { bucket in
                            let isMember = assignedBuckets.contains(bucket)
                            Button {
                                store.toggleAssignedBucket(entryId: entry.id, bucket: bucket)
                            } label: {
                                HStack(spacing: 4) {
                                    if isMember {
                                        Image(systemName: "checkmark").font(.caption2.bold())
                                    }
                                    Text(bucket.shortLabel).font(.caption.weight(.semibold))
                                }
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                                .background(isMember ? ScatterTheme.tint(for: bucket) : ScatterTheme.sheet)
                                .foregroundStyle(isMember ? ScatterTheme.accent(for: bucket) : ScatterTheme.graphite)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 8)
                                        .stroke(isMember ? ScatterTheme.accent(for: bucket) : ScatterTheme.hairline, lineWidth: 1)
                                )
                                .clipShape(.rect(cornerRadius: 8))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                if let trace {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("AI Judgment (\(trace.finalBucket.displayName))")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.ink)
                        Text(trace.reasoningSummary)
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)

                        scoreGrid(trace: trace)

                        Text("Matched signals: \(trace.matchedSignals.joined(separator: "; "))")
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.ink)
                        Text("Engine: \(trace.engine) (\(trace.modelVersion)) — \(Int(trace.confidence * 100))% confidence")
                            .font(.caption2)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    .padding(12)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 10))

                    if !trace.bucketSpans.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Word-Span Highlights (\(trace.bucketSpans.count))")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(ScatterTheme.ink)
                            ForEach(trace.bucketSpans) { span in
                                HStack(alignment: .top, spacing: 8) {
                                    BucketBadgeView(bucket: span.bucket, compact: true)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("\"\(span.phrase)\"")
                                            .font(.caption.weight(.medium))
                                            .foregroundStyle(ScatterTheme.ink)
                                        if !span.reason.isEmpty {
                                            Text(span.reason)
                                                .font(.caption2)
                                                .foregroundStyle(ScatterTheme.graphite)
                                        }
                                    }
                                    Spacer()
                                }
                                .padding(6)
                                .background(ScatterTheme.inset)
                                .clipShape(.rect(cornerRadius: 6))
                            }
                        }
                        .padding(12)
                        .background(ScatterTheme.sheet)
                        .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                        .clipShape(.rect(cornerRadius: 10))
                    }

                    if trace.crossReferenceSummary != nil || !trace.crossReferencedEntryIds.isEmpty {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Cross-referenced context (\(trace.crossReferencedEntryIds.count) node\(trace.crossReferencedEntryIds.count == 1 ? "" : "s"))")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(ScatterTheme.indigo)
                            if let summary = trace.crossReferenceSummary {
                                Text(summary).font(.caption).foregroundStyle(ScatterTheme.ink)
                            }
                            ForEach(trace.crossReferencedEntryIds, id: \.self) { refId in
                                if let linked = store.entries.first(where: { $0.id == refId }) {
                                    Button {
                                        onSelectEntryId(linked.id)
                                    } label: {
                                        VStack(alignment: .leading, spacing: 2) {
                                            HStack {
                                                Text(linked.localDate)
                                                    .font(.caption2.monospacedDigit().weight(.semibold))
                                                    .foregroundStyle(ScatterTheme.indigo)
                                                BucketBadgeView(bucket: linked.bucket, compact: true)
                                            }
                                            Text(linked.rawText)
                                                .font(.caption)
                                                .foregroundStyle(ScatterTheme.ink)
                                                .lineLimit(2)
                                        }
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(8)
                                        .background(ScatterTheme.sheet)
                                        .clipShape(.rect(cornerRadius: 6))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(12)
                        .background(ScatterTheme.inset)
                        .clipShape(.rect(cornerRadius: 10))
                    }

                    if trace.dateResolutionSummary != nil || trace.placementSummary != nil {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Date & thought-space placement")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(ScatterTheme.indigo)
                            if let d = trace.dateResolutionSummary {
                                Text(d).font(.caption).foregroundStyle(ScatterTheme.ink)
                            }
                            if let p = trace.placementSummary {
                                Text(p).font(.caption).foregroundStyle(ScatterTheme.graphite)
                            }
                        }
                        .padding(12)
                        .background(ScatterTheme.inset)
                        .clipShape(.rect(cornerRadius: 10))
                    }
                }

                HStack(spacing: 8) {
                    Button("Reword AI") {
                        Task { await store.rewordAndUpdateEntry(entryId: entry.id) }
                    }
                    .buttonStyle(.bordered)
                    .disabled(store.effectiveAiKeys.isEmpty)

                    Button("Re-run AI judgment") {
                        Task { await store.reclassifyEntry(entryId: entry.id) }
                    }
                    .buttonStyle(.bordered)
                }

                if assignedBuckets.contains(.dailyRitual) && entry.promotedRitualId == nil {
                    Button("Add to active Daily Rituals") {
                        store.promoteToRitual(entry: entry)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.ritualTeal)
                }
                if assignedBuckets.contains(.milestoneReward) && entry.promotedRewardId == nil {
                    Button("Track as Milestone Reward") {
                        store.promoteToReward(
                            entry: entry,
                            milestoneTitle: "Complete linked core milestone",
                            targetSteps: 3,
                            linkedRitualId: store.rituals.first?.id
                        )
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.rewardBrass)
                }

                Button("Delete Thought…", role: .destructive) {
                    onRequestDelete(entry)
                }
                .buttonStyle(.borderless)
            }
            .padding(20)
        }
        .background(ScatterTheme.canvas)
    }

    @ViewBuilder
    private func scoreGrid(trace: ClassificationTrace) -> some View {
        HStack(spacing: 12) {
            scoreBadge("Ritual", trace.ritualScore, ScatterTheme.ritualTeal)
            scoreBadge("Reward", trace.rewardScore, ScatterTheme.rewardBrass)
            scoreBadge("Ideas", trace.ideaScore, ScatterTheme.ideaCobalt)
            scoreBadge("Gratitude", trace.gratitudeScore, ScatterTheme.gratitudeRose)
        }
    }

    @ViewBuilder
    private func scoreBadge(_ title: String, _ score: Float, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("\(title) \(Int(score * 100))%")
                .font(.caption2.weight(.semibold))
                .foregroundStyle(color)
            ProgressView(value: Double(max(0, min(1, score))))
                .tint(color)
        }
    }
}
