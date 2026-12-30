import XCTest
@testable import Raven

final class LibraryTests: XCTestCase {
    func testMixedLibraryGroupsAudioAndKeepsDocumentsSeparate() throws {
        let fm = FileManager.default
        let root = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let album = root.appendingPathComponent("Vol. 1", isDirectory: true)
        try fm.createDirectory(at: album, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: root) }
        for path in ["Vol. 1/10.wav", "Vol. 1/2.wav", "Vol. 1/Story.EPUB", "Solo.wav", ".hidden.pdf", "art.jpg"] {
            try Data().write(to: root.appendingPathComponent(path))
        }
        let folder = try XCTUnwrap(BookFolder(url: root))
        let books = LibraryBook.scan([folder])
        XCTAssertEqual(books.map(\.title), ["Solo", "Story", "Vol. 1"])
        XCTAssertEqual(books.map(\.isAudio), [true, false, true])
        XCTAssertEqual(books.last?.files.map(\.lastPathComponent), ["2.wav", "10.wav"])
    }

    func testSingleFilesAreOneBookEachAndAFolderKeepsItsOwn() throws {
        let fm = FileManager.default
        let root = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let shelf = root.appendingPathComponent("Shelf", isDirectory: true)
        try fm.createDirectory(at: shelf, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: root) }
        let names = ["Alpha.mp3", "Bravo.mp4", "Charlie.epub", "Shelf/Delta.m4b"]
        for name in names { try Data().write(to: root.appendingPathComponent(name)) }
        let picked = try names.map { try XCTUnwrap(BookFolder(url: root.appendingPathComponent($0))) }
        let books = LibraryBook.scan(picked)
        XCTAssertEqual(books.map(\.title), ["Alpha", "Bravo", "Charlie", "Delta"])
        XCTAssertEqual(books.map(\.isAudio), [true, true, false, true])
        let folder = try XCTUnwrap(BookFolder(url: shelf))
        for order in [picked + [folder], [folder] + picked] {
            let all = LibraryBook.scan(order)
            XCTAssertEqual(all.map(\.title), ["Alpha", "Bravo", "Charlie", "Delta"])
            XCTAssertEqual(all.last?.root.lastPathComponent, "Shelf")
        }
        XCTAssertNil(AppModel.problem(with: picked[1].url, formats: ImportFormat.all))
        XCTAssertNotNil(AppModel.problem(with: picked[2].url, formats: 0))
        XCTAssertNotNil(AppModel.problem(with: root.appendingPathComponent("photo.jpg"), formats: ImportFormat.all))
    }

    @MainActor func testCompletionAndResetSurviveRelaunch() async throws {
        let suite = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let file = URL(fileURLWithPath: "/sample.wav")
        let book = LibraryBook(url: file, root: file.deletingLastPathComponent(), files: [file], isAudio: true)
        let player = BookPlayer(defaults: defaults)
        player.setCompleted(book, true)
        let restored = BookPlayer(defaults: defaults)
        XCTAssertEqual(Shelf.status(restored.marks[file.path]), .completed)
        restored.setCompleted(book, false)
        XCTAssertEqual(Shelf.status(BookPlayer(defaults: defaults).marks[file.path]), .new)
        XCTAssertEqual(Shelf.status(Bookmark(track: 1, seconds: 12)), .current)
    }
}

extension LibraryTests {
    func testImportOptionsRecognizeAliasesAndRespectDisabledFormats() {
        let mask = ImportFormat.all & ~ImportFormat.html.bit
        for ext in ["md", "markdown", "DOCX", "txt", "rtf", "epub", "pdf"] {
            XCTAssertTrue(ImportFormat.allows(ext, mask: mask))
        }
        for ext in ["html", "htm", "xhtml", "doc", "jpg"] {
            XCTAssertFalse(ImportFormat.allows(ext, mask: mask))
        }
    }
}

