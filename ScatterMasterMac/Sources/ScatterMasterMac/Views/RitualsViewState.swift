import Observation

@Observable
final class RitualsViewState {
    var showNewRitual = false
    var showCheckIn = false
    var newTitle = ""
    var newCue = ""
    var checkInNotes: [String: String] = [:]
}
