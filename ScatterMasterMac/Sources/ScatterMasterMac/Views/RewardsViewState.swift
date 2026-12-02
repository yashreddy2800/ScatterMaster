import Observation

@Observable
final class RewardsViewState {
    var showNewReward = false
    var title = ""
    var milestone = ""
    var steps = 5
}
