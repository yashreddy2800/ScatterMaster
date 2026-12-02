import ScatterMasterCore
import SwiftUI

struct StreamCenterPane: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: MainWorkspaceState
    let filteredItems: [CaptureWithTrace]

    var body: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 8) {
                    TextField("Jot or dictate via Spokenly (Parakeet) — rituals, rewards, ideas, gratitude…", text: $ui.quickText, axis: .vertical)
                        .lineLimit(1...4)
                        .textFieldStyle(.roundedBorder)
                        .onSubmit { submitQuickThought() }

                    Button("Save") { submitQuickThought() }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .disabled(ui.quickText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                    Button {
                        ui.showNewThoughtStudio = true
                    } label: {
                        Label("Studio", systemImage: "square.and.pencil")
                    }
                    .buttonStyle(.bordered)
                    .help("Open Thought Recording Studio (⌘N)")
                }

                if let structuredBatch = StructuredPhysicalNoteParser.parseIfStructured(ui.quickText) {
                    let dateCount = Set(structuredBatch.map(\.localDate)).count
                    HStack(spacing: 6) {
                        Image(systemName: "list.bullet.rectangle.portrait")
                            .foregroundStyle(ScatterTheme.ritualTeal)
                        Text("Physical note batch · \(structuredBatch.count) thoughts across \(dateCount) date(s) (time unclassified)")
                            .lineLimit(1)
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(ScatterTheme.ritualTeal)
                } else if ui.quickText.trimmingCharacters(in: .whitespacesAndNewlines).count >= 3 {
                    let preview = store.previewClassify(ui.quickText)
                    let previewBuckets = preview.assignedBuckets.map(\.shortLabel).joined(separator: " + ")
                    HStack(spacing: 6) {
                        Image(systemName: "sparkles")
                            .foregroundStyle(ScatterTheme.indigo)
                        Text("Live judgment: \(previewBuckets) (\(Int(preview.confidence * 100))%) — \(preview.matchedSignals.joined(separator: ", "))")
                            .lineLimit(1)
                    }
                    .font(.caption)
                    .foregroundStyle(ScatterTheme.graphite)
                }

                HStack(spacing: 8) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            filterPill(label: "All", count: store.bucketCount(for: nil), filter: nil, tint: ScatterTheme.indigo)
                            ForEach(BucketType.allCases, id: \.self) { bucket in
                                filterPill(
                                    label: bucket.shortLabel,
                                    count: store.bucketCount(for: bucket),
                                    filter: bucket,
                                    tint: ScatterTheme.accent(for: bucket)
                                )
                            }
                        }
                    }

                    if let msg = store.statusMessage {
                        Text(msg)
                            .font(.caption2.weight(.medium))
                            .foregroundStyle(ScatterTheme.ritualTeal)
                            .lineLimit(1)
                    }
                }
            }
            .padding(14)
            .background(ScatterTheme.sheet)

            Divider()

            if filteredItems.isEmpty {
                ContentUnavailableView {
                    Label(ui.searchText.isEmpty ? "No Thoughts Yet" : "No Matches", systemImage: "note.text")
                } description: {
                    Text(ui.searchText.isEmpty ? "Capture a quick thought above, or sync Google Drive / import a .json archive." : "Try clearing your search or switching category filters.")
                } actions: {
                    if ui.bucketFilter != nil || !ui.searchText.isEmpty {
                        Button("Clear Filters") {
                            ui.bucketFilter = nil
                            ui.searchText = ""
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ScatterTheme.canvas)
            } else {
                List(filteredItems, selection: $ui.selectedEntryId) { item in
                    ThoughtRowView(store: store, item: item) { entry in
                        ui.pendingDeleteEntry = entry
                    }
                    .tag(item.entry.id)
                }
                .listStyle(.inset)
            }
        }
        .background(ScatterTheme.canvas)
    }

    @ViewBuilder
    private func filterPill(label: String, count: Int, filter: BucketType?, tint: Color) -> some View {
        let selected = ui.bucketFilter == filter
        Button {
            withAnimation(.easeInOut(duration: 0.15)) {
                ui.bucketFilter = filter
            }
        } label: {
            Text("\(label) (\(count))")
                .font(.caption.weight(.semibold))
                .foregroundStyle(selected ? .white : tint)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(selected ? tint : ScatterTheme.inset)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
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
