import Observation
import ScatterMasterCore

@Observable
final class AnalyticsState {
    var scope: AnalyticsTimeScope = .allTime
}
