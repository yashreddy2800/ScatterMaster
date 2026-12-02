import Observation
import ScatterMasterCore

@Observable
final class ThoughtStudioState {
    var draftText: String = ""
    var rewordBeforeSave: Bool = true
    var resolveDatesInText: Bool = false
    var bucketOverride: BucketType? = nil
    var polishedPreview: String? = nil
    var polishStatus: String? = nil
    var isPolishing: Bool = false
    var isSaving: Bool = false
}
