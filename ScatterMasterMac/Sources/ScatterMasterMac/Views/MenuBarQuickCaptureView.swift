import ScatterMasterCore
import SwiftUI

struct MenuBarQuickCaptureView: View {
    @Bindable var store: ScatterStore
    @Bindable var menuState: MenuQuickState

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                ScatterBrandMark(size: 18)
                Text("Quick scatterfocus capture")
                    .font(.headline)
            }
            TextField("Jot a thought…", text: $menuState.text, axis: .vertical)
                .lineLimit(2...4)
                .textFieldStyle(.roundedBorder)
            HStack {
                Button("Save") {
                    let txt = menuState.text.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !txt.isEmpty else { return }
                    menuState.text = ""
                    Task { await store.captureThought(rawText: txt, source: .macDesktop) }
                }
                .buttonStyle(.borderedProminent)
                .tint(ScatterTheme.indigo)
                .disabled(menuState.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                Spacer()

                if store.googleTokens != nil {
                    Button(store.isSyncing ? "Syncing…" : "Sync") {
                        Task { await store.syncNow() }
                    }
                    .disabled(store.isSyncing)
                }
            }
        }
        .padding(14)
        .frame(width: 290)
    }
}
