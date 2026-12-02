import ScatterMasterCore
import SwiftUI

struct RitualCheckInRowView: View {
    @Bindable var store: ScatterStore
    let ritual: DailyRitual
    let todayIso: String
    var initialNote: String
    var onNoteChanged: (String) -> Void
    @StateObject private var noteHolder = ObservableBox(MenuQuickState())

    private var noteState: MenuQuickState { noteHolder.value }

    var body: some View {
        let current = store.checkIns.first { $0.ritualId == ritual.id && $0.dateIso == todayIso }
        VStack(alignment: .leading, spacing: 6) {
            Text(ritual.title).font(.headline)
            HStack {
                ForEach(RitualCheckStatus.allCases, id: \.self) { status in
                    Button(status.label) {
                        store.recordCheckIn(
                            ritual: ritual,
                            status: status,
                            note: noteState.text.isEmpty ? (current?.reflectionNote ?? "") : noteState.text
                        )
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(current?.status == status ? ScatterTheme.ritualTeal : ScatterTheme.inset)
                }
            }
            TextField("Optional 1-line reflection", text: Bindable(noteState).text)
                .textFieldStyle(.roundedBorder)
                .onChange(of: noteState.text) { _, newValue in
                    onNoteChanged(newValue)
                }
        }
        .padding(10)
        .background(ScatterTheme.sheet)
        .clipShape(.rect(cornerRadius: 8))
        .onAppear {
            if noteState.text.isEmpty {
                noteState.text = initialNote
            }
        }
    }
}
