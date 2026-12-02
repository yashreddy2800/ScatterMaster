import Observation
import ScatterMasterCore
import SwiftUI

@Observable
final class SyncSettingsState {
    var geminiKey: String = ""
    var geminiModel: String = ""
    var googleClientId: String = ""
    var defaultPage: String = ""
}

struct SyncSettingsView: View {
    @ObservedObject var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(SyncSettingsState())

    var body: some View {
        SyncSettingsBodyView(store: store, ui: uiHolder.value)
    }
}

private struct SyncSettingsBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: SyncSettingsState
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack {
                    Text("Sync, AI & appearance")
                        .font(.system(.title2, design: .serif))
                        .foregroundStyle(ScatterTheme.ink)
                    Spacer()
                    Button("Done") {
                        store.saveSettings(
                            geminiKey: ui.geminiKey,
                            geminiModel: ui.geminiModel,
                            googleClientId: ui.googleClientId,
                            defaultPage: ui.defaultPage
                        )
                        dismiss()
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.indigo)
                }

                VStack(alignment: .leading, spacing: 8) {
                    Text("Appearance")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)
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
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))

                VStack(alignment: .leading, spacing: 10) {
                    Text("Google Account sync (OAuth 2.0 PKCE + Drive AppData)")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)
                    Text("Uses loopback OAuth (`127.0.0.1`) with Google Drive's hidden `appDataFolder` so your Android and macOS captures, timestamps, classification traces, rituals, and rewards stay synchronized.")
                        .font(.subheadline)
                        .foregroundStyle(ScatterTheme.graphite)

                    if let tokens = store.googleTokens {
                        HStack {
                            Label(tokens.email.isEmpty ? "Connected Google Account" : tokens.email, systemImage: "checkmark.icloud.fill")
                                .foregroundStyle(ScatterTheme.ritualTeal)
                            Spacer()
                            Button("Sign out") {
                                store.signOutGoogle()
                            }
                            .foregroundStyle(ScatterTheme.crimsonNote)
                        }
                    }

                    Text(store.lastSyncStatus)
                        .font(.caption)
                        .foregroundStyle(ScatterTheme.graphite)

                    TextField("Google OAuth Desktop Client ID", text: $ui.googleClientId)
                        .textFieldStyle(.roundedBorder)

                    HStack {
                        if store.googleTokens == nil {
                            Button(store.isSyncing ? "Authorizing..." : "Connect Google Account") {
                                store.saveSettings(
                                    geminiKey: ui.geminiKey,
                                    geminiModel: ui.geminiModel,
                                    googleClientId: ui.googleClientId,
                                    defaultPage: ui.defaultPage
                                )
                                Task { await store.connectGoogleAccount() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(ScatterTheme.indigo)
                            .disabled(ui.googleClientId.trimmingCharacters(in: .whitespaces).isEmpty || store.isSyncing)
                        } else {
                            Button(store.isSyncing ? "Syncing..." : "Sync now") {
                                store.saveSettings(
                                    geminiKey: ui.geminiKey,
                                    geminiModel: ui.geminiModel,
                                    googleClientId: ui.googleClientId,
                                    defaultPage: ui.defaultPage
                                )
                                Task { await store.syncNow() }
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(ScatterTheme.ritualTeal)
                            .disabled(store.isSyncing)
                        }
                    }
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))

                VStack(alignment: .leading, spacing: 10) {
                    Text("Native AI (Gemini Free Tier)")
                        .font(.headline)
                        .foregroundStyle(ScatterTheme.ink)
                    SecureField("Gemini API key (stored locally)", text: $ui.geminiKey)
                        .textFieldStyle(.roundedBorder)
                    TextField("Gemini model (e.g., gemini-2.5-flash)", text: $ui.geminiModel)
                        .textFieldStyle(.roundedBorder)
                    TextField("Default physical notebook page ref", text: $ui.defaultPage)
                        .textFieldStyle(.roundedBorder)
                }
                .padding(14)
                .background(ScatterTheme.sheet)
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                .clipShape(RoundedRectangle(cornerRadius: 10))
            }
            .padding(24)
        }
        .frame(minWidth: 520, minHeight: 540)
        .background(ScatterTheme.canvas)
        .onAppear {
            ui.geminiKey = store.geminiApiKey
            ui.geminiModel = store.geminiModel
            ui.googleClientId = store.googleClientId
            ui.defaultPage = store.defaultNotebookPage
        }
    }
}
