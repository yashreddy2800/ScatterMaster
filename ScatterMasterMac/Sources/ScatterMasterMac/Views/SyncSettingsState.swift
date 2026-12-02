import Observation
import ScatterMasterCore

@Observable
final class SyncSettingsState {
    var aiKey: String = ""
    var backupAiKey: String = ""
    var visionKey: String = ""
    var googleClientId: String = ""
    var googleClientSecret: String = ""
    var rewordingEnabled: Bool = true
    var rewordingCustomPrompt: String = ""
    var promptDraft = DecisionPromptSettings()
    var showPromptPreview: Bool = false
    var showCustomClientId: Bool = false
}
