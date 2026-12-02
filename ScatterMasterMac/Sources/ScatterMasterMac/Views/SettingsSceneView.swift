import Observation
import ScatterMasterCore
import SwiftUI

/// Native macOS Settings (`Cmd+,`) multi-pane scene adhering to Apple HIG and SwiftUI `Tab`.
struct SettingsSceneView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(SyncSettingsState())

    private var ui: SyncSettingsState { uiHolder.value }

    var body: some View {
        TabView {
            Tab("Sync & Account", systemImage: "icloud") {
                SyncAccountSettingsTab(store: store, ui: ui)
            }

            Tab("AI & Prompt", systemImage: "sparkles") {
                AiDecisionPromptSettingsTab(store: store, ui: ui)
            }

            Tab("Appearance & Dictation", systemImage: "paintbrush") {
                AppearanceSidebarSettingsTab(store: store, ui: ui)
            }
        }
        .scenePadding()
        .frame(width: 680, height: 620)
        .onAppear { syncFromStore() }
    }

    private func syncFromStore() {
        ui.aiKey = store.geminiApiKey
        ui.googleClientId = store.googleClientId
        ui.googleClientSecret = store.googleClientSecret
        ui.rewordingEnabled = store.rewordingEnabled
        ui.rewordingCustomPrompt = store.rewordingCustomPrompt
        ui.promptDraft = store.promptSettings
        ui.showCustomClientId = store.googleClientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}
