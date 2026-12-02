import AppKit
import Observation
import ScatterMasterCore
import SwiftUI

@Observable
final class RhythmBridgeState {
    var selectedFormat: NotebookExportFormat = .plainTextDigest
    var includeTraces = true
    var pageInput = ""
}

struct RhythmBridgeView: View {
    @ObservedObject var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(RhythmBridgeState())

    var body: some View {
        RhythmBridgeBodyView(store: store, ui: uiHolder.value)
    }
}

private struct RhythmBridgeBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: RhythmBridgeState

    private var exportPreview: String {
        NotebookBridgeExporter.export(
            format: ui.selectedFormat,
            items: store.capturesWithTraces,
            rituals: store.rituals,
            checkIns: store.checkIns,
            rewards: store.rewards,
            includeTracesInMarkdown: ui.includeTraces
        )
    }

    var body: some View {
        let analytics = store.analytics
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Time rhythm & notebook bridge")
                    .font(.system(.title2, design: .serif))
                    .foregroundStyle(ScatterTheme.ink)

                HStack(spacing: 12) {
                    metricBox("Total captures", "\(analytics.totalCaptures)")
                    metricBox("Peak window", analytics.peakTimeBlock?.label ?? "None")
                    metricBox("Pending notebook", "\(analytics.pendingNotebookCount)")
                }

                VStack(alignment: .leading, spacing: 8) {
                    Text("24-hour capture distribution (Teal = Ritual, Brass = Reward)")
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)
                    Canvas { ctx, size in
                        let maxVal = max(1, analytics.hourlyStats.map(\.total).max() ?? 1)
                        let slot = size.width / 24.0
                        let barW = max(3, slot * 0.65)
                        let base = size.height - 2
                        for stat in analytics.hourlyStats {
                            let x = CGFloat(stat.hour) * slot + (slot - barW) / 2
                            if stat.total == 0 {
                                ctx.fill(Path(CGRect(x: x, y: base - 3, width: barW, height: 3)), with: .color(ScatterTheme.inset))
                            } else {
                                let totalH = CGFloat(stat.total) / CGFloat(maxVal) * (base - 6)
                                let ritualH = totalH * (CGFloat(stat.ritualCount) / CGFloat(stat.total))
                                let rewardH = totalH - ritualH
                                if ritualH > 0 {
                                    ctx.fill(Path(CGRect(x: x, y: base - ritualH, width: barW, height: ritualH)), with: .color(ScatterTheme.ritualTeal))
                                }
                                if rewardH > 0 {
                                    ctx.fill(Path(CGRect(x: x, y: base - ritualH - rewardH, width: barW, height: rewardH)), with: .color(ScatterTheme.rewardBrass))
                                }
                            }
                        }
                    }
                    .frame(height: 90)
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))

                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Label("AI pattern synthesis", systemImage: "sparkles")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.indigo)
                        Spacer()
                        Button(store.isSynthesizing ? "Synthesizing..." : "Synthesize") {
                            Task { await store.runSynthesis() }
                        }
                        .disabled(store.isSynthesizing)
                    }
                    if let report = store.synthesisReport {
                        Text(report.headline).foregroundStyle(ScatterTheme.ink)
                        Text(report.timePatternInsight).font(.caption).foregroundStyle(ScatterTheme.graphite)
                        ForEach(report.suggestedActions, id: \.self) { action in
                            Text("- \(action)").font(.subheadline).foregroundStyle(ScatterTheme.graphite)
                        }
                    } else {
                        Text("Click Synthesize to surface recurring scatterfocus themes and promotion candidates.")
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))

                VStack(alignment: .leading, spacing: 10) {
                    Text("Physical notebook reconciliation & export")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)

                    TextField("Notebook page ref (e.g. p. 20)", text: $ui.pageInput)
                        .textFieldStyle(.roundedBorder)
                        .onAppear {
                            if ui.pageInput.isEmpty { ui.pageInput = store.defaultNotebookPage }
                        }

                    ForEach(store.capturesWithTraces.filter { !$0.entry.syncedToNotebook }.prefix(5)) { item in
                        HStack {
                            Button {
                                store.toggleNotebookSync(entryId: item.entry.id, pageRef: ui.pageInput)
                            } label: {
                                Label(item.entry.rawText, systemImage: "circle")
                                    .lineLimit(1)
                            }
                            .buttonStyle(.plain)
                            Spacer()
                            Text(item.entry.localDate)
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(ScatterTheme.graphite)
                        }
                    }

                    Picker("Format", selection: $ui.selectedFormat) {
                        ForEach(NotebookExportFormat.allCases, id: \.self) { fmt in
                            Text(fmt.rawValue).tag(fmt)
                        }
                    }
                    .pickerStyle(.segmented)

                    if ui.selectedFormat == .structuredMarkdown {
                        Toggle("Include AI classification trace reasoning", isOn: $ui.includeTraces)
                    }

                    Text(String(exportPreview.prefix(480)))
                        .font(.caption.monospaced())
                        .foregroundStyle(ScatterTheme.graphite)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background(ScatterTheme.canvas)
                        .clipShape(RoundedRectangle(cornerRadius: 8))

                    HStack {
                        Button("Copy to clipboard") {
                            NSPasteboard.general.clearContents()
                            NSPasteboard.general.setString(exportPreview, forType: .string)
                            store.statusMessage = "Copied export to clipboard"
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)

                        Button("Save file...") {
                            let panel = NSSavePanel()
                            panel.nameFieldStringValue = "scattermaster-export.\(ui.selectedFormat.fileExtension)"
                            if panel.runModal() == .OK, let url = panel.url {
                                try? exportPreview.write(to: url, atomically: true, encoding: .utf8)
                            }
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
    }

    private func metricBox(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(.headline).foregroundStyle(ScatterTheme.ink)
            Text(label).font(.caption).foregroundStyle(ScatterTheme.graphite)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(ScatterTheme.sheet)
        .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}
