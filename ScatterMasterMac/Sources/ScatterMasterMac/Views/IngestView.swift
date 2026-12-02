import AppKit
import Observation
import ScatterMasterCore
import SwiftUI
import UniformTypeIdentifiers

@Observable
final class IngestViewState {
    var textInput: String = ""
    var source: CaptureSource = .externalImport
    var mediaSummary: String? = nil
    var engineLabel: String? = nil
    var bucketOverride: BucketType? = nil
    var isExtracting: Bool = false
    var isTargeted: Bool = false
    var showFileImporter: Bool = false
}

struct IngestView: View {
    @ObservedObject var store: ScatterStore
    var onImported: () -> Void
    @StateObject private var uiHolder = ObservableBox(IngestViewState())

    var body: some View {
        IngestBodyView(store: store, ui: uiHolder.value, onImported: onImported)
    }
}

private struct IngestBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: IngestViewState
    var onImported: () -> Void

    private var classification: ClassificationOutcome? {
        ui.textInput.trimmingCharacters(in: .whitespacesAndNewlines).count >= 3
            ? store.previewClassify(ui.textInput)
            : nil
    }

    private var placement: DatePlacementResult? {
        ui.textInput.trimmingCharacters(in: .whitespacesAndNewlines).count >= 3
            ? store.previewPlacement(ui.textInput)
            : nil
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Ingest media & external thoughts")
                    .font(.system(.title2, design: .serif))
                    .foregroundStyle(ScatterTheme.ink)
                Text("Drop a physical notebook photo or video, paste from clipboard (image or AI-extracted text), and ScatterMaster will extract text, resolve dates mentioned, and place the thought among existing notes.")
                    .font(.subheadline)
                    .foregroundStyle(ScatterTheme.graphite)

                VStack(spacing: 12) {
                    Image(systemName: "doc.viewfinder")
                        .font(.system(size: 28))
                        .foregroundStyle(ui.isTargeted ? ScatterTheme.ritualTeal : ScatterTheme.indigo)
                    Text(ui.isTargeted ? "Drop photo or video to extract" : "Drop a notebook photo or video here")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)
                    HStack(spacing: 10) {
                        Button("Choose photo or video") {
                            ui.showFileImporter = true
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)

                        Button("Paste from clipboard") {
                            pasteFromClipboard()
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 24)
                .background(ui.isTargeted ? ScatterTheme.ritualTint : ScatterTheme.sheet)
                .overlay(
                    RoundedRectangle(cornerRadius: 12)
                        .strokeBorder(
                            ui.isTargeted ? ScatterTheme.ritualTeal : ScatterTheme.hairline,
                            style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])
                        )
                )
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .onDrop(of: [.fileURL, .image], isTargeted: $ui.isTargeted) { providers in
                    handleDrop(providers: providers)
                }
                .fileImporter(
                    isPresented: $ui.showFileImporter,
                    allowedContentTypes: [.image, .movie, .mpeg4Movie, .quickTimeMovie, .text],
                    allowsMultipleSelection: false
                ) { result in
                    if case let .success(urls) = result, let url = urls.first {
                        Task { await processFileUrl(url) }
                    }
                }

                if ui.isExtracting {
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.small)
                        Text("Extracting text and media timestamps...")
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                }

                if let engineLabel = ui.engineLabel {
                    Text("\(engineLabel)  \(ui.mediaSummary ?? "")")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(ScatterTheme.indigo)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(ScatterTheme.inset)
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                }

                TextEditor(text: $ui.textInput)
                    .font(.body)
                    .scrollContentBackground(.hidden)
                    .padding(10)
                    .frame(minHeight: 130)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 10))

                if let cls = classification, let plc = placement {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("AI date & thought-space placement", systemImage: "sparkles")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(ScatterTheme.indigo)

                        Text(plc.dateResolutionSummary)
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.ink)
                        Text(plc.placementSummary)
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)

                        HStack(spacing: 10) {
                            ForEach(BucketType.allCases, id: \.self) { bucket in
                                let active = (ui.bucketOverride ?? cls.bucket) == bucket
                                Button {
                                    ui.bucketOverride = bucket
                                } label: {
                                    Text(bucket.displayName)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 8)
                                        .background(
                                            active
                                                ? (bucket == .dailyRitual ? ScatterTheme.ritualTint : ScatterTheme.rewardTint)
                                                : ScatterTheme.sheet
                                        )
                                        .foregroundStyle(
                                            active
                                                ? (bucket == .dailyRitual ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)
                                                : ScatterTheme.graphite
                                        )
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 8)
                                                .stroke(
                                                    active
                                                        ? (bucket == .dailyRitual ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)
                                                        : ScatterTheme.hairline,
                                                    lineWidth: 1
                                                )
                                        )
                                        .clipShape(RoundedRectangle(cornerRadius: 8))
                                }
                                .buttonStyle(.plain)
                            }
                        }

                        Text("Signals: \(cls.matchedSignals.joined(separator: ", "))")
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    .padding(14)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }

                HStack {
                    Spacer()
                    Button("Import into thought space") {
                        Task {
                            await store.captureThought(
                                rawText: ui.textInput,
                                source: ui.source,
                                bucketOverride: ui.bucketOverride,
                                resolveDatesAndPlacement: true,
                                mediaSummary: ui.mediaSummary
                            )
                            ui.textInput = ""
                            ui.mediaSummary = nil
                            ui.engineLabel = nil
                            ui.bucketOverride = nil
                            onImported()
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.indigo)
                    .disabled(ui.textInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || ui.isExtracting)
                }
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
    }

    private func pasteFromClipboard() {
        let pb = NSPasteboard.general
        if let images = pb.readObjects(forClasses: [NSImage.self]) as? [NSImage], let img = images.first {
            Task {
                ui.isExtracting = true
                let res = await MacMediaIngestion.extractFromNSImage(
                    image: img,
                    geminiApiKey: store.geminiApiKey,
                    geminiModel: store.geminiModel
                )
                ui.textInput = res.extractedText
                ui.source = res.source
                ui.mediaSummary = res.mediaSummary
                ui.engineLabel = res.engineLabel
                ui.isExtracting = false
            }
        } else if let str = pb.string(forType: .string), !str.isEmpty {
            ui.textInput = str
            ui.source = .externalImport
            ui.mediaSummary = "Clipboard paste (\(str.count) chars)"
            ui.engineLabel = "Pasted external text"
        }
    }

    private func handleDrop(providers: [NSItemProvider]) -> Bool {
        guard let provider = providers.first else { return false }
        if provider.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier) {
            provider.loadItem(forTypeIdentifier: UTType.fileURL.identifier, options: nil) { item, _ in
                guard let data = item as? Data, let url = URL(dataRepresentation: data, relativeTo: nil) else { return }
                Task { @MainActor in
                    await processFileUrl(url)
                }
            }
            return true
        }
        return false
    }

    private func processFileUrl(_ url: URL) async {
        ui.isExtracting = true
        let ext = url.pathExtension.lowercased()
        let videoExts = ["mp4", "mov", "m4v"]
        let textExts = ["txt", "md"]
        if videoExts.contains(ext) {
            let res = await MacMediaIngestion.extractFromVideo(
                url: url,
                geminiApiKey: store.geminiApiKey,
                geminiModel: store.geminiModel
            )
            ui.textInput = res.extractedText
            ui.source = res.source
            ui.mediaSummary = res.mediaSummary
            ui.engineLabel = res.engineLabel
        } else if textExts.contains(ext), let contents = try? String(contentsOf: url, encoding: .utf8) {
            ui.textInput = contents
            ui.source = .externalImport
            ui.mediaSummary = "Imported file \(url.lastPathComponent)"
            ui.engineLabel = "Text file import"
        } else {
            let res = await MacMediaIngestion.extractFromImage(
                url: url,
                geminiApiKey: store.geminiApiKey,
                geminiModel: store.geminiModel
            )
            ui.textInput = res.extractedText
            ui.source = res.source
            ui.mediaSummary = res.mediaSummary
            ui.engineLabel = res.engineLabel
        }
        ui.isExtracting = false
    }
}
