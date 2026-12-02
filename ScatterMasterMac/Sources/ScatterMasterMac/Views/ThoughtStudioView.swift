import Observation
import ScatterMasterCore
import SwiftUI

/// Dedicated spacious thought studio (`Cmd+N`) tailored for macOS Spokenly (NVIDIA Parakeet
/// on Apple Silicon) dictation, AI Rewording preview, and instant Android/Drive auto-sync.
struct ThoughtStudioView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(ThoughtStudioState())
    @Environment(\.dismiss) private var dismiss

    private var ui: ThoughtStudioState { uiHolder.value }

    private var trimmedDraft: String {
        ui.draftText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Thought Recording Studio")
                        .font(.system(.title2, design: .serif))
                        .foregroundStyle(ScatterTheme.ink)
                    Text("Speak with Spokenly (NVIDIA Parakeet on Apple Silicon) or type freely below — AI Rewording & Classification run automatically.")
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)
                }
                Spacer()
                Button("Close") { dismiss() }
                    .keyboardShortcut(.cancelAction)
            }

            HStack(spacing: 8) {
                Label("Spokenly · Parakeet v2", systemImage: "waveform.and.mic")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(ScatterTheme.ritualTeal)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(ScatterTheme.ritualTint)
                    .clipShape(Capsule())

                Label("Engine 2: \(store.aiVerified ? store.geminiModel : "Heuristic Ready")", systemImage: "sparkles")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(ScatterTheme.indigo)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(ScatterTheme.inset)
                    .clipShape(Capsule())

                Spacer()
            }

            TextEditor(text: Binding(
                get: { ui.draftText },
                set: { ui.draftText = $0 }
            ))
            .font(.body)
            .scrollContentBackground(.hidden)
            .padding(10)
            .frame(minHeight: 165)
            .background(ScatterTheme.sheet)
            .overlay(
                RoundedRectangle(cornerRadius: 10)
                    .stroke(ScatterTheme.hairline, lineWidth: 1)
            )
            .clipShape(.rect(cornerRadius: 10))

            if let structuredBatch = StructuredPhysicalNoteParser.parseIfStructured(trimmedDraft) {
                let dateCount = Set(structuredBatch.map(\.localDate)).count
                HStack(spacing: 6) {
                    Image(systemName: "list.bullet.rectangle.portrait")
                        .foregroundStyle(ScatterTheme.ritualTeal)
                    Text("Detected \(structuredBatch.count) Physical notes across \(dateCount) date(s) · time unclassified")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(ScatterTheme.ritualTeal)
                    Spacer()
                }
            } else if trimmedDraft.count >= 3 {
                let preview = store.previewClassify(trimmedDraft)
                let labels = preview.assignedBuckets.map(\.displayName).joined(separator: " + ")
                HStack(spacing: 6) {
                    Image(systemName: "wand.and.stars")
                        .foregroundStyle(ScatterTheme.indigo)
                    Text("Live classification: \(labels) (\(Int(preview.confidence * 100))%)")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(ScatterTheme.ink)
                    Spacer()
                }
            }

            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Toggle("Apply AI Rewording on Save", isOn: Binding(
                        get: { ui.rewordBeforeSave },
                        set: { ui.rewordBeforeSave = $0 }
                    ))
                    .toggleStyle(.checkbox)

                    Spacer()

                    Button(ui.isPolishing ? "Polishing…" : "Polish Now") {
                        Task { await previewPolish() }
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .disabled(trimmedDraft.count < 4 || ui.isPolishing || store.effectiveAiKeys.isEmpty)
                }

                Toggle("Resolve spoken date cues in text (e.g. yesterday / last Tuesday)", isOn: Binding(
                    get: { ui.resolveDatesInText },
                    set: { ui.resolveDatesInText = $0 }
                ))
                .toggleStyle(.checkbox)

                HStack(spacing: 6) {
                    Text("Category:")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(ScatterTheme.graphite)
                    bucketChip(label: "Auto (AI)", bucket: nil)
                    ForEach(BucketType.allCases, id: \.self) { bucket in
                        bucketChip(label: bucket.shortLabel, bucket: bucket)
                    }
                }
            }

            if let polished = ui.polishedPreview, !polished.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text(ui.polishStatus ?? "Polished Preview")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(ScatterTheme.ritualTeal)
                        Spacer()
                        Button("Apply to Draft") {
                            ui.draftText = polished
                            ui.polishedPreview = nil
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.mini)
                    }
                    Text(polished)
                        .font(.subheadline)
                        .foregroundStyle(ScatterTheme.ink)
                        .textSelection(.enabled)
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(ScatterTheme.ritualTint)
                .clipShape(.rect(cornerRadius: 8))
            } else if let status = ui.polishStatus {
                Text(status)
                    .font(.caption)
                    .foregroundStyle(ScatterTheme.graphite)
            }

            Divider()

            HStack {
                Text("Saves locally and auto-syncs to Android & Google Drive")
                    .font(.caption2)
                    .foregroundStyle(ScatterTheme.graphite)
                Spacer()
                Button(ui.isSaving ? "Saving…" : "Save Thought (⌘⏎)") {
                    Task { await saveStudioThought() }
                }
                .buttonStyle(.borderedProminent)
                .tint(ScatterTheme.indigo)
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(trimmedDraft.isEmpty || ui.isSaving)
            }
        }
        .padding(22)
        .frame(minWidth: 620, minHeight: 500)
        .background(ScatterTheme.canvas)
        .onAppear {
            ui.rewordBeforeSave = store.rewordingEnabled
        }
    }

    @ViewBuilder
    private func bucketChip(label: String, bucket: BucketType?) -> some View {
        let selected = ui.bucketOverride == bucket
        Button {
            ui.bucketOverride = bucket
        } label: {
            Text(label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(selected ? .white : ScatterTheme.ink)
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(selected ? (bucket.map { ScatterTheme.accent(for: $0) } ?? ScatterTheme.indigo) : ScatterTheme.inset)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private func previewPolish() async {
        ui.isPolishing = true
        let res = await store.previewReword(trimmedDraft)
        ui.isPolishing = false
        if res.rewordSucceeded {
            ui.polishedPreview = res.polishedText
            ui.polishStatus = res.engineUsed
        } else {
            ui.polishedPreview = nil
            ui.polishStatus = res.failureReason ?? "Polish unavailable"
        }
    }

    private func saveStudioThought() async {
        guard !trimmedDraft.isEmpty else { return }
        ui.isSaving = true
        await store.captureThought(
            rawText: trimmedDraft,
            source: .macDesktop,
            bucketOverride: ui.bucketOverride,
            resolveDatesAndPlacement: ui.resolveDatesInText,
            applyRewording: ui.rewordBeforeSave
        )
        ui.isSaving = false
        ui.draftText = ""
        ui.polishedPreview = nil
        dismiss()
    }
}
