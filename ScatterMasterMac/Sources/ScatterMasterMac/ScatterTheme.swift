import AppKit
import ScatterMasterCore
import SwiftUI

extension Color {
    init(lightHex: UInt32, darkHex: UInt32) {
        self.init(nsColor: NSColor(name: nil) { appearance in
            let isDark = appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
            let hex = isDark ? darkHex : lightHex
            let r = CGFloat((hex >> 16) & 0xFF) / 255.0
            let g = CGFloat((hex >> 8) & 0xFF) / 255.0
            let b = CGFloat(hex & 0xFF) / 255.0
            return NSColor(srgbRed: r, green: g, blue: b, alpha: 1.0)
        })
    }
}

enum ScatterTheme {
    static let canvas = Color(lightHex: 0xF3F4F0, darkHex: 0x111413)
    static let sheet = Color(lightHex: 0xFFFFFF, darkHex: 0x1A1F1D)
    static let inset = Color(lightHex: 0xEAECE5, darkHex: 0x222825)
    static let hairline = Color(lightHex: 0xD7DCD1, darkHex: 0x2E3531)
    static let ink = Color(lightHex: 0x181C1A, darkHex: 0xE6E8E3)
    static let graphite = Color(lightHex: 0x58605A, darkHex: 0x9CA39D)
    static let indigo = Color(lightHex: 0x2B4C7E, darkHex: 0x7CA2DE)
    static let ritualTeal = Color(lightHex: 0x236B5E, darkHex: 0x5BB5A2)
    static let ritualTint = Color(lightHex: 0xE4EFEA, darkHex: 0x1A2D28)
    static let rewardBrass = Color(lightHex: 0x9A7426, darkHex: 0xD1AE5E)
    static let rewardTint = Color(lightHex: 0xF5EEDB, darkHex: 0x2C2518)
    static let ideaCobalt = Color(lightHex: 0x3F4F9E, darkHex: 0x8FA2FF)
    static let ideaTint = Color(lightHex: 0xEAEFFD, darkHex: 0x20263D)
    static let gratitudeRose = Color(lightHex: 0xA84A5C, darkHex: 0xE68A9B)
    static let gratitudeTint = Color(lightHex: 0xF9ECEF, darkHex: 0x351E24)
    static let crimsonNote = Color(lightHex: 0x9E3A36, darkHex: 0xE07A76)

    static func accent(for bucket: BucketType) -> Color {
        switch bucket {
        case .dailyRitual: ritualTeal
        case .milestoneReward: rewardBrass
        case .highValueIdeas: ideaCobalt
        case .gratitude: gratitudeRose
        case .others: graphite
        }
    }

    static func tint(for bucket: BucketType) -> Color {
        switch bucket {
        case .dailyRitual: ritualTint
        case .milestoneReward: rewardTint
        case .highValueIdeas: ideaTint
        case .gratitude: gratitudeTint
        case .others: inset
        }
    }
}

extension ThemePreference {
    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}
