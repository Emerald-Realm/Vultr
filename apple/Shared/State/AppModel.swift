#if os(macOS)
import UniformTypeIdentifiers
import AppKit
#else
import UIKit
#endif
import Foundation
import Observation

/// App-wide state shared by every Apple platform.
@MainActor
@Observable
final class AppModel {
    var selection: AppDestination {
        didSet {
            #if os(macOS)
            returnToLibrary()
            #endif
            if selection == .audio || selection == .ebooks { UserDefaults.standard.set(selection.rawValue, forKey: Keys.selection) }
        }
    }

    private(set) var folders: [BookFolder] = []
    var isImportingFolder = false
    var searchText = ""

    private(set) var books: [LibraryBook] = []
    private(set) var scanning = true
    let player = BookPlayer()
    var errorMessage: String?
    #if os(macOS)
    enum Page: Equatable {
        case details(LibraryBook)
        case reader(LibraryBook)
        case playing
    }

    private(set) var pages = [Page]()
    var page: Page? { pages.last }
    var initialChapter: Int?
    var bookmarkDraft: ListeningPoint?
    var searchRequest = 0
    var sidebarVisible = UserDefaults.standard.object(forKey: "raven.sidebarVisible") as? Bool ?? true {
        didSet { UserDefaults.standard.set(sidebarVisible, forKey: "raven.sidebarVisible") }
    }

    func returnToLibrary() {
        pages.removeAll()
        initialChapter = nil
        showConversion = false
    }

    func back() { _ = pages.popLast() }

    func show(_ next: Page) {
        if let index = pages.lastIndex(of: next) {
            pages.removeSubrange((index + 1)...)
        } else {
            pages.append(next)
        }
    }

    func dismissPlayer() { pages.removeAll { $0 == .playing } }

    func read(_ book: LibraryBook, chapter: Int? = nil, convert: Bool = false) {
        initialChapter = chapter
        showConversion = convert
        show(.reader(book))
    }

    func listen(_ book: LibraryBook, chapter: AudioChapter? = nil) {
        if let chapter {
            player.play(book, track: chapter.track, at: chapter.start)
        } else if player.book != book || !player.playing {
            player.toggle(book)
        }
        if player.book == book { show(.playing) }
    }

    var showConversion = false
    let conversion = Conversion()
    let voices = VoiceStore()

