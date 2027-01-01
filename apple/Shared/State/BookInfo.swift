#if os(macOS)
import AVFoundation
import CryptoKit
import Observation
import PDFKit

struct BookFields: Codable, Equatable, Sendable {
    var title = ""
    var author = ""
    var year = ""
    var summary = ""
    var coverID: UUID?
}

struct AudioChapter: Equatable, Sendable {
    let track: Int
    let start: Double
    let end: Double
    let title: String
    var length: Double { max(0, end - start) }
}

struct BookInfo: Sendable {
    var fields = BookFields()
    var chapters = [AudioChapter]()
    var duration: Double { chapters.reduce(0) { $0 + $1.length } }

    func index(track: Int, seconds: Double) -> Int? {
        chapters.lastIndex { $0.track == track && $0.start <= seconds }
    }

    func progress(track: Int, seconds: Double) -> Double {
        guard let i = index(track: track, seconds: seconds), duration > 0 else { return 0 }
        let played = chapters[..<i].reduce(0) { $0 + $1.length } + min(chapters[i].length, seconds - chapters[i].start)
        return min(1, max(0, played / duration))
    }

    /// Title, author, year and description, from the document or from the first audio file.
    static func fields(of book: LibraryBook) async -> BookFields {
        let access = book.root.startAccessingSecurityScopedResource()
        defer { if access { book.root.stopAccessingSecurityScopedResource() } }
        var fields = BookFields()
        if let source = book.source ?? (book.isAudio ? nil : book.url) {
            if source.pathExtension.lowercased() == "pdf", let attrs = PDFDocument(url: source)?.documentAttributes {
                fields.title = attrs[PDFDocumentAttribute.titleAttribute] as? String ?? ""
                fields.author = attrs[PDFDocumentAttribute.authorAttribute] as? String ?? ""
                fields.summary = attrs[PDFDocumentAttribute.subjectAttribute] as? String ?? ""
            } else if source.pathExtension.lowercased() == "epub" {
                fields = (try? DocumentArchive(url: source).fields()) ?? BookFields()
            }
            return fields
        }
        guard let url = book.files.first else { return fields }
        let asset = AVURLAsset(url: url)
        let metadata = (try? await asset.load(.commonMetadata)) ?? []
        fields.title = await value(.commonKeyAlbumName, in: metadata)
        if fields.title.isEmpty && book.files.count == 1 { fields.title = await value(.commonKeyTitle, in: metadata) }
        fields.author = await value(.commonKeyArtist, in: metadata)
        if fields.author.isEmpty { fields.author = await value(.commonKeyAuthor, in: metadata) }
        fields.year = String((await value(.commonKeyCreationDate, in: metadata)).prefix(4))
        fields.summary = await value(.commonKeyDescription, in: metadata)
        guard fields.year.isEmpty || fields.summary.isEmpty else { return fields }
        let tags = (try? await asset.load(.metadata)) ?? []
        if fields.year.isEmpty, let tag = tags.first(where: { $0.identifier == .iTunesMetadataReleaseDate }) {
            fields.year = String(((try? await tag.load(.stringValue)) ?? "").prefix(4))
        }
        if fields.summary.isEmpty, let tag = tags.first(where: { $0.identifier == .iTunesMetadataDescription || $0.identifier?.rawValue == "itsk/desc" }) {
            fields.summary = (try? await tag.load(.stringValue)) ?? ""
        }
        return fields
    }

    static func read(_ book: LibraryBook) async -> BookInfo {
        let access = book.root.startAccessingSecurityScopedResource()
        defer { if access { book.root.stopAccessingSecurityScopedResource() } }
        var info = BookInfo(fields: await fields(of: book))
        guard book.isAudio else { return info }
        var narrationTitles = [String]()
        if let source = book.source {
            let original = LibraryBook(url: source, root: book.root, files: [source], isAudio: false)
            narrationTitles = (try? DocumentReader.load(original).map(\.title)) ?? []
        }
        for (track, url) in book.files.enumerated() {
            if Task.isCancelled { break }
            let asset = AVURLAsset(url: url)
            let duration = (try? await asset.load(.duration).seconds) ?? 0
            let metadata = (try? await asset.load(.commonMetadata)) ?? []
            var title = await value(.commonKeyTitle, in: metadata)
            if let index = Int(url.deletingPathExtension().lastPathComponent), narrationTitles.indices.contains(index) {
                title = narrationTitles[index]
            }
            var groups = (try? await asset.loadChapterMetadataGroups(bestMatchingPreferredLanguages: Locale.preferredLanguages)) ?? []
            // Chapter tracks often have an unspecified language or a different locale from macOS.
            if groups.isEmpty, let locale = try? await asset.load(.availableChapterLocales).first {
                groups = (try? await asset.loadChapterMetadataGroups(withTitleLocale: locale, containingItemsWithCommonKeys: [])) ?? []
            }
            var starts = [(Double, String)]()
            for group in groups {
                let start = group.timeRange.start.seconds
                guard start.isFinite, start >= 0, (start < duration), start > (starts.last?.0 ?? -1) else { continue }
                let label = await value(.commonKeyTitle, in: group.items)
                starts.append((start, label.isEmpty ? "Chapter \(starts.count + 1)" : label))
            }
            if starts.first?.0 != 0 {
                starts.insert((0, title.isEmpty ? book.trackName(track) : title), at: 0)
            }
            for (i, entry) in starts.enumerated() {
                let end = i + 1 < starts.count ? starts[i + 1].0 : (duration.isFinite ? duration : 0)
                info.chapters.append(AudioChapter(track: track, start: entry.0, end: end, title: entry.1))
            }
        }
        return info
    }

