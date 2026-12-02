import ScatterMasterCore
import SwiftUI
import UniformTypeIdentifiers

struct ContentView: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: MainWorkspaceState
    @Environment(\.openSettings) private var openSettings

    private var filteredItems: [CaptureWithTrace] {
        store.filteredCaptures(bucketFilter: ui.bucketFilter, searchText: ui.searchText)
    }

    private var selectedItem: CaptureWithTrace? {
        guard let selectedId = ui.selectedEntryId else { return filteredItems.first }
        return store.capturesWithTraces.first { $0.entry.id == selectedId } ?? filteredItems.first
    }

    var body: some View {
        NavigationSplitView {
            SidebarPane(store: store, ui: ui)
        } content: {
            switch ui.selectedSection {
            case .stream:
                StreamCenterPane(store: store, ui: ui, filteredItems: filteredItems)
            case .ingest:
                IngestView(store: store) {
                    ui.selectedSection = .stream
                }
            case .rituals:
                RitualsView(store: store)
            case .rewards:
                RewardsView(store: store)
            case .analytics:
                AnalyticsView(store: store)
            case .export:
                ExportView(store: store)
            }
        } detail: {
            if let item = selectedItem {
                TraceInspectorPane(
                    store: store,
                    item: item,
                    onSelectEntryId: { jumpId in
                        ui.selectedEntryId = jumpId
                    },
                    onRequestDelete: { entry in
                        ui.pendingDeleteEntry = entry
                    }
                )
            } else {
                ContentUnavailableView(
                    "Select a Thought",
                    systemImage: "sparkles.rectangle.stack",
                    description: Text("Choose a note from your stream to inspect its classification, word-span highlights, and cross-referenced timeline links.")
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ScatterTheme.canvas)
            }
        }
        .searchable(text: $ui.searchText, prompt: "Search thoughts, tags, or dates")
        .fileExporter(
            isPresented: $ui.showJsonExporter,
            document: ScatterExportDocument(content: store.exportFullJsonString()),
            contentType: .json,
            defaultFilename: "scattermaster-export"
        ) { result in
            switch result {
            case .success:
                store.statusMessage = "Exported native .json archive"
            case let .failure(err):
                store.statusMessage = "JSON export failed: \(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: $ui.showJsonImporter,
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
        .toolbar {
            ToolbarItemGroup {
                if ui.selectedSection == .stream && !filteredItems.isEmpty {
                    Button {
                        let text = store.formatNotesForCopy(filteredItems, includeReasoning: false)
                        store.copyToClipboard(text, status: "Copied \(filteredItems.count) filtered note(s)")
                    } label: {
                        Label("Copy Filtered (\(filteredItems.count))", systemImage: "doc.on.doc")
                    }
                    .help("Copy all currently filtered notes to clipboard")
                }

                Button {
                    ui.showNewThoughtStudio = true
                } label: {
                    Label("New Studio", systemImage: "square.and.pencil")
                }
                .help("Open Thought Recording Studio (⌘N)")

                Button {
                    ui.selectedSection = .ingest
                } label: {
                    Label("Ingest Media", systemImage: "doc.viewfinder")
                }

                Button {
                    ui.selectedSection = .export
                } label: {
                    Label("Export", systemImage: "square.and.arrow.up")
                }
                .help("Open Export Studio")

                if store.googleTokens != nil {
                    Button {
                        Task { await store.syncNow() }
                    } label: {
                        Label(store.isSyncing ? "Syncing…" : "Sync", systemImage: "arrow.triangle.2.circlepath")
                    }
                    .disabled(store.isSyncing)
                } else {
                    Button {
                        if store.googleClientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            openSettings()
                        } else {
                            Task { await store.connectGoogleAccount() }
                        }
                    } label: {
                        Label("Connect Google", systemImage: "icloud.and.arrow.up")
                    }
                    .disabled(store.isSyncing)
                }
            }
        }
        .sheet(isPresented: $ui.showNewThoughtStudio) {
            ThoughtStudioView(store: store)
        }
        .confirmationDialog(
            "Delete Thought?",
            isPresented: Binding(
                get: { ui.pendingDeleteEntry != nil },
                set: { if !$0 { ui.pendingDeleteEntry = nil } }
            ),
            titleVisibility: .visible,
            presenting: ui.pendingDeleteEntry
        ) { entry in
            Button("Delete Permanently", role: .destructive) {
                store.deleteEntry(entryId: entry.id)
                ui.pendingDeleteEntry = nil
            }
            Button("Cancel", role: .cancel) {
                ui.pendingDeleteEntry = nil
            }
        } message: { entry in
            Text("\"\(entry.rawText.prefix(120))\"\n\nThis removes this thought across synced devices.")
        }
    }
}
