import ScatterMasterCore
import SwiftUI

/// Sheet wrapper retained if invoked programmatically without `Cmd+,`.
struct SyncSettingsView: View {
    @Bindable var store: ScatterStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text("ScatterMaster Settings")
                    .font(.system(.title3, design: .serif))
                Spacer()
                Button("Done") { dismiss() }
                    .buttonStyle(.borderedProminent)
                    .tint(ScatterTheme.indigo)
            }
            .padding(.horizontal, 20)
            .padding(.top, 16)
            .padding(.bottom, 8)

            SettingsSceneView(store: store)
        }
        .background(ScatterTheme.canvas)
    }
}
