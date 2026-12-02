import ScatterMasterCore
import SwiftUI

struct ThoughtRowView: View {
    @Bindable var store: ScatterStore
    let item: CaptureWithTrace
    var onRequestDelete: (CaptureEntry) -> Void = { _ in }

    private var activeBuckets: [BucketType] {
        let assigned = item.trace?.assignedBuckets ?? []
        return assigned.isEmpty ? [item.entry.bucket] : assigned
    }

    var body: some View {
        let entry = item.entry
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                let timeLabel = (entry.hourOfDay < 0 || entry.timeBlock == .unclassified)
                    ? "\(entry.localDate) · Time unclassified"
                    : "\(entry.localDate)  \(String(format: "%02d", entry.hourOfDay)):00"
                Text(timeLabel)
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(ScatterTheme.graphite)

                ForEach(activeBuckets, id: \.self) { bucket in
                    BucketBadgeView(bucket: bucket, compact: true)
                }

                if entry.source == .physicalNote {
                    Text(entry.source.displayName)
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(ScatterTheme.indigo)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(ScatterTheme.inset)
                        .clipShape(.rect(cornerRadius: 4))
                }

                Text(entry.deviceOrigin)
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(ScatterTheme.graphite)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(ScatterTheme.inset)
                    .clipShape(.rect(cornerRadius: 4))

                Spacer()

                Button {
                    store.copyToClipboard(entry.rawText)
                } label: {
                    Image(systemName: "doc.on.doc")
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)
                }
                .buttonStyle(.borderless)
                .help("Copy note text")
            }

            Text(BucketTextHighlighter.attributedText(rawText: entry.rawText, spans: item.trace?.bucketSpans ?? []))
                .font(.body)
                .foregroundStyle(ScatterTheme.ink)
                .textSelection(.enabled)

            if let reason = item.trace?.reasoningSummary, !reason.isEmpty {
                Text(reason)
                    .font(.caption)
                    .foregroundStyle(ScatterTheme.graphite)
                    .lineLimit(2)
            }
        }
        .padding(.vertical, 6)
        .contextMenu {
            Button("Copy Note Text") {
                store.copyToClipboard(entry.rawText)
            }
            Button("Copy Note & AI Trace") {
                store.copyToClipboard(
                    store.formatNotesForCopy([item], includeReasoning: true),
                    status: "Copied note & trace"
                )
            }
            Divider()
            Button("Delete Note", role: .destructive) {
                onRequestDelete(entry)
            }
        }
    }
}
