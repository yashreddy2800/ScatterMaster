import Observation
import ScatterMasterCore
import SwiftUI

@Observable
final class MenuQuickState {
    var text: String = ""
}

@main
struct ScatterMasterMacApp: App {
    @StateObject private var store = ScatterStore()
    @Bindable private var menuState = MenuQuickState()

    var body: some Scene {
        WindowGroup {
            ContentView(store: store)
                .preferredColorScheme(store.themePreference.colorScheme)
                .frame(minWidth: 960, minHeight: 620)
        }

        MenuBarExtra("ScatterMaster", systemImage: "note.text.badge.plus") {
            VStack(alignment: .leading, spacing: 10) {
                Text("Quick scatterfocus capture")
                    .font(.headline)
                TextField("Jot a thought...", text: $menuState.text)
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
                    Spacer()
                    if store.googleTokens != nil {
                        Button("Sync") {
                            Task { await store.syncNow() }
                        }
                    }
                }
            }
            .padding(14)
            .frame(width: 280)
            .preferredColorScheme(store.themePreference.colorScheme)
        }
        .menuBarExtraStyle(.window)
    }
}
