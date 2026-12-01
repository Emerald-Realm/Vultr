import CoreText
import SwiftUI

/// Host Grotesk, the same typeface the Android app uses.
enum RavenFont {
    static func register() {
        guard let url = resourceBundle.url(forResource: "HostGrotesk", withExtension: "ttf") else { return }
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
    }

    static func font(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        .custom("Host Grotesk", size: size).weight(weight)
    }

    private static var resourceBundle: Bundle {
        #if SWIFT_PACKAGE
        .module
        #else
        .main
        #endif
    }
}
