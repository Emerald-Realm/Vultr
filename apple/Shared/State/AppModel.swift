import Foundation
import Observation

/// App-wide state shared by every Apple platform.
@MainActor
@Observable
final class AppModel {
    var selection: AppDestination {
        didSet { UserDefaults.standard.set(selection.rawValue, forKey: Keys.selection) }
    }

    private(set) var folders: [BookFolder] = []
    var isImportingFolder = false
    var searchText = ""

    /// Listening time recorded on this device. Playback on Apple platforms is not built yet,
    /// so this stays zero until AVFoundation playback records sessions.
    var listenedMs: Int64 = 0

    init() {
        let stored = UserDefaults.standard.string(forKey: Keys.selection)
        selection = stored.flatMap(AppDestination.init(rawValue:)) ?? .audio
        folders = BookFolder.loadAll()
    }

    func addFolders(_ urls: [URL]) {
        for url in urls where !folders.contains(where: { $0.url == url }) {
            guard let folder = BookFolder(url: url) else { continue }
            folders.append(folder)
        }
        BookFolder.saveAll(folders)
    }

    func removeFolder(_ folder: BookFolder) {
        folders.removeAll { $0.id == folder.id }
        BookFolder.saveAll(folders)
    }

    private enum Keys {
        static let selection = "raven.selection"
    }
}

/// A folder the person chose. A security-scoped bookmark keeps access across launches.
struct BookFolder: Identifiable, Hashable {
    let id: UUID
    let url: URL
    let bookmark: Data

    var name: String { url.lastPathComponent }

    var audioFileCount: Int {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let files = FileManager.default.enumerator(at: url, includingPropertiesForKeys: nil) else { return 0 }
        return files.compactMap { $0 as? URL }.filter(SharedCore.isAudioFile).count
    }

    init?(url: URL, id: UUID = UUID()) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let bookmark = try? url.bookmarkData(options: Self.bookmarkOptions) else { return nil }
        self.id = id
        self.url = url
        self.bookmark = bookmark
    }

    private init?(stored: Stored) {
        var stale = false
        guard let url = try? URL(
            resolvingBookmarkData: stored.bookmark,
            options: Self.resolveOptions,
            bookmarkDataIsStale: &stale
        ) else { return nil }
        self.id = stored.id
        self.url = url
        self.bookmark = stored.bookmark
    }

    static func loadAll() -> [BookFolder] {
        guard let data = UserDefaults.standard.data(forKey: storeKey),
              let stored = try? JSONDecoder().decode([Stored].self, from: data) else { return [] }
        return stored.compactMap(BookFolder.init(stored:))
    }

    static func saveAll(_ folders: [BookFolder]) {
        let stored = folders.map { Stored(id: $0.id, bookmark: $0.bookmark) }
        UserDefaults.standard.set(try? JSONEncoder().encode(stored), forKey: storeKey)
    }

    private struct Stored: Codable {
        let id: UUID
        let bookmark: Data
    }

    private static let storeKey = "raven.folders"

    #if os(macOS)
    private static let bookmarkOptions: URL.BookmarkCreationOptions = [.withSecurityScope]
    private static let resolveOptions: URL.BookmarkResolutionOptions = [.withSecurityScope]
    #else
    private static let bookmarkOptions: URL.BookmarkCreationOptions = []
    private static let resolveOptions: URL.BookmarkResolutionOptions = []
    #endif
}
