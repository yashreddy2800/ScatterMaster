import Observation
import ScatterMasterCore
import SwiftUI

@Observable
final class RitualsViewState {
    var showNewRitual = false
    var showCheckIn = false
    var newTitle = ""
    var newCue = ""
    var checkInNotes: [String: String] = [:]
}

struct RitualsView: View {
    @ObservedObject var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(RitualsViewState())

    var body: some View {
        RitualsBodyView(store: store, ui: uiHolder.value)
    }
}

private struct RitualsBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: RitualsViewState

    private var todayIso: String {
        let df = DateFormatter()
        df.dateFormat = "yyyy-MM-dd"
        return df.string(from: Date())
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("1% daily rituals")
                            .font(.system(.title2, design: .serif))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("\(store.rituals.filter(\.isActive).count) active practices")
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    Spacer()
                    Button("New ritual") { ui.showNewRitual.toggle() }
                        .buttonStyle(.bordered)
                    Button("End-of-day check-in") { ui.showCheckIn = true }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.ritualTeal)
                }

                if ui.showNewRitual {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("Daily 1% practice", text: $ui.newTitle).textFieldStyle(.roundedBorder)
                        TextField("Cue or anchor window", text: $ui.newCue).textFieldStyle(.roundedBorder)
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
                        }
                    }
                    .padding(14)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }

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
                                .clipShape(RoundedRectangle(cornerRadius: 5))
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
                                        .clipShape(RoundedRectangle(cornerRadius: 7))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(.vertical, 10)
                    Divider()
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
                    let current = store.checkIns.first(where: { $0.ritualId == ritual.id && $0.dateIso == todayIso })
                    VStack(alignment: .leading, spacing: 6) {
                        Text(ritual.title).font(.headline)
                        HStack {
                            ForEach(RitualCheckStatus.allCases, id: \.self) { status in
                                Button(status.label) {
                                    store.recordCheckIn(
                                        ritual: ritual,
                                        status: status,
                                        note: ui.checkInNotes[ritual.id] ?? current?.reflectionNote ?? ""
                                    )
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(current?.status == status ? ScatterTheme.ritualTeal : ScatterTheme.inset)
                            }
                        }
                        TextField(
                            "Optional 1-line reflection",
                            text: Binding(
                                get: { ui.checkInNotes[ritual.id] ?? current?.reflectionNote ?? "" },
                                set: { ui.checkInNotes[ritual.id] = $0 }
                            )
                        )
                        .textFieldStyle(.roundedBorder)
                    }
                    .padding(10)
                    .background(ScatterTheme.sheet)
                    .clipShape(RoundedRectangle(cornerRadius: 8))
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

@Observable
final class RewardsViewState {
    var showNewReward = false
    var title = ""
    var milestone = ""
    var steps = 5
}

struct RewardsView: View {
    @ObservedObject var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(RewardsViewState())

    var body: some View {
        RewardsBodyView(store: store, ui: uiHolder.value)
    }
}

private struct RewardsBodyView: View {
    @ObservedObject var store: ScatterStore
    @Bindable var ui: RewardsViewState

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Milestone rewards")
                            .font(.system(.title2, design: .serif))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("\(store.rewards.filter { $0.status == .readyToClaim }.count) unlocked · \(store.rewards.filter { $0.status == .claimed }.count) claimed")
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)
                    }
                    Spacer()
                    Button("Add reward") { ui.showNewReward.toggle() }
                        .buttonStyle(.borderedProminent)
                        .tint(ScatterTheme.rewardBrass)
                }

                if ui.showNewReward {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("Reward title", text: $ui.title).textFieldStyle(.roundedBorder)
                        TextField("Core milestone to unlock", text: $ui.milestone).textFieldStyle(.roundedBorder)
                        Stepper("Milestone steps: \(ui.steps)", value: $ui.steps, in: 1...30)
                        HStack {
                            Spacer()
                            Button("Cancel") { ui.showNewReward = false }
                            Button("Save reward") {
                                store.createReward(title: ui.title, milestoneTitle: ui.milestone, targetSteps: ui.steps)
                                ui.title = ""; ui.milestone = ""; ui.showNewReward = false
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(ScatterTheme.rewardBrass)
                        }
                    }
                    .padding(14)
                    .background(ScatterTheme.sheet)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }

                ForEach(store.rewards) { reward in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(reward.status.label)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(reward.status == .claimed ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(reward.status == .claimed ? ScatterTheme.ritualTint : ScatterTheme.rewardTint)
                                .clipShape(RoundedRectangle(cornerRadius: 5))
                            Spacer()
                            Text("\(reward.completedSteps)/\(reward.targetSteps)")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(ScatterTheme.graphite)
                        }
                        Text(reward.title)
                            .font(.body.weight(.medium))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("Core milestone: \(reward.milestoneTitle)")
                            .font(.subheadline)
                            .foregroundStyle(ScatterTheme.graphite)

                        ProgressView(value: reward.progressFraction)
                            .tint(reward.status == .claimed ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)

                        if reward.status == .locked {
                            Button("Log milestone step (+1)") { store.incrementRewardStep(reward) }
                                .buttonStyle(.bordered)
                        } else if reward.status == .readyToClaim {
                            Button("Claim earned reward") { store.claimReward(reward) }
                                .buttonStyle(.borderedProminent)
                                .tint(ScatterTheme.rewardBrass)
                        }
                    }
                    .padding(.vertical, 10)
                    Divider()
                }
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
    }
}