    func updateNarration(for source: LibraryBook) {
        guard books.contains(source), let audio = Narration(source).audiobook(for: source) else { return }
        books.removeAll { $0.url == audio.url }
        books.append(audio)
        books.sort { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }
    #endif

    #if os(macOS)
    /// Books opened in an older version have a saved chapter but no progress for their cover.
    private func fillProgress() {
        for book in books where !book.isAudio {
            guard let mark = player.marks[book.url.path], !mark.completed, mark.progress == nil,
                  let index = UserDefaults.standard.object(forKey: "raven.reader." + book.storageID) as? Int else { continue }
            Task {
                let chapters = await Task.detached(priority: .utility) { (try? DocumentReader.load(book)) ?? [] }.value
                guard !chapters.isEmpty, player.marks[book.url.path]?.progress == nil else { return }
                let pages = book.url.pathExtension.lowercased() == "pdf"
                player.setProgress(book, Chapter.progress(chapters, index: index, fraction: 0, pages: pages))
            }
        }
    }
    #endif

    func refresh() async {
        scanning = true
        let roots = folders
        let formats = UserDefaults.standard.object(forKey: PreferenceKey.formats) as? Int ?? ImportFormat.all
        let scan = Task.detached(priority: .userInitiated) { LibraryBook.scan(roots, formats: formats) }
        let result = await withTaskCancellationHandler { await scan.value } onCancel: { scan.cancel() }
        guard !Task.isCancelled, roots == folders else { return }
        #if os(macOS)
        player.info.invalidate()
        player.restoreMiniPlayer(from: result)
        pages.removeAll {
            switch $0 {
            case .details(let item), .reader(let item): !result.contains { $0.id == item.id }
            case .playing: player.book == nil
            }
        }
        #endif
        books = result
        scanning = false
        #if os(macOS)
        fillProgress()
        if let active = player.book { await player.info.load(active) }
        if case .details(let item) = page, let refreshed = books.first(where: { $0.id == item.id }) {
            await player.info.load(refreshed)
        }
        #endif
    }

    func title(_ book: LibraryBook) -> String {
        #if os(macOS)
        player.info[book].fields.title
        #else
        book.title
        #endif
    }

    func sortFacts(_ book: LibraryBook) -> SortFacts {
        #if os(macOS)
        let details = player.info.details(book)
        return SortFacts(title: details.title, author: details.author, year: details.year, opened: player.marks[book.url.path]?.updated, added: book.added)
        #else
        return SortFacts(title: book.title, opened: player.marks[book.url.path]?.updated, added: book.added)
        #endif
    }

    func open(_ book: LibraryBook) {
        #if os(macOS)
        show(.details(book))
        #else
        if book.isAudio {
            player.toggle(book)
        } else {
            Task {
                let scoped = book.root.startAccessingSecurityScopedResource()
                defer { if scoped { book.root.stopAccessingSecurityScopedResource() } }
                if !(await UIApplication.shared.open(book.url)) { errorMessage = "No reader could open this file." }
            }
        }
        #endif
    }

    /// The books in Completed. An audiobook made from an e-book counts with it as one book.
    var booksRead: Int {
        let read = books.filter { player.marks[$0.url.path]?.completed == true }
        return Set(read.map { ($0.source ?? $0.url).path }).count
    }

    init() {
        LibraryLayout.migrate(in: .standard)
        ArtworkStyle.migrate(in: .standard)
        LibrarySort.migrate(in: .standard)
        let stored = UserDefaults.standard.string(forKey: Keys.selection)
        let mode = UserDefaults.standard.string(forKey: PreferenceKey.libraries).flatMap(LibraryMode.init) ?? .audio
        selection = mode == .ebooks || (mode == .remember && stored == AppDestination.ebooks.rawValue) ? .ebooks : .audio
        folders = BookFolder.loadAll()
    }

    /// Folders, and every kind of file that Raven can open as one book.
    static let importTypes: [UTType] = [.folder, .audio, .mpeg4Movie]
        + ImportFormat.allCases.flatMap(\.extensions).compactMap { UTType(filenameExtension: $0) }

    /// Why a chosen file cannot become a book, or nil when it can.
    nonisolated static func problem(with url: URL, formats: Int) -> String? {
        let ext = url.pathExtension
        if SharedCore.isAudioFile(url) || ImportFormat.allows(ext, mask: formats) { return nil }
        if ImportFormat.allows(ext, mask: ImportFormat.all) {
            return "\(url.lastPathComponent): this format is turned off in Settings."
        }
        return "\(url.lastPathComponent): Raven cannot open this kind of file."
    }

    /// Adds folders of books, and single files that are one book each.
    func addFolders(_ urls: [URL]) {
        let formats = UserDefaults.standard.object(forKey: PreferenceKey.formats) as? Int ?? ImportFormat.all
        var problems = [String]()
        for url in urls where !folders.contains(where: { $0.url == url }) {
            let isFolder = url.isFolderOnDisk
            if !isFolder {
                if books.contains(where: { $0.url == url }) { continue }
                if let problem = Self.problem(with: url, formats: formats) {
                    problems.append(problem)
                    continue
                }
            }
            guard let folder = BookFolder(url: url) else {
                problems.append("Couldn’t access \(url.lastPathComponent). Choose it again.")
                continue
            }
            folders.append(folder)
        }
        if !problems.isEmpty { errorMessage = problems.joined(separator: "\n") }
        BookFolder.saveAll(folders)
    }

    func removeFolder(_ folder: BookFolder) {
        if player.book?.root == folder.url { player.close() }
        folders.removeAll { $0.id == folder.id }
        BookFolder.saveAll(folders)
    }

    private enum Keys {
        static let selection = "raven.selection"
    }
}

extension URL {
    /// Asks the disk, because the address of a folder does not always end in a slash.
    var isFolderOnDisk: Bool {
        let scoped = startAccessingSecurityScopedResource()
        defer { if scoped { stopAccessingSecurityScopedResource() } }
        return (try? resourceValues(forKeys: [.isDirectoryKey]).isDirectory) ?? hasDirectoryPath
    }
}

/// A folder, or a single file, that the person chose. A security-scoped bookmark keeps access across launches.
struct BookFolder: Identifiable, Hashable {
    let id: UUID
    let url: URL
    let bookmark: Data

    var name: String { url.lastPathComponent }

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
    private static let bookmarkOptions: URL.BookmarkCreationOptions = [.withSecurityScope, .securityScopeAllowOnlyReadAccess]
    private static let resolveOptions: URL.BookmarkResolutionOptions = [.withSecurityScope]
    #else
    private static let bookmarkOptions: URL.BookmarkCreationOptions = []
    private static let resolveOptions: URL.BookmarkResolutionOptions = []
    #endif
}
