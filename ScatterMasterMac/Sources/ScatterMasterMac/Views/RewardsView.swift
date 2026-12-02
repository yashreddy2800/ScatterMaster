import ScatterMasterCore
import SwiftUI

struct RewardsView: View {
    @Bindable var store: ScatterStore
    @StateObject private var uiHolder = ObservableBox(RewardsViewState())

    var body: some View {
        RewardsBodyView(store: store, ui: uiHolder.value)
    }
}

private struct RewardsBodyView: View {
    @Bindable var store: ScatterStore
    @Bindable var ui: RewardsViewState

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Milestone rewards")
                            .font(.system(.title2, design: .serif))
                            .foregroundStyle(ScatterTheme.ink)
                        Text("\(store.rewards.filter { $0.status == .readyToClaim }.count) unlocked — \(store.rewards.filter { $0.status == .claimed }.count) claimed")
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
                                ui.title = ""
                                ui.milestone = ""
                                ui.showNewReward = false
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(ScatterTheme.rewardBrass)
                            .disabled(ui.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                    .padding(14)
                    .background(ScatterTheme.sheet)
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(ScatterTheme.hairline, lineWidth: 1))
                    .clipShape(.rect(cornerRadius: 10))
                }

                if store.rewards.isEmpty {
                    ContentUnavailableView(
                        "No Milestone Rewards",
                        systemImage: "gift",
                        description: Text("Tie meaningful rewards to multi-step creative milestones above.")
                    )
                    .padding(.vertical, 32)
                } else {
                    ForEach(store.rewards) { reward in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(reward.status.label)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(reward.status == .claimed ? ScatterTheme.ritualTeal : ScatterTheme.rewardBrass)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(reward.status == .claimed ? ScatterTheme.ritualTint : ScatterTheme.rewardTint)
                                    .clipShape(.rect(cornerRadius: 5))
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
            }
            .padding(24)
        }
        .background(ScatterTheme.canvas)
    }
}
