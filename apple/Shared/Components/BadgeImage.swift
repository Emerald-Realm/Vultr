import SwiftUI

/// Listening badge art, shared with Android (`core/ui/src/main/assets/badges`).
struct BadgeImage: View {
    let badge: ListeningSummary.Badge
    var withHours = false
    var size: CGFloat = 96
    var fullColor = false

    var body: some View {
        Group {
            if let image = Self.image(index: badge.index, withHours: withHours) {
                image.resizable().scaledToFit()
            } else {
                Circle().fill(RavenColor.bgTertiary)
            }
        }
        .frame(width: size, height: size)
        .saturation(fullColor || badge.earned ? 1 : 0)
        .opacity(fullColor || badge.earned ? 1 : 0.5)
        .accessibilityLabel(withHours ? "\(badge.title), \(badge.hours) hours" : badge.title)
    }

    static func color(_ badge: ListeningSummary.Badge) -> Color {
        accent(badge.index)
    }

    static func accent(_ index: Int) -> Color {
        switch index % 3 {
        case 0: Color(red: 0xD5 / 255, green: 0x46 / 255, blue: 0xA4 / 255)
        case 1: Color(red: 0x16 / 255, green: 0x8C / 255, blue: 0xC3 / 255)
        default: Color(red: 0xF5 / 255, green: 0xA0 / 255, blue: 0x19 / 255)
        }
    }

    static func url(index: Int, withHours: Bool) -> URL? {
        let name = "badge_\(index)_\(withHours ? "hours" : "plain")"
        return RavenResources.bundle.url(forResource: name, withExtension: "png", subdirectory: "Badges")
            ?? RavenResources.bundle.url(forResource: name, withExtension: "png")
    }

    private static func image(index: Int, withHours: Bool) -> Image? {
        guard let url = url(index: index, withHours: withHours) else { return nil }
        #if os(macOS)
        return NSImage(contentsOf: url).map(Image.init(nsImage:))
        #else
        return UIImage(contentsOfFile: url.path).map(Image.init(uiImage:))
        #endif
    }
}

enum RavenResources {
    static var bundle: Bundle {
        #if SWIFT_PACKAGE
        .module
        #else
        .main
        #endif
    }
}
