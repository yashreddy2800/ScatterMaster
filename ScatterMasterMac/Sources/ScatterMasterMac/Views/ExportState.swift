import Foundation
import Observation
import ScatterMasterCore

@Observable
final class ExportState {
    var selectedPreset: ExportDatePreset = .all
    var customStartDate: Date = Calendar.current.date(byAdding: .day, value: -6, to: Date()) ?? Date()
    var customEndDate: Date = Date()
    var bucketFilter: BucketType? = nil
    var selectedFormat: NotebookExportFormat = .fullJson
    var includeTraces: Bool = true
    var showFileExporter: Bool = false
    var showFileImporter: Bool = false
}
