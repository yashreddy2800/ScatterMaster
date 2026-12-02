import Foundation

enum MacNavSection: String, CaseIterable, Identifiable {
    case stream = "Thought Stream"
    case ingest = "Ingest & OCR"
    case rituals = "Daily Rituals"
    case rewards = "Milestone Rewards"
    case analytics = "Analytics"
    case export = "Export"

    var id: String { rawValue }

    var icon: String {
        switch self {
        case .stream: "note.text"
        case .ingest: "doc.viewfinder"
        case .rituals: "checkmark.circle"
        case .rewards: "gift"
        case .analytics: "chart.xyaxis.line"
        case .export: "square.and.arrow.up"
        }
    }
}
