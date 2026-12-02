import ScatterMasterCore
import SwiftUI
import UniformTypeIdentifiers

struct ExportView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(ExportState())

    private var ui: ExportState { uiHolder.value }

    private var filteredItems: [CaptureWithTrace] {
        NotebookBridgeExporter.filterForExport(
            items: store.capturesWithTraces,
            preset: ui.selectedPreset,
            customStart: ui.customStartDate,
            customEnd: ui.customEndDate,
            bucketFilter: ui.bucketFilter
        )
    }

    private var exportContent: String {
        NotebookBridgeExporter.export(
            format: ui.selectedFormat,
            items: filteredItems,
            rituals: store.rituals,
            checkIns: store.checkIns,
            rewards: store.rewards,
            includeTracesInMarkdown: ui.includeTraces
        )
    }

    private var activeRangeSummary: String {
        let range = NotebookBridgeExporter.resolveDateRange(
            preset: ui.selectedPreset,
            customStart: ui.customStartDate,
            customEnd: ui.customEndDate
        )
        if let s = range.startIso, let e = range.endIso {
            return s == e ? s : "\(s) → \(e)"
        }
        return "All dates"
    }

    private var exporterContentType: UTType {
        switch ui.selectedFormat {
        case .fullJson: .json
        case .csvSpreadsheet: .commaSeparatedText
        default: .plainText
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Export & Backup")
                        .font(.system(.title2, design: .serif))
                        .foregroundStyle(ScatterTheme.ink)
                    Text("Filter captures by exact date preset or custom range, pick a format, and copy, share, or save cleanly.")
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)
                }

                // 1. Exact ordered date range presets
                VStack(alignment: .leading, spacing: 10) {
                    Text("Date Range")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)

                    HStack(spacing: 6) {
                        ForEach(ExportDatePreset.allCases) { preset in
                            let selected = ui.selectedPreset == preset
                            Button {
                                ui.selectedPreset = preset
                            } label: {
                                Text(preset.rawValue)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(selected ? .white : ScatterTheme.ink)
                                    .padding(.horizontal, 11)
                                    .padding(.vertical, 6)
                                    .background(selected ? ScatterTheme.indigo : ScatterTheme.inset)
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    if ui.selectedPreset == .customRange {
                        HStack(spacing: 16) {
                            DatePicker("Start", selection: Binding(
                                get: { ui.customStartDate },
                                set: { ui.customStartDate = $0 }
                            ), displayedComponents: .date)
                            DatePicker("End", selection: Binding(
                                get: { ui.customEndDate },
                                set: { ui.customEndDate = $0 }
                            ), displayedComponents: .date)
                        }
                        .datePickerStyle(.field)
                    }

                    Text("Selected range: \(activeRangeSummary) · \(filteredItems.count) of \(store.entries.count) thoughts match")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(ScatterTheme.ritualTeal)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(.rect(cornerRadius: 12))

                // 2. Bucket & Format options
                VStack(alignment: .leading, spacing: 12) {
                    Text("Category Filter & Export Format")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)

                    HStack(spacing: 6) {
                        bucketChip("All Buckets", bucket: nil)
                        ForEach(BucketType.allCases, id: \.self) { bucket in
                            bucketChip(bucket.shortLabel, bucket: bucket)
                        }
                    }

                    HStack(spacing: 12) {
                        Picker("Format", selection: Binding(
                            get: { ui.selectedFormat },
                            set: { ui.selectedFormat = $0 }
                        )) {
                            ForEach(NotebookExportFormat.allCases, id: \.self) { fmt in
                                Text(fmt.rawValue).tag(fmt)
                            }
                        }
                        .frame(maxWidth: 320)

                        Toggle("Include AI traces & word spans", isOn: Binding(
                            get: { ui.includeTraces },
                            set: { ui.includeTraces = $0 }
                        ))
                        .toggleStyle(.checkbox)
                    }

                    HStack(spacing: 10) {
                        Button {
                            store.copyToClipboard(exportContent, status: "Copied \(ui.selectedFormat.rawValue) (\(filteredItems.count) thoughts)")
                        } label: {
                            Label("Copy", systemImage: "doc.on.doc")
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)

                        ShareLink(
                            item: exportContent,
                            preview: SharePreview("ScatterMaster Export (.\(ui.selectedFormat.fileExtension))")
                        ) {
                            Label("Share", systemImage: "square.and.arrow.up")
                        }
                        .buttonStyle(.bordered)

                        Button {
                            ui.showFileExporter = true
                        } label: {
                            Label("Save .\(ui.selectedFormat.fileExtension)", systemImage: "square.and.arrow.down")
                        }
                        .buttonStyle(.bordered)

                        Spacer()

                        Button {
                            ui.showFileImporter = true
                        } label: {
                            Label("Import .json", systemImage: "tray.and.arrow.down")
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(.rect(cornerRadius: 12))

                // 3. Preview
                VStack(alignment: .leading, spacing: 8) {
                    Text("Live Preview (first 3,500 chars)")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(ScatterTheme.graphite)
                    Text(String(exportContent.prefix(3500)))
                        .font(.system(.caption, design: .monospaced))
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(.rect(cornerRadius: 12))
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
        .fileExporter(
            isPresented: Binding(get: { ui.showFileExporter }, set: { ui.showFileExporter = $0 }),
            document: ScatterExportDocument(content: exportContent),
            contentType: exporterContentType,
            defaultFilename: "scattermaster-export"
        ) { result in
            switch result {
            case .success:
                store.statusMessage = "Saved .\(ui.selectedFormat.fileExtension) export"
            case let .failure(err):
                store.statusMessage = "Export failed: \(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: Binding(get: { ui.showFileImporter }, set: { ui.showFileImporter = $0 }),
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            if case let .success(urls) = result, let url = urls.first {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                do {
                    let data = try Data(contentsOf: url)
                    let count = try store.importNativeJson(from: data)
                    store.statusMessage = "Imported \(count) items cleanly from JSON"
                } catch {
                    store.statusMessage = "Import failed: \(error.localizedDescription)"
                }
            }
        }
    }

    @ViewBuilder
    private func bucketChip(_ label: String, bucket: BucketType?) -> some View {
        let selected = ui.bucketFilter == bucket
        Button {
            ui.bucketFilter = bucket
        } label: {
            Text(label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(selected ? .white : ScatterTheme.ink)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(selected ? (bucket.map { ScatterTheme.accent(for: $0) } ?? ScatterTheme.indigo) : ScatterTheme.inset)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