extension LibraryTests {
    func testLayoutsUseAvailableWidthAndRespectColumnChoice() {
        for layout in LibraryLayout.allCases where layout != .list {
            XCTAssertEqual(layout.columnCount(width: 1000, preferred: 6), 6)
            XCTAssertLessThan(layout.columnCount(width: 390, preferred: 6), 6)
            XCTAssertGreaterThan(layout.columnCount(width: 1150, preferred: 0), layout.columnCount(width: 600, preferred: 0))
            XCTAssertEqual(layout.columnCount(width: 0, preferred: 0), 1)
        }
        XCTAssertEqual(LibraryLayout.list.columnCount(width: 1000, preferred: 6), 1)
        XCTAssertEqual(LibraryLayout.wood.columnCount(width: 871, preferred: 0), 6)
    }

    func testArtworkChoicesFromOlderVersions() {
        let name = "raven.tests.artwork"
        let defaults = UserDefaults(suiteName: name)!
        defer { defaults.removePersistentDomain(forName: name) }
        defaults.set("vinyl", forKey: PreferenceKey.artworkStyle)
        ArtworkStyle.migrate(in: defaults)
        XCTAssertEqual(defaults.string(forKey: PreferenceKey.artworkStyle), "disc")
        defaults.set(false, forKey: PreferenceKey.artworkEnabled)
        ArtworkStyle.migrate(in: defaults)
        XCTAssertEqual(defaults.string(forKey: PreferenceKey.artworkStyle), "standard")
        defaults.set("spine", forKey: PreferenceKey.artworkStyle)
        ArtworkStyle.migrate(in: defaults)
        XCTAssertEqual(defaults.string(forKey: PreferenceKey.artworkStyle), "spine")
    }

    func testDiscsAreRoundInEveryLayout() {
        for layout in LibraryLayout.allCases {
            for audio in [true, false] {
                let ratio = { (style: ArtworkStyle?) in
                    layout.coverPlacement.aspectRatio(audio: audio, artwork: CGSize(width: 320, height: 400), style: style)
                }
                XCTAssertEqual(ratio(.disc), 1)
                XCTAssertEqual(ratio(.standard), ratio(nil))
                XCTAssertEqual(ratio(.spine), ratio(nil))
            }
        }
    }

    func testWoodShelfKeepsCoverProportionsWithinShelfLimits() {
        let wood = LibraryLayout.wood.coverPlacement
        XCTAssertEqual(wood.aspectRatio(audio: true, artwork: CGSize(width: 320, height: 400)), 0.8)
        XCTAssertEqual(wood.aspectRatio(audio: false, artwork: CGSize(width: 100, height: 500)), 0.6)
        XCTAssertEqual(wood.aspectRatio(audio: true, artwork: CGSize(width: 600, height: 200)), 1.2)
        XCTAssertEqual(wood.aspectRatio(audio: true, artwork: nil), 1)
        XCTAssertEqual(wood.aspectRatio(audio: false, artwork: .zero), 0.75)
        XCTAssertEqual(LibraryLayout.adaptive.coverPlacement.aspectRatio(audio: true, artwork: CGSize(width: 320, height: 400)), 1)
    }

    func testOldDenseLayoutKeepsItsColumnCount() throws {
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        defaults.set("dense", forKey: PreferenceKey.layout)
        LibraryLayout.migrate(in: defaults)
        XCTAssertEqual(defaults.string(forKey: PreferenceKey.layout), LibraryLayout.grid.rawValue)
        XCTAssertEqual(defaults.integer(forKey: PreferenceKey.columns), 3)
    }
}

extension LibraryTests {
    @MainActor func testReadingStatusSurvivesChangingLibraries() throws {
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let file = FileManager.default.temporaryDirectory.appending(path: "sample.epub")
        let book = LibraryBook(url: file, root: file.deletingLastPathComponent(), files: [file], isAudio: false)
        let player = BookPlayer(defaults: defaults)
        player.markReading(book)
        XCTAssertEqual(Shelf.status(BookPlayer(defaults: defaults).marks[file.path]), .current)
        player.setCompleted(book, true)
        player.markReading(book)
        XCTAssertEqual(Shelf.status(player.marks[file.path]), .completed)
        player.setCompleted(book, false)
        XCTAssertEqual(Shelf.status(player.marks[file.path]), .new)
    }
}
