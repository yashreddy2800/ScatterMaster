import Observation
import ScatterMasterCore

@Observable
final class IngestViewState {
    var textInput: String = ""
    var source: CaptureSource = .externalImport
    var mediaSummary: String? = nil
    var engineLabel: String? = nil
    var bucketOverride: BucketType? = nil
    var isExtracting: Bool = false
    var isTargeted: Bool = false
    var showFileImporter: Bool = false
}