    private static func value(_ key: AVMetadataKey, in items: [AVMetadataItem]) async -> String {
        guard let item = items.first(where: { $0.commonKey == key }) else { return "" }
        return (try? await item.load(.stringValue))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }
}

extension LibraryBook {
    var storageID: String {
        SHA256.hash(data: Data(url.standardizedFileURL.path.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}

@MainActor @Observable
final class BookInfoStore {
    @ObservationIgnored var didChange: ((LibraryBook) -> Void)?
    private var loaded: [URL: BookInfo] = [:]
    private var details: [LibraryBook: BookFields] = [:]
    private var edits: [String: BookFields]
    private let defaults: UserDefaults
    private let covers: URL
    @ObservationIgnored private var work: [LibraryBook: Task<BookInfo, Never>] = [:]
    @ObservationIgnored private var versions: [URL: LibraryBook] = [:]
    @ObservationIgnored private var generation = 0

    init(_ defaults: UserDefaults, covers: URL = URL.applicationSupportDirectory.appending(path: "Raven/Covers")) {
        self.defaults = defaults
        self.covers = covers
        edits = defaults.data(forKey: "raven.bookEdits").flatMap { try? JSONDecoder().decode([String: BookFields].self, from: $0) } ?? [:]
    }

    func load(_ book: LibraryBook) async {
        guard versions[book.url] != book else { return }
        let version = generation
        let job = work[book] ?? Task.detached(priority: .userInitiated) { await BookInfo.read(book) }
        work[book] = job
        let result = await job.value
        guard version == generation, work.removeValue(forKey: book) != nil else { return }
        loaded[book.url] = result
        versions[book.url] = book
        didChange?(book)
    }

    /// Reads the authors and years of a whole library for sorting, without the chapters.
    func loadDetails(_ books: [LibraryBook]) async {
        var found = [LibraryBook: BookFields]()
        var shown = Date.now
        for book in books where details[book] == nil {
            found[book] = await Task.detached(priority: .utility) { await BookInfo.fields(of: book) }.value
            if Task.isCancelled { break }
            // The library sorts itself again for each group, so it gets a few large ones.
            if shown.timeIntervalSinceNow < -1 {
                details.merge(found) { $1 }
                found.removeAll()
                shown = .now
            }
        }
        if !found.isEmpty { details.merge(found) { $1 } }
    }

    func details(_ book: LibraryBook) -> BookFields {
        var fields = self[book].fields
        guard let read = details[book], edits.isEmpty || edits[book.storageID] == nil else { return fields }
        if fields.author.isEmpty { fields.author = read.author }
        if fields.year.isEmpty { fields.year = read.year }
        return fields
    }

    func invalidate() {
        generation += 1
        work.values.forEach { $0.cancel() }
        work.removeAll()
        versions.removeAll()
        loaded.removeAll()
    }

    subscript(_ book: LibraryBook) -> BookInfo {
        var info = loaded[book.url] ?? BookInfo()
        if !edits.isEmpty, let edited = edits[book.storageID] { info.fields = edited }
        if info.fields.title.isEmpty { info.fields.title = book.title }
        return info
    }

    func coverURL(for book: LibraryBook) -> URL? {
        self[book].fields.coverID.map { covers.appending(path: $0.uuidString + ".png") }
    }

    func save(_ fields: BookFields, for book: LibraryBook, cover: CoverChange) throws {
        var updated = fields
        let previous = coverURL(for: book)
        switch cover {
        case .unchanged:
            updated.coverID = self[book].fields.coverID
        case .original:
            updated.coverID = nil
        case .replace(let image):
            let id = UUID()
            try FileManager.default.createDirectory(at: covers, withIntermediateDirectories: true)
            try image.png.write(to: covers.appending(path: id.uuidString + ".png"), options: .atomic)
            updated.coverID = id
        }
        save(updated, for: book)
        if let previous, previous != coverURL(for: book) { try? FileManager.default.removeItem(at: previous) }
    }

    func save(_ fields: BookFields, for book: LibraryBook) {
        edits[book.storageID] = fields
        defaults.set(try? JSONEncoder().encode(edits), forKey: "raven.bookEdits")
        didChange?(book)
    }
}
#endif
