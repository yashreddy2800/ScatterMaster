import AppKit
import ScatterMasterCore
import SwiftUI

struct SyncAccountSettingsTab: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: SyncSettingsState

    var body: some View {
        Form {
            Section("Hands-Free Wi-Fi Peer Sync (Zero OAuth Setup)") {
                LabeledContent("Mac Peer Server") {
                    Text(store.lanSyncStatus)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(store.localLanUrl.isEmpty ? Color.secondary : ScatterTheme.ritualTeal)
                }

                if !store.localLanUrl.isEmpty {
                    LabeledContent("Peer Address") {
                        HStack {
                            Text(store.localLanUrl)
                                .font(.caption.monospaced())
                                .textSelection(.enabled)
                            Button("Copy") {
                                store.copyToClipboard(store.localLanUrl, status: "Copied Mac Wi-Fi address")
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                    }
                }

                LabeledContent("Android Peers") {
                    if store.discoveredAndroidPeers.isEmpty {
                        Text("Scanning local Wi-Fi (_scattermaster-android._tcp)…")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    } else {
                        Text("Connected: \(store.discoveredAndroidPeers.joined(separator: ", "))")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(ScatterTheme.ritualTeal)
                    }
                }

                Text("Open ScatterMaster on your Android phone on the same Wi-Fi → Settings → Synchronization. Android auto-discovers this MacBook cleanly with zero IP typing.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Section("Google Account Synchronization (Cloud AppData)") {
                Text("Connect your Google account so Android and Mac stay synced anywhere over Google Drive's private AppData folder.")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                if let tokens = store.googleTokens {
                    LabeledContent("Connected Account") {
                        HStack {
                            Label(tokens.email.isEmpty ? "Connected" : tokens.email, systemImage: "checkmark.icloud.fill")
                                .foregroundStyle(ScatterTheme.ritualTeal)
                            Button("Sign out", role: .destructive) {
                                store.signOutGoogle()
                            }
                        }
                    }

                    LabeledContent("Status") {
                        Text(store.lastSyncStatus)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }

                    HStack {
                        Spacer()
                        Button(store.isSyncing ? "Syncing…" : "Sync Drive Now") {
                            Task { await store.syncNow() }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.ritualTeal)
                        .disabled(store.isSyncing)
                    }
                } else {
                    LabeledContent("Account") {
                        Text(store.googleClientId.trimmingCharacters(in: .whitespaces).isEmpty ? "Paste Desktop Client ID below first" : "Ready to connect")
                            .foregroundStyle(.secondary)
                    }

                    HStack {
                        Link(
                            "Open Google Cloud Credentials",
                            destination: URL(string: "https://console.cloud.google.com/apis/credentials")!
                        )
                        .font(.caption)

                        Spacer()

                        Button(store.isSyncing ? "Authorizing in browser…" : "Continue with Google") {
                            let cleanId = ui.googleClientId.trimmingCharacters(in: .whitespacesAndNewlines)
                            if cleanId.isEmpty {
                                ui.showCustomClientId = true
                                store.statusMessage = "Paste your Google Cloud Desktop OAuth Client ID below first"
                            } else {
                                store.saveSettings(
                                    geminiKey: ui.aiKey,
                                    geminiModel: store.geminiModel,
                                    googleClientId: cleanId,
                                    googleClientSecret: ui.googleClientSecret,
                                    defaultPage: ""
                                )
                                Task { await store.connectGoogleAccount() }
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .disabled(store.isSyncing)
                    }
                }

                DisclosureGroup("Desktop OAuth Client Credentials", isExpanded: $ui.showCustomClientId) {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("Desktop OAuth Client ID (...apps.googleusercontent.com)", text: $ui.googleClientId)
                            .textFieldStyle(.roundedBorder)
                        SecureField("Desktop Client Secret (optional if PKCE works without secret)", text: $ui.googleClientSecret)
                            .textFieldStyle(.roundedBorder)
                        Text("Create a 'Desktop app' OAuth Client ID inside the same Google Cloud project as your Android app. Secret is stored in macOS Keychain.")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                        Button("Save Credentials") {
                            store.saveSettings(
                                geminiKey: ui.aiKey,
                                geminiModel: store.geminiModel,
                                googleClientId: ui.googleClientId,
                                googleClientSecret: ui.googleClientSecret,
                                defaultPage: ""
                            )
                        }
                        .buttonStyle(.bordered)
                    }
                    .padding(.top, 4)
                }
            }
        }
        .formStyle(.grouped)
    }
}
