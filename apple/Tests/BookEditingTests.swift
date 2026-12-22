#if os(macOS)
import ImageIO
import XCTest
@testable import Raven

final class BookEditingTests: XCTestCase {
    func testFindsAndCleansDescriptionsAndDeduplicatesSources() async throws {
        let lookup = BookLookup { url in
            switch url.host {
            case "www.googleapis.com":
                let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems
                XCTAssertEqual(query?.first { $0.name == "q" }?.value, "intitle:Test & Sample inauthor:Test Writer")
                return Data(#"{"items":[{"volumeInfo":{"title":"Sample","description":"<p>One &amp; two.</p><p>This is a sample description of a generated test volume.</p>"}},{"volumeInfo":{"description":"Too short"}}]}"#.utf8)
            case "openlibrary.org":
                switch url.path {
                case "/search.json":
                    return Data(#"{"docs":[{"key":"/works/OL22W"},{"key":"/works/OL32W"},{"key":"//invalid.test"}]}"#.utf8)
                case "/works/OL22W.json":
                    return Data(#"{"description":"One and two. This is an independent [sample](https://example.org/) for testing.\n----------\nExtra"}"#.utf8)
                case "/works/OL32W.json":
                    return Data(#"{"description":{"value":"One & two. This is a sample description of a generated test volume."}}"#.utf8)
                default: break
                }
            default: break
            }
            XCTFail("Unexpected endpoint")
            throw URLError(.badURL)
        }
        let results = try await lookup.find(.description, title: " Test_&_Sample [Unabridged] (M4B) ", author: " Test Writer ")
        XCTAssertEqual(results.map(\.source), ["Google Books", "Open Library"])
        guard results.count == 2, case .text(let first) = results[0].value, case .text(let second) = results[1].value else {
            return XCTFail("Expected descriptions")
        }
        XCTAssertEqual(first, "One & two.\nThis is a sample description of a generated test volume.")
        XCTAssertEqual(second, "One and two. This is an independent sample for testing.")
    }

    func testCoverSearchCanUseJustOneProvider() async throws {
        let lookup = BookLookup { url in
            guard url.host == "openlibrary.org" else { throw URLError(.badServerResponse) }
            return Data(#"{"docs":[{"title":"Sample","cover_i":123},{"title":"No art"}]}"#.utf8)
        }
        let matches = try await lookup.find(.cover, title: "Test", author: "")
        XCTAssertEqual(matches.count, 1)
        guard case .image(let url) = try XCTUnwrap(matches.first).value else { return XCTFail("Expected cover") }
        XCTAssertEqual(url.host, "covers.openlibrary.org")
        XCTAssertEqual(url.path, "/b/id/123-L.jpg")
    }

    func testEmptyTitleDoesNotContactProvidersAndOfflineFailureIsReported() async throws {
        let empty = BookLookup { _ in XCTFail("Unexpected search"); return Data() }
        let matches = try await empty.find(.description, title: " [MP3] ", author: "")
        XCTAssertTrue(matches.isEmpty)
        let offline = BookLookup { _ in throw URLError(.notConnectedToInternet) }
        do {
            _ = try await offline.find(.description, title: "Example", author: "")
            XCTFail("Expected offline failure")
        } catch { XCTAssertTrue(error is URLError) }
    }

    @MainActor func testCoverCanBeReplacedAndResetWithoutChangingBook() throws {
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        let folder = URL.temporaryDirectory.appending(path: name, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer {
            defaults.removePersistentDomain(forName: name)
            try? FileManager.default.removeItem(at: folder)
        }
        let url = folder.appending(path: "sample.txt")
        let untouched = Data("Synthetic text".utf8)
        try untouched.write(to: url)
        let book = LibraryBook(url: url, root: folder, files: [url], isAudio: false)
        let store = BookInfoStore(defaults, covers: folder)
        let fields = BookFields(title: "Example", summary: "Test description")
        let artwork = try CoverImage(file: XCTUnwrap(BadgeImage.url(index: 0, withHours: false)))
        try store.save(fields, for: book, cover: .replace(artwork))
        let reloaded = BookInfoStore(defaults, covers: folder)
        let first = try XCTUnwrap(reloaded.coverURL(for: book))
        XCTAssertEqual(try Data(contentsOf: first), artwork.png)
        XCTAssertEqual(reloaded[book].fields.summary, fields.summary)
        try reloaded.save(fields, for: book, cover: .unchanged)
        XCTAssertEqual(reloaded.coverURL(for: book), first)
        try reloaded.save(fields, for: book, cover: .replace(artwork))
        XCTAssertFalse(FileManager.default.fileExists(atPath: first.path))
        let second = try XCTUnwrap(reloaded.coverURL(for: book))
        try reloaded.save(fields, for: book, cover: .original)
        XCTAssertNil(reloaded.coverURL(for: book))
        XCTAssertFalse(FileManager.default.fileExists(atPath: second.path))
        XCTAssertEqual(try Data(contentsOf: url), untouched)
        XCTAssertThrowsError(try CoverImage(data: untouched))
    }
}
#endif
