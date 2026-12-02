import Observation
import ScatterMasterCore
import SwiftUI

@main
struct ScatterMasterMacApp: App {
    @StateObject private var storeHolder = ObservableBox(ScatterStore())
    @StateObject private var workspaceHolder = ObservableBox(MainWorkspaceState())
    @StateObject private var menuHolder = ObservableBox(MenuQuickState())

    private var store: ScatterStore { storeHolder.value }
    private var workspace: MainWorkspaceState { workspaceHolder.value }
    private var menuState: MenuQuickState { menuHolder.value }

    var body: some Scene {
        WindowGroup {
            ContentView(store: store, ui: workspace)
                .preferredColorScheme(store.themePreference.colorScheme)
                .frame(minWidth: 980, minHeight: 640)
        }
        .defaultSize(width: 1180, height: 740)
        .windowToolbarStyle(.unified)
        .commands {
            CommandGroup(replacing: .importExport) {
                Button("Import Native JSON…") {
                    workspace.showJsonImporter = true
                }
                .keyboardShortcut("o", modifiers: .command)

                Button("Export Native JSON…") {
                    workspace.showJsonExporter = true
                }
                .keyboardShortcut("e", modifiers: .command)
                .disabled(store.entries.isEmpty && store.rituals.isEmpty && store.rewards.isEmpty)
            }

            CommandMenu("ScatterMaster") {
                Button("New Thought Studio…") {
                    workspace.showNewThoughtStudio = true
                }
                .keyboardShortcut("n", modifiers: .command)

                Button("Sync Google Drive Now") {
                    Task { await store.syncNow() }
                }
                .keyboardShortcut("r", modifiers: .command)
                .disabled(store.googleTokens == nil || store.isSyncing)

                Button("Re-analyze Pending Notes") {
                    Task { await store.reclassifyPendingEntries() }
                }
                .disabled(!store.aiVerified)

                Divider()

                Button("Copy All Captured Notes") {
                    let text = store.formatNotesForCopy(store.capturesWithTraces, includeReasoning: false)
                    store.copyToClipboard(text, status: "Copied \(store.entries.count) notes to clipboard")
                }
                .keyboardShortcut("c", modifiers: [.command, .shift])
                .disabled(store.entries.isEmpty)
            }
        }

        Settings {
            SettingsSceneView(store: store)
                .preferredColorScheme(store.themePreference.colorScheme)
        }

        MenuBarExtra("ScatterMaster", systemImage: "note.text.badge.plus") {
            MenuBarQuickCaptureView(store: store, menuState: menuState)
                .preferredColorScheme(store.themePreference.colorScheme)
        }
        .menuBarExtraStyle(.window)
    }
}
