import Observation
import ScatterMasterCore
import SwiftUI

enum MacNavSection: String, CaseIterable, Identifiable {
    case stream = "Thought Stream"
    case ingest = "Ingest & OCR"
    case rituals = "Daily Rituals"
    case rewards = "Milestone Rewards"
    case rhythm = "Rhythm & Bridge"

    var id: String { rawValue }

    var icon: String {
        switch self {
        case .stream: "note.text"
        case .ingest: "doc.viewfinder"
        case .rituals: "checkmark.circle"
        case .rewards: "gift"
        case .rhythm: "chart.bar"
        }
    }
}

@Observable
final class MainWorkspaceState {
    var selectedSection: MacNavSection = .stream
    var selectedEntryId: String? = nil
    var quickText: String = ""
    var searchText: String = ""
    var bucketFilter: BucketType? = nil
    var showSettings = false
}

struct ContentView: View {
    @ObservedObject var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(MainWorkspaceState())

    private var ui: MainWorkspaceState { uiHolder.value }

    private var filteredItems: [CaptureWithTrace] {
        store.capturesWithTraces.filter { item in
            let matchesBucket = ui.bucketFilter == nil || item.entry.bucket == ui.bucketFilter
            let q = ui.searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let matchesQuery = q.isEmpty ||
                item.entry.rawText.lowercased().contains(q) ||
                item.entry.tags.contains { $0.lowercased().contains(q) }
            return matchesBucket && matchesQuery
        }
    }

    private var selectedItem: CaptureWithTrace? {
        guard let selectedId = ui.selectedEntryId else { return filteredItems.first }
        return store.capturesWithTraces.first(where: { $0.entry.id == selectedId }) ?? filteredItems.first
    }

    var body: some View {
        ContentBodyView(
            store: store,
            ui: ui,
            filteredItems: filteredItems,
            selectedItem: selectedItem
        )
    }
}

final class ObservableBox<T>: ObservableObject {
    let value: T
    init(_ value: T) { self.value = value }
}

private struct ContentBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: MainWorkspaceState
    let filteredItems: [CaptureWithTrace]
    let selectedItem: CaptureWithTrace?

    var body: some View {
        NavigationSplitView {
            List(selection: $ui.selectedSection) {
                Section("Workspace") {
                    ForEach(MacNavSection.allCases) { section in
                        Label(section.rawValue, systemImage: section.icon)
                            .tag(section)
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                VStack(alignment: .leading, spacing: 10) {
                    Divider()
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Image(systemName: store.googleTokens != nil ? "icloud.fill" : "icloud")
                                .foregroundStyle(store.googleTokens != nil ? ScatterTheme.ritualTeal : ScatterTheme.graphite)
                            Text(store.googleTokens?.email ?? "Google Sync offline")
                                .font(.caption.weight(.medium))
                                .lineLimit(1)
                        }
                        Text(store.lastSyncStatus)
                            .font(.caption2)
                            .foregroundStyle(ScatterTheme.graphite)
                            .lineLimit(2)
                        HStack(spacing: 6) {
                            if store.googleTokens != nil {
                                Button(store.isSyncing ? "Syncing..." : "Sync") {
                                    Task { await store.syncNow() }
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }
                            Button("Setup") { ui.showSettings = true }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                        }
                    }

                    Picker(
                        "Theme",
                        selection: Binding(
                            get: { store.themePreference },
                            set: { store.setTheme($0) }
                        )
                    ) {
                        ForEach(ThemePreference.allCases, id: \.self) { pref in
                            Text(pref.label).tag(pref)
                        }
                    }
                    .pickerStyle(.segmented)
                }
                .padding(12)
                .background(ScatterTheme.sheet)
            }
            .navigationTitle("ScatterMaster")
        } content: {
            switch ui.selectedSection {
            case .stream:
                streamCenterPane
            case .ingest:
                IngestView(store: store) {
                    ui.selectedSection = .stream
                }
            case .rituals:
                RitualsView(store: store)
            case .rewards:
                RewardsView(store: store)
            case .rhythm:
                RhythmBridgeView(store: store)
            }
        } detail: {
            if let item = selectedItem {
                TraceInspectorPane(store: store, item: item) { jumpId in
                    ui.selectedEntryId = jumpId
                }
            } else {
                VStack(spacing: 8) {
                    Text("Select a thought to inspect its classification & date trace")
                        .foregroundStyle(ScatterTheme.graphite)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ScatterTheme.canvas)
            }
        }
        .toolbar {
            ToolbarItemGroup {
                Button {
                    ui.selectedSection = .ingest
                } label: {
                    Label("Ingest Media", systemImage: "doc.viewfinder")
                }
                Button {
                    ui.showSettings = true
                } label: {
                    Label("Sync & Settings", systemImage: "slider.horizontal.3")
                }
            }
        }
        .sheet(isPresented: $ui.showSettings) {
            SyncSettingsView(store: store)
        }
    }

    private var streamCenterPane: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    TextField("Jot a thought, 1% habit, or milestone reward...", text: $ui.quickText)
                        .textFieldStyle(.roundedBorder)
                        .onSubmit { submitQuickThought() }
                    Button("Save") { submitQuickThought() }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .disabled(ui.quickText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                if ui.quickText.trimmingCharacters(in: .whitespacesAndNewlines).count >= 3 {
                    let preview = store.previewClassify(ui.quickText)
                    Text("Live classification -> \(preview.bucket.displayName) (\(Int(preview.confidence * 100))%): \(preview.matchedSignals.joined(separator: ", "))")
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)
                }

                HStack(spacing: 8) {
                    TextField("Search thoughts or tags", text: $ui.searchText)
                        .textFieldStyle(.roundedBorder)
                    Picker("Bucket", selection: $ui.bucketFilter) {
                        Text("All").tag(BucketType?.none)
                        Text("Rituals").tag(BucketType?.some(.dailyRitual))
                        Text("Rewards").tag(BucketType?.some(.milestoneReward))
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 220)
                }
            }
            .padding(14)
            .background(ScatterTheme.sheet)

            Divider()

            List(filteredItems, selection: $ui.selectedEntryId) { item in
                let entry = item.entry
                let isRitual = entry.bucket == .dailyRitual
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("\(entry.localDate)  \(String(format: "%02d", entry.hourOfDay)):00")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(ScatterTheme.graphite)
                        Text(entry.bucket.displayName)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(isRitual ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(isRitual ? ScatterTheme.ritualTint : ScatterTheme.rewardTint)
                            .clipShape(RoundedRectangle(cornerRadius: 4))
                        Text("\(entry.source.displayName) · \(entry.deviceOrigin)")
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.graphite)
                        Spacer()
                        if entry.syncedToNotebook {
                            Text("Book \(entry.notebookPageRef ?? "synced")")
                                .font(.caption2)
                                .foregroundStyle(ScatterTheme.ritualTeal)
                        }
                    }
                    Text(entry.rawText)
                        .font(.body)
                        .foregroundStyle(ScatterTheme.ink)
                    if let reason = item.trace?.reasoningSummary {
                        Text(reason)
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                }
                .padding(.vertical, 6)
                .tag(entry.id)
            }
            .listStyle(.inset)
        }
        .background(ScatterTheme.canvas)
    }

    private func submitQuickThought() {
        let text = ui.quickText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        ui.quickText = ""
        Task {
            await store.captureThought(rawText: text, source: .macDesktop)
        }
    }
}

