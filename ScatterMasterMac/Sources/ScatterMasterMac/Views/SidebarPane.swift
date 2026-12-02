import ScatterMasterCore
import SwiftUI

struct SidebarPane: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: MainWorkspaceState
    @Environment(\.openSettings) private var openSettings

    var body: some View {
        List(selection: $ui.selectedSection) {
            Section("Workspace") {
                ForEach(MacNavSection.allCases) { section in
                    Label(section.rawValue, systemImage: section.icon)
                        .tag(section)
                }
            }

            if store.showSidebarBucketCounts {
                Section("Categories") {
                    sidebarCategoryRow(label: "All", count: store.bucketCount(for: nil), filter: nil, tint: ScatterTheme.indigo)
                    ForEach(BucketType.allCases, id: \.self) { bucket in
                        sidebarCategoryRow(
                            label: bucket.shortLabel,
                            count: store.bucketCount(for: bucket),
                            filter: bucket,
                            tint: ScatterTheme.accent(for: bucket)
                        )
                    }
                }
            }
        }
        .listStyle(.sidebar)
        .safeAreaInset(edge: .top) {
            HStack(spacing: 10) {
                ScatterBrandMark(size: 26)
                VStack(alignment: .leading, spacing: 1) {
                    Text("ScatterMaster")
                        .font(.system(.subheadline, design: .serif).weight(.semibold))
                        .foregroundStyle(ScatterTheme.ink)
                    Text("\(store.entries.count) thoughts captured")
                        .font(.caption2)
                        .foregroundStyle(ScatterTheme.graphite)
                }
                Spacer()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
        .safeAreaInset(edge: .bottom) {
            VStack(alignment: .leading, spacing: 8) {
                Divider()
                HStack(spacing: 6) {
                    Image(systemName: store.googleTokens != nil ? "checkmark.icloud.fill" : "wifi")
                        .foregroundStyle((store.googleTokens != nil || !store.localLanUrl.isEmpty) ? ScatterTheme.ritualTeal : ScatterTheme.graphite)
                    Text(store.googleTokens?.email.isEmpty == false ? (store.googleTokens?.email ?? "") : store.lanSyncStatus)
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                }
                Text(store.lastSyncStatus)
                    .font(.caption2)
                    .foregroundStyle(ScatterTheme.graphite)
                    .lineLimit(2)

                HStack(spacing: 6) {
                    if store.googleTokens == nil {
                        Button("Connect Google") {
                            if store.googleClientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                openSettings()
                            } else {
                                Task { await store.connectGoogleAccount() }
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                        .controlSize(.small)
                        .disabled(store.isSyncing)
                    } else {
                        Button(store.isSyncing ? "Syncing…" : "Sync") {
                            Task { await store.syncNow() }
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                        .disabled(store.isSyncing)
                    }

                    SettingsLink {
                        Label("Settings", systemImage: "gear")
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                }
            }
            .padding(12)
            .background(.regularMaterial)
        }
        .navigationTitle("ScatterMaster")
    }

    @ViewBuilder
    private func sidebarCategoryRow(label: String, count: Int, filter: BucketType?, tint: Color) -> some View {
        let isActive = ui.selectedSection == .stream && ui.bucketFilter == filter
        Button {
            ui.selectedSection = .stream
            ui.bucketFilter = filter
        } label: {
            HStack(spacing: 8) {
                Circle()
                    .fill(tint)
                    .frame(width: 7, height: 7)
                Text(label)
                    .font(.subheadline.weight(isActive ? .semibold : .regular))
                    .foregroundStyle(isActive ? tint : ScatterTheme.ink)
                Spacer()
                Text("\(count)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(isActive ? tint : ScatterTheme.graphite)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
