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
    static let sortReversed = "raven.sort.reversed"
    static let layout = "raven.layout"
    static let artworkEnabled = "raven.artwork.enabled"
    static let artworkStyle = "raven.artwork.style"
    static let rotateDisc = "raven.artwork.rotate"
    static let audioShelf = "raven.shelf.audio"
    static let ebookShelf = "raven.shelf.ebooks"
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
    case recent = "Recent", added = "Date added", title = "Title", author = "Author", published = "Publishing date"

    /// Author and publishing date come from the files, which only the Mac app reads.
    static var choices: [LibrarySort] {
        #if os(macOS)
        allCases
        #else
        [.recent, .added, .title]
        #endif
    }

    var readsFiles: Bool { self == .author || self == .published }

    func direction(reversed: Bool) -> String {
        switch self {
        case .title, .author: reversed ? "Z to A" : "A to Z"
        case .recent, .added, .published: reversed ? "Oldest first" : "Newest first"
        }
    }

    /// "Title A–Z" and "Title Z–A" were two choices before the order became its own.
    static func migrate(in defaults: UserDefaults) {
        guard let old = defaults.string(forKey: PreferenceKey.sort), old.hasPrefix("Title ") else { return }
        defaults.set(old.hasSuffix("Z–A"), forKey: PreferenceKey.sortReversed)
        defaults.set(LibrarySort.title.rawValue, forKey: PreferenceKey.sort)
    }
}

/// What a book is sorted by.
struct SortFacts {
    var title = ""
    var author = ""
    var year = ""
    var opened: Date?
    var added = Date.distantPast
}

extension LibrarySort {
    func arrange<Book>(_ books: [Book], reversed: Bool, facts: (Book) -> SortFacts) -> [Book] {
        books.map { ($0, facts($0)) }.sorted { precedes($0.1, $1.1, reversed: reversed) }.map(\.0)
    }

    private func precedes(_ a: SortFacts, _ b: SortFacts, reversed: Bool) -> Bool {
        let titles = a.title.localizedStandardCompare(b.title)
        switch self {
        case .title: return titles == (reversed ? .orderedDescending : .orderedAscending)
        case .author: return precedes(a.author, b.author, reversed: reversed, tie: titles) { $0.localizedStandardCompare($1) }
        case .published: return precedes(a.year, b.year, reversed: !reversed, tie: titles) { $0.compare($1, options: .numeric) }
        case .added: return precedes(a.added, b.added, reversed: !reversed, tie: titles) { $0.compare($1) }
        case .recent: return precedes(a.opened, b.opened, reversed: !reversed, tie: titles) { $0.compare($1) }
        }
    }

    /// Books without the detail come last in both orders.
    private func precedes<Value>(_ a: Value?, _ b: Value?, reversed: Bool, tie: ComparisonResult,
                                 compare: (Value, Value) -> ComparisonResult) -> Bool {
        func known(_ value: Value?) -> Value? { (value as? String)?.isEmpty == true ? nil : value }
        guard let x = known(a), let y = known(b) else {
            if (known(a) == nil) == (known(b) == nil) { return tie == .orderedAscending }
            return known(a) != nil
        }
        let order = compare(x, y)
        if order == .orderedSame { return tie == .orderedAscending }
        return order == (reversed ? .orderedDescending : .orderedAscending)
    }
}

/// How covers look in every layout, in book details and in the player.
enum ArtworkStyle: String, CaseIterable, Identifiable {
    case standard, spine, disc
    var id: String { rawValue }
    var round: Bool { self == .disc }
    var label: String {
        switch self {
        case .standard: "Default"
        case .spine: "Book spine"
        case .disc: "Disc"
        }
    }
}

extension ArtworkStyle {
    /// Vinyl became the disc, and covers without a style became the default card.
    static func migrate(in defaults: UserDefaults) {
        if defaults.object(forKey: PreferenceKey.artworkEnabled) as? Bool == false {
            defaults.set(ArtworkStyle.standard.rawValue, forKey: PreferenceKey.artworkStyle)
        } else if defaults.string(forKey: PreferenceKey.artworkStyle) == "vinyl" {
            defaults.set(ArtworkStyle.disc.rawValue, forKey: PreferenceKey.artworkStyle)
        }
        defaults.removeObject(forKey: PreferenceKey.artworkEnabled)
    }
}

struct ArtworkChoice: DynamicProperty {
    @AppStorage(PreferenceKey.artworkStyle) var style = ArtworkStyle.spine
    @AppStorage(PreferenceKey.rotateDisc) var rotate = true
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
    static let website = URL(string: "https://emerald-realm.github.io/Vultr/")!
    static let reportIssue = URL(string: "https://github.com/Emerald-Realm/Vultr/issues/new")!
    static let terms = URL(string: "\(docs)/terms.md")!
    static let privacy = URL(string: "\(docs)/privacy-policy.md")!
    static let licenses = URL(string: "\(docs)/licenses.md")!
}
