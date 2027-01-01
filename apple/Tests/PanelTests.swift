import XCTest
@testable import Raven

final class PanelTests: XCTestCase {
    func testPanelsStayInsideTheWindow() {
        let window = CGRect(x: 0, y: 0, width: 760, height: 520)
        let size = CGSize(width: 300, height: 420)
        for anchor in [
            CGRect(x: 4, y: 4, width: 36, height: 36),
            CGRect(x: 720, y: 60, width: 36, height: 36),
            CGRect(x: 380, y: 480, width: 36, height: 36),
            CGRect(x: 700, y: 250, width: 36, height: 36)
        ] {
            let frame = PanelPlacement.frame(for: size, anchor: anchor, in: window)
            XCTAssertTrue(window.contains(frame), "\(frame) for \(anchor)")
            XCTAssertGreaterThan(frame.height, 150)
        }
        let low = PanelPlacement.frame(for: size, anchor: CGRect(x: 380, y: 480, width: 36, height: 36), in: window)
        XCTAssertLessThanOrEqual(low.maxY, 480, "A button near the bottom opens its panel upwards")
        let tiny = CGRect(x: 0, y: 0, width: 220, height: 180)
        XCTAssertTrue(tiny.contains(PanelPlacement.frame(for: size, anchor: CGRect(x: 180, y: 90, width: 36, height: 36), in: tiny)))
    }
}

final class LibrarySortTests: XCTestCase {
    private let books = ["Ash", "birch 10", "Birch 2", "Cedar"]

    private func facts(_ title: String) -> SortFacts {
        switch title {
        case "Ash": SortFacts(title: title, author: "Moss", year: "1999", opened: .distantPast)
        case "birch 10": SortFacts(title: title, author: "", year: "2020")
        case "Birch 2": SortFacts(title: title, author: "Fern", year: "")
        default: SortFacts(title: title, author: "Moss", year: "2001", opened: .now)
        }
    }

    func testEveryOrderWorksInBothDirections() {
        func arranged(_ sort: LibrarySort, _ reversed: Bool) -> [String] { sort.arrange(books.shuffled(), reversed: reversed, facts: facts) }
        XCTAssertEqual(arranged(.title, false), ["Ash", "Birch 2", "birch 10", "Cedar"])
        XCTAssertEqual(arranged(.title, true), ["Cedar", "birch 10", "Birch 2", "Ash"])
        XCTAssertEqual(arranged(.author, false), ["Birch 2", "Ash", "Cedar", "birch 10"])
        XCTAssertEqual(arranged(.author, true), ["Ash", "Cedar", "Birch 2", "birch 10"])
        XCTAssertEqual(arranged(.published, false), ["birch 10", "Cedar", "Ash", "Birch 2"])
        XCTAssertEqual(arranged(.published, true), ["Ash", "Cedar", "birch 10", "Birch 2"])
        XCTAssertEqual(arranged(.recent, false), ["Cedar", "Ash", "Birch 2", "birch 10"])
    }

    func testOldTitleChoicesKeepTheirOrder() throws {
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        for (old, reversed) in [("Title A–Z", false), ("Title Z–A", true)] {
            defaults.set(old, forKey: PreferenceKey.sort)
            LibrarySort.migrate(in: defaults)
            XCTAssertEqual(defaults.string(forKey: PreferenceKey.sort), LibrarySort.title.rawValue)
            XCTAssertEqual(defaults.bool(forKey: PreferenceKey.sortReversed), reversed)
        }
    }
}