struct TraceInspectorPane: View {
    @ObservedObject var store: ScatterStore
    let item: CaptureWithTrace
    var onSelectEntryId: (String) -> Void = { _ in }

    var body: some View {
        let entry = item.entry
        let trace = item.trace
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Classification & placement trace")
                    .font(.system(.title3, design: .serif))
                    .foregroundStyle(ScatterTheme.ink)

                Text(entry.rawText)
                    .font(.body)
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 10))

                if let trace {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Why it landed in \(trace.finalBucket.displayName)")
                            .font(.headline)
                            .foregroundStyle(ScatterTheme.ink)
                        Text(trace.reasoningSummary)
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)

                        HStack {
                            Text("Ritual \(Int(trace.ritualScore * 100))%")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(ScatterTheme.ritualTeal)
                            Spacer()
                            Text("Reward \(Int(trace.rewardScore * 100))%")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(ScatterTheme.rewardBrass)
                        }
                        GeometryReader { geo in
                            let ratio = CGFloat(trace.ritualScore / max(0.01, trace.ritualScore + trace.rewardScore))
                            HStack(spacing: 0) {
                                Rectangle().fill(ScatterTheme.ritualTeal).frame(width: geo.size.width * ratio)
                                Rectangle().fill(ScatterTheme.rewardBrass)
                            }
                        }
                        .frame(height: 8)
                        .clipShape(RoundedRectangle(cornerRadius: 4))

                        Text("Matched signals: \(trace.matchedSignals.joined(separator: "; "))")
                            .font(.caption)
                            .foregroundStyle(ScatterTheme.ink)
                        Text("Engine: \(trace.engine) (\(trace.modelVersion)) · Confidence \(Int(trace.confidence * 100))%")
                            .font(.caption2)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    .padding(12)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 10))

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
                                            Text("\(linked.localDate) · \(linked.bucket.displayName)")
                                                .font(.caption2.weight(.semibold))
                                                .foregroundStyle(ScatterTheme.indigo)
                                            Text(linked.rawText)
                                                .font(.caption)
                                                .foregroundStyle(ScatterTheme.ink)
                                                .lineLimit(2)
                                        }
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(8)
                                        .background(ScatterTheme.sheet)
                                        .cornerRadius(6)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(12)
                        .background(ScatterTheme.inset)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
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
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                }

                let other: BucketType = entry.bucket == .dailyRitual ? .milestoneReward : .dailyRitual
                HStack(spacing: 8) {
                    Button("Move to \(other.displayName)") {
                        store.overrideBucket(entryId: entry.id, newBucket: other)
                    }
                    .buttonStyle(.bordered)

                    Button(entry.syncedToNotebook ? "Synced" : "Log to notebook") {
                        store.toggleNotebookSync(entryId: entry.id)
                    }
                    .buttonStyle(.bordered)

                    Button("Re-run AI judgment") {
                        Task { await store.reclassifyEntry(entryId: entry.id) }
                    }
                    .buttonStyle(.bordered)
                }

                if entry.bucket == .dailyRitual && entry.promotedRitualId == nil {
                    Button("Add to active Daily Rituals") {
                        store.promoteToRitual(entry: entry)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.ritualTeal)
                } else if entry.bucket == .milestoneReward && entry.promotedRewardId == nil {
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

                Button("Delete entry", role: .destructive) {
                    store.deleteEntry(entryId: entry.id)
                }
                .buttonStyle(.borderless)
            }
            .padding(20)
        }
        .background(ScatterTheme.canvas)
    }
}
