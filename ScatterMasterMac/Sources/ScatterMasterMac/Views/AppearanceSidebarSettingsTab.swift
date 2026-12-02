import ScatterMasterCore
import SwiftUI

struct AppearanceSidebarSettingsTab: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: SyncSettingsState

    var body: some View {
        Form {
            Section("Theme") {
                Picker("Appearance", selection: $store.themePreference) {
                    ForEach(ThemePreference.allCases, id: \.self) { pref in
                        Text(pref.label).tag(pref)
                    }
                }
                .pickerStyle(.segmented)
                .onChange(of: store.themePreference) { _, nextTheme in
                    store.setTheme(nextTheme)
                }
            }

            Section("macOS Dictation Workflow") {
                LabeledContent("Recommended Voice Input") {
                    Text("Spokenly · NVIDIA Parakeet (Apple Silicon)")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(ScatterTheme.ritualTeal)
                }
                Text("Press ⌘N to open the Thought Recording Studio or dictate directly into the Thought Stream composer using Spokenly. On-device Wake Phrases live strictly on Android.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Section("Sidebar Navigation") {
                Toggle("Show bucket counts in sidebar", isOn: $store.showSidebarBucketCounts)
                    .onChange(of: store.showSidebarBucketCounts) { _, enabled in
                        store.setShowSidebarBucketCounts(enabled)
                    }
                Text("Displays All, Rituals, Rewards, Ideas, Gratitude, and Others counts below Workspace.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .formStyle(.grouped)
    }
}
