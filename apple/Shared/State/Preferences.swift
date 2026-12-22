import SwiftUI

/// Keys for settings stored with `@AppStorage`. Defaults match the Android app.
enum PreferenceKey {
    static let theme = "raven.theme"
    static let mode = "raven.mode"
    static let minimalLayout = "raven.minimalLayout"
    static let libraries = "raven.libraries"
    static let formats = "raven.formats"
    static let columns = "raven.columns"
    static let sort = "raven.sort"
    static let layout = "raven.layout"
    static let seekSeconds = "raven.seekSeconds"
    static let autoRewindSeconds = "raven.autoRewindSeconds"
    static let profileName = "raven.profile.name"
    static let profileBadge = "raven.profile.badge"
}

enum ThemeChoice: String, CaseIterable, Identifiable {
    case system, light, dark
    var id: String { rawValue }
    var label: String { self == .system ? "Follow system" : rawValue.capitalized }
    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

enum InterfaceMode: String, CaseIterable {
    case minimal = "Minimal", standard = "Default"
}

enum LibraryLayout: String, CaseIterable, Identifiable {
    case standard, list, wood, adaptive, card, grid
    var id: String { rawValue }
    var shelf: Bool { self == .wood || self == .adaptive }
    var label: String {
        switch self {
        case .standard: "Default"
        case .list: "Row"
        case .wood: "Wood Shelf"
        case .adaptive: "Adaptive Shelf"
        case .card: "Card"
        case .grid: "Grid"
        }
    }

    func columnCount(width: CGFloat, preferred: Int) -> Int {
        guard self != .list else { return 1 }
        let available = max(0, width - (shelf ? 32 : 0))
        let minimum: CGFloat = self == .card ? 128 : 96
        let ideal: CGFloat = self == .card ? 166 : 136
        let capacity = max(1, Int((available + 16) / (minimum + 16)))
        let automatic = max(1, Int(((available + 16) / (ideal + 16)).rounded()))
        return min(capacity, (1...8).contains(preferred) ? preferred : automatic)
    }

    static func migrate(in defaults: UserDefaults) {
        for key in [PreferenceKey.layout, PreferenceKey.minimalLayout] where defaults.string(forKey: key) == "dense" {
            defaults.set(LibraryLayout.grid.rawValue, forKey: key)
            if defaults.object(forKey: PreferenceKey.columns) == nil { defaults.set(3, forKey: PreferenceKey.columns) }
        }
    }
}

enum LibrarySort: String, CaseIterable {
    case recent = "Recent", added = "Date added", title = "Title A–Z", reverse = "Title Z–A"
}

struct LayoutChoice: DynamicProperty {
    @AppStorage(PreferenceKey.mode) var mode = InterfaceMode.standard
    @AppStorage(PreferenceKey.layout) var standard = LibraryLayout.standard
    @AppStorage(PreferenceKey.minimalLayout) var minimal = LibraryLayout.standard
    @AppStorage(PreferenceKey.columns) var columns = 0
    var value: Binding<LibraryLayout> { mode == .minimal ? $minimal : $standard }
}

enum LibraryMode: String, CaseIterable {
    case audio = "Audiobooks first"
    case ebooks = "E-books first"
    case remember = "Remember my last choice"
    case together = "Together"
}

enum ImportFormat: String, CaseIterable {
    case pdf = "PDF", epub = "EPUB", docx = "Word (DOCX)", txt = "Plain text"
    case rtf = "Rich text (RTF)", html = "Web page (HTML)", md = "Markdown"
    var extensions: [String] {
        switch self {
        case .html: ["html", "htm", "xhtml"]
        case .md: ["md", "markdown"]
        default: [String(describing: self)]
        }
    }
    static let all = (1 << allCases.count) - 1
    var bit: Int { 1 << Self.allCases.firstIndex(of: self)! }
    static func allows(_ ext: String, mask: Int) -> Bool {
        allCases.contains { mask & $0.bit != 0 && $0.extensions.contains(ext.lowercased()) }
    }
}

enum RavenLinks {
    private static let docs = "https://github.com/Emerald-Realm/Vultr/blob/main/docs"
    static let website = URL(string: "https://praiseoyegoke.framer.website/raven")!
    static let reportIssue = URL(string: "https://github.com/Emerald-Realm/Vultr/issues/new")!
    static let terms = URL(string: "\(docs)/terms.md")!
    static let privacy = URL(string: "\(docs)/privacy-policy.md")!
    static let licenses = URL(string: "\(docs)/licenses.md")!
}
