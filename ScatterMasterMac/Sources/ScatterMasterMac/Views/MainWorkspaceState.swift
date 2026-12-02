import Observation
import ScatterMasterCore

@Observable
final class MainWorkspaceState {
    var selectedSection: MacNavSection = .stream
    var selectedEntryId: String? = nil
    var quickText: String = ""
    var searchText: String = ""
    var bucketFilter: BucketType? = nil
    var showJsonExporter: Bool = false
    var showJsonImporter: Bool = false
    var showNewThoughtStudio: Bool = false
    var pendingDeleteEntry: CaptureEntry? = nil
}
