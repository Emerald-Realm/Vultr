import SwiftUI

#if os(macOS)
import AppKit
private typealias PlatformColor = NSColor
#else
import UIKit
private typealias PlatformColor = UIColor
#endif

/// Raven's colour tokens. Values match `core/ui/.../theme/RavenColors.kt` on Android.
enum RavenColor {
    static let title = dynamic(0x000000, 0xFFFFFF)
    static let subTitle = dynamic(0x3D3D3D, 0xD4D4D4)
    static let caption = dynamic(0x949494, 0x8A8A8A)
    static let icon = dynamic(0x696969, 0xB0B0B0)
    static let modal = dynamic(0xFFFFFF, 0x1A1B1E)
    static let bgMain = dynamic(0xFFFFFF, 0x00030A)
    static let bgSecondary = dynamic(0xF9FAFB, 0x18191C)
    static let bgTertiary = dynamic(0xEDEFF3, 0x222427)
    static let bgStyle = dynamic(0xF3F5F6, 0x222427)
    static let borderStrong = dynamic(0xDBE0E6, 0x3A3F47)
    static let borderMild = dynamic(0xF9FAFB, 0x222427)
    static let primary = dynamic(0x457CFA, 0x4C81FA)
    static let coverHighlight = dynamic(0x79A3FC, 0x88ADFC)
    static let primaryFaint = dynamic(0xF6F8FF, 0x00114D)
    static let femaleVoice = dynamic(0xD546A4, 0xD546A4)
    static let maleVoice = dynamic(0x168CC3, 0x168CC3)

    private static func dynamic(_ light: UInt32, _ dark: UInt32) -> Color {
        #if os(macOS)
        Color(nsColor: NSColor(name: nil) { appearance in
            let isDark = appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
            return PlatformColor(hex: isDark ? dark : light)
        })
        #else
        Color(uiColor: UIColor { traits in
            PlatformColor(hex: traits.userInterfaceStyle == .dark ? dark : light)
        })
        #endif
    }
}

private extension PlatformColor {
    convenience init(hex: UInt32) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}
