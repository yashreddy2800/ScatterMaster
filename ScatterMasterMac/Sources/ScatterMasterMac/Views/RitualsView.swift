import ScatterMasterCore
import SwiftUI

struct RitualsView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(RitualsViewState())

    var body: some View {
        RitualsBodyView(store: store, ui: uiHolder.value)
    }
}

private struct RitualsBodyView: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: RitualsViewState

    private var todayIso: String {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Daily rituals & habits")
                            .font(.system(.title2, design: .serif))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("\(store.rituals.filter(\.isActive).count) active daily rituals")
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    Spacer()
                    Button("Daily check-in") { ui.showCheckIn = true }
                        .buttonStyle(.bordered)
                    Button("New ritual") { ui.showNewRitual.toggle() }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.ritualTeal)
                }

                if ui.showNewRitual {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("Ritual title (e.g. Walk 10 mins after waking)", text: $ui.newTitle)
                            .textFieldStyle(.roundedBorder)
                        TextField("Cue window (e.g. Morning 08:00)", text: $ui.newCue)
                            .textFieldStyle(.roundedBorder)
                        HStack {
                            Spacer()
                            Button("Cancel") { ui.showNewRitual = false }
                            Button("Save ritual") {
                                store.createRitual(title: ui.newTitle, cueWindow: ui.newCue)
                                ui.newTitle = ""
                                ui.newCue = ""
                                ui.showNewRitual = false
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(ScatterTheme.ritualTeal)
                            .disabled(ui.newTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                    .padding(14)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 10))
                }

                if store.rituals.isEmpty {
                    ContentUnavailableView(
                        "No Daily Rituals Yet",
                        systemImage: "checkmark.circle",
                        description: Text("Add a positive daily habit above or promote a ritual thought from your Thought Stream.")
                    )
                    .padding(.vertical, 32)
                } else {
                    let todayMap = Dictionary(
                        uniqueKeysWithValues: store.checkIns.filter { $0.dateIso == todayIso }.map { ($0.ritualId, $0) }
                    )

                    ForEach(store.rituals) { ritual in
                        let todayCheck = todayMap[ritual.id]
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text("\(ritual.currentStreak)d streak")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(ScatterTheme.ritualTeal)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(ScatterTheme.ritualTint)
                                    .clipShape(.rect(cornerRadius: 5))
                                Text(ritual.cueWindow)
                                    .font(.caption)
                                    .foregroundStyle(ScatterTheme.graphite)
                                Spacer()
                            }
                            Text(ritual.title)
                                .font(.body.weight(.medium))
                                .foregroundStyle(ScatterTheme.ink)

                            HStack(spacing: 8) {
                                ForEach(RitualCheckStatus.allCases, id: \.self) { status in
                                    let selected = todayCheck?.status == status
                                    Button {
                                        store.recordCheckIn(
                                            ritual: ritual,
                                            status: status,
                                            note: ui.checkInNotes[ritual.id] ?? todayCheck?.reflectionNote ?? ""
                                        )
                                    } label: {
                                        Text(status.label)
                                            .font(.caption.weight(.medium))
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 5)
                                            .background(selected ? ScatterTheme.ritualTeal : ScatterTheme.sheet)
                                            .foregroundStyle(selected ? Color.white : ScatterTheme.graphite)
                                            .overlay(RoundedRectangle(cornerRadius: 7).stroke(ScatterTheme.hairline, lineWidth: 1))
                                            .clipShape(.rect(cornerRadius: 7))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(.vertical, 10)
                        Divider()
                    }
                }
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
        .sheet(isPresented: $ui.showCheckIn) {
            VStack(alignment: .leading, spacing: 14) {
                Text("End-of-day ritual check-in")
                    .font(.system(.title3, design: .serif))
                ForEach(store.rituals.filter(\.isActive)) { ritual in
                    let current = store.checkIns.first { $0.ritualId == ritual.id && $0.dateIso == todayIso }
                    RitualCheckInRowView(
                        store: store,
                        ritual: ritual,
                        todayIso: todayIso,
                        initialNote: ui.checkInNotes[ritual.id] ?? current?.reflectionNote ?? ""
                    ) { updated in
                        ui.checkInNotes[ritual.id] = updated
                    }
                }
                HStack {
                    Spacer()
                    Button("Done") { ui.showCheckIn = false }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.indigo)
                }
            }
            .padding(22)
            .frame(minWidth: 460)
            .background(ScatterTheme.canvas)
        }
    }
}
