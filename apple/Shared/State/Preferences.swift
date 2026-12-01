import SwiftUI

/// Keys for settings stored with `@AppStorage`. Defaults match the Android app.
enum PreferenceKey {
    static let theme = "raven.theme"
    static let layout = "raven.layout"
    static let seekSeconds = "raven.seekSeconds"
    static let autoRewindSeconds = "raven.autoRewindSeconds"
    static let profileName = "raven.profile.name"
    static let profileBadge = "raven.profile.badge"
}

enum ThemeChoice: String, CaseIterable, Identifiable {
    case system, light, dark
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

enum LibraryLayout: String, CaseIterable, Identifiable {
    case grid, list
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
}

enum RavenLinks {
    private static let docs = "https://github.com/Emerald-Realm/Vultr/blob/main/docs"
    static let website = URL(string: "https://praiseoyegoke.framer.website/raven")!
    static let reportIssue = URL(string: "https://github.com/Emerald-Realm/Vultr/issues/new")!
    static let terms = URL(string: "\(docs)/terms.md")!
    static let privacy = URL(string: "\(docs)/privacy-policy.md")!
    static let licenses = URL(string: "\(docs)/licenses.md")!
}
