import XCTest
import PDFKit
import SwiftUI
import ZIPFoundation
@testable import Raven

final class ReaderTests: XCTestCase {
    func testEpubChapterBoundaryInsideSharedContainer() throws {
        try XCTSkipUnless(SharedCore.isUsingKotlin, "Build RavenShared to exercise EPUB reading")
        let xhtml = """
        <?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>Ignored</title></head>
        <body><div>
        <p>Opening paragraph.</p>
        <h2 id="next">Next</h2><p>Another paragraph.</p>
        </div></body></html>
        """
        let toc = "<nav><a href='part.xhtml'>First</a><a href='part.xhtml#next'>Second</a></nav>"
        let chapters = try SharedCore.chapters(spine: ["part.xhtml"], files: ["part.xhtml": xhtml, "nav.xhtml": toc],
                                               tocPaths: ["nav.xhtml"])
        XCTAssertEqual(chapters.map(\.title), ["First", "Second"])
        XCTAssertEqual(chapters.map(\.text), ["Opening paragraph.", "Next\nAnother paragraph."])
    }

    func testSharedContentsSplitsAnchorsAndJoinsContinuation() throws {
        try XCTSkipUnless(SharedCore.isUsingKotlin, "Build RavenShared to exercise EPUB reading")
        var files = [
            "a": "<html><head><title>Ignore</title></head><body><p id='one'>First &amp; only.</p><p id='two'>Second.</p></body></html>",
            "b": "<html><body><p>Continued.</p></body></html>"
        ]
        files["nav.xhtml"] = "<nav><a href='a#one'>One</a><a href='a#two'>Two</a></nav>"
        let result = try SharedCore.chapters(spine: ["a", "b", "b"], files: files, tocPaths: ["nav.xhtml"])
        XCTAssertEqual(result.map(\.title), ["One", "Two"])
        XCTAssertEqual(result.map(\.text), ["First & only.", "Second.\nContinued."])
        XCTAssertEqual(SharedCore.sentences("First. Second!"), ["First.", "Second!"])
    }

    func testSpacesAroundInlineTagsSurviveAnXMLHeader() throws {
        for header in ["", "<?xml version='1.0' encoding='utf-8'?>\n"] {
            let html = header + "<html xmlns='http://www.w3.org/1999/xhtml'><head><title>x</title></head><body><p><span>one </span><i>two</i> <span>three</span></p></body></html>"
            XCTAssertEqual(try DocumentReader.bodyText(html), "one two three")
        }
    }

    func testSentencesKeepSpacedAndLeadingEllipses() throws {
        try XCTSkipUnless(SharedCore.isUsingKotlin, "Build RavenShared to split sentences")
        XCTAssertEqual(SharedCore.sentences("The list ends . . . with this. Go on."),
                       ["The list ends . . .", "with this.", "Go on."])
        XCTAssertEqual(SharedCore.sentences("...and one more."), ["...and one more."])
    }

    func testOnlyVisibleBodyIsSpoken() throws {
        let html = "<html><head><title>Skip</title></head><body><style>p{}</style><p>One &amp; two &#x2014; three.</p><script>skip()</script></body></html>"
        XCTAssertEqual(try DocumentReader.bodyText(html), "One & two — three.")
    }
}

extension ReaderTests {
    func testEpub2UsesNCXAndDecodesRelativeFileNames() throws {
        let result = try readEPUB([
            "OPS/content.opf": "<package><manifest><item id='nav' href='nav/toc.ncx'/><item id='s' href='section%201.xhtml'/></manifest><spine><itemref idref='s'/></spine></package>",
            "OPS/nav/toc.ncx": "<ncx><navMap><navPoint><navLabel><text>Section one</text></navLabel><content src='../section%201.xhtml'/></navPoint></navMap></ncx>",
            "OPS/section 1.xhtml": "<html><head><title>Skip this</title></head><body><p>Sample text.</p></body></html>"
        ])
        XCTAssertEqual(result.map(\.title), ["Section one"])
        XCTAssertEqual(result.map(\.text), ["Sample text."])
    }

    func testEpubFallsBackToDeclaredNCXWhenNavigationHasNoReadableTargets() throws {
        let result = try readEPUB([
            "OPS/content.opf": """
            <package><manifest>
            <item id="nav" href="nav.xhtml" properties="nav"/>
            <item id="other" href="other.ncx"/>
            <item id="toc" href="contents.xml" media-type="application/x-dtbncx+xml"/>
            <item id="cover" href="cover.xhtml"/><item id="s" href="text.xhtml"/>
            </manifest><spine toc="toc"><itemref idref="cover"/><itemref idref="s"/></spine></package>
            """,
            "OPS/nav.xhtml": "<nav epub:type='toc'><a href='missing'>Broken</a></nav>",
            "OPS/other.ncx": "<ncx><navMap><navPoint><navLabel><text>Old</text></navLabel><content src='text.xhtml'/></navPoint></navMap></ncx>",
            "OPS/contents.xml": """
            <ncx><navMap>
            <navPoint><navLabel><text>First</text></navLabel><content src='text.xhtml#one'/></navPoint>
            <navPoint><navLabel><text>Second</text></navLabel><content src='text.xhtml#two'/></navPoint>
            </navMap></ncx>
            """,
            "OPS/cover.xhtml": "<html><body><img src='cover.jpg'/></body></html>",
            "OPS/text.xhtml": "<?xml version='1.0'?><html><body><div><p id='one'>Start</p><p id='two'>End</p></div></body></html>"
        ])
        XCTAssertEqual(result.map(\.title), ["First", "Second"])
        XCTAssertEqual(result.map(\.text), ["Start", "End"])
    }

    private func readEPUB(_ files: [String: String]) throws -> [Chapter] {
        try XCTSkipUnless(SharedCore.isUsingKotlin, "Build RavenShared to exercise EPUB reading")
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("fixture.epub")
        let zip = try Archive(url: url, accessMode: .create)
        var entries = files
        entries["META-INF/container.xml"] = "<container><rootfiles><rootfile full-path='OPS/content.opf'/></rootfiles></container>"
        for (path, content) in entries {
            let data = Data(content.utf8)
            try zip.addEntry(with: path, type: .file, uncompressedSize: Int64(data.count)) { offset, count in
                data.subdata(in: Int(offset)..<Int(offset) + count)
            }
        }
        return try DocumentReader.load(LibraryBook(url: url, root: dir, files: [url], isAudio: false))
    }
}

extension ReaderTests {
    @MainActor private func reader(_ text: String, next: String?, arrival: Arrival, key: String) -> ReaderScrollView {
        let view = ReaderScrollView(chapter: Chapter(title: "One", text: text), nextTitle: next, arrival: arrival, positionKey: key)
        view.setFrameSize(NSSize(width: 1200, height: 600))
        view.apply(ReadingStyle())
        view.layoutSubtreeIfNeeded()
        return view
    }

    @MainActor func testChapterPageSitsBetweenChapters() throws {
        let key = "raven.test." + UUID().uuidString
        defer { UserDefaults.standard.removeObject(forKey: key) }
        let long = String(repeating: "A line of sample text for the reader.\n", count: 120)
        let view = reader(long, next: "Two", arrival: .top, key: key)
        var turns = [Int]()
        view.turn = { turns.append($0) }
        XCTAssertGreaterThan(view.textHeight, 1200)
        XCTAssertEqual(view.documentView?.frame.width, view.contentSize.width)
        XCTAssertEqual(view.text.frame.midX, view.contentSize.width / 2, accuracy: 1)
        XCTAssertEqual(view.text.frame.width, ReaderScrollView.columnWidth)

        var stops = 0
        while view.offset < view.textHeight - 1, stops < 50 { view.advance(1); stops += 1 }
        XCTAssertEqual(view.offset, view.textHeight, accuracy: 1)
        XCTAssertEqual(turns, [])
        let title = try XCTUnwrap(view.divider)
        XCTAssertTrue(title.stringValue.hasSuffix("Two"))
        XCTAssertEqual(title.frame.midY, view.offset + view.contentSize.height / 2, accuracy: 1)

        view.setFrameSize(NSSize(width: 700, height: 500))
        view.layoutSubtreeIfNeeded()
        XCTAssertEqual(view.offset, view.textHeight, accuracy: 1, "Resizing keeps the chapter page in view")
        view.savePosition()
        view.advance(1)
        XCTAssertEqual(turns, [1])
        view.advance(-1)
        XCTAssertEqual(view.offset, view.textHeight - view.contentSize.height, accuracy: 1)

        let reopened = reader(long, next: "Two", arrival: .saved, key: key)
        XCTAssertLessThanOrEqual(reopened.offset, reopened.textHeight - reopened.contentSize.height + 1)
        XCTAssertGreaterThan(reopened.offset, 0)
        let back = reader("Short.", next: "Two", arrival: .end, key: key)
        XCTAssertEqual(back.offset, back.textHeight, accuracy: 1)
    }

    @MainActor func testLastChapterHasNoChapterPage() {
        let view = reader("Short.", next: nil, arrival: .top, key: "raven.test.last")
        var turns = [Int]()
        view.turn = { turns.append($0) }
        XCTAssertNil(view.divider)
        XCTAssertEqual(view.documentView?.frame.height, CGFloat(view.textHeight))
        view.advance(1)
        XCTAssertEqual(turns, [1])
    }

    @MainActor func testOneScrollGestureStopsOnTheChapterPage() throws {
        let long = String(repeating: "A line of sample text for the reader.\n", count: 60)
        let view = reader(long, next: "Two", arrival: .top, key: "raven.test.gesture")
        var turns = [Int]()
        view.turn = { turns.append($0) }
        // Core Graphics scroll phases: 1 began, 2 changed, 4 ended.
        func scroll(_ delta: Int32, phase: Int64) throws {
            let event = try XCTUnwrap(CGEvent(scrollWheelEvent2Source: nil, units: .pixel, wheelCount: 1, wheel1: delta, wheel2: 0, wheel3: 0))
            event.setIntegerValueField(.scrollWheelEventIsContinuous, value: 1)
            event.setIntegerValueField(.scrollWheelEventScrollPhase, value: phase)
            view.scrollWheel(with: try XCTUnwrap(NSEvent(cgEvent: event)))
        }
        view.move(to: view.textHeight - 100)
        try scroll(-40, phase: 1)
        for _ in 0..<10 { try scroll(-40, phase: 2) }
        try scroll(0, phase: 4)
        view.move(to: view.textHeight)
        try scroll(-40, phase: 2)
        XCTAssertEqual(turns, [], "The gesture that reaches the chapter page stays there")
        try scroll(-40, phase: 1)
        XCTAssertEqual(turns, [1])
        try scroll(-40, phase: 2)
        XCTAssertEqual(turns, [1], "One gesture turns one chapter")
    }

    @MainActor func testReadingPlaceSurvivesReopeningAndLayoutChanges() async throws {
        let key = "raven.test." + UUID().uuidString
        defer { UserDefaults.standard.removeObject(forKey: key + ".text") }
        let text = (0..<200).map { "Paragraph \($0) has enough words to wrap when the window is narrow and the text is large." }.joined(separator: "\n")
        func top(_ view: ReaderScrollView) -> String {
            let manager = view.text.layoutManager!, y = view.offset - view.text.textContainerInset.height + 9
            let glyph = manager.glyphIndex(for: NSPoint(x: 0, y: y), in: view.text.textContainer!)
            let string = view.text.string as NSString
            return string.substring(with: string.paragraphRange(for: NSRange(location: manager.characterIndexForGlyph(at: glyph), length: 0)))
        }
        let view = reader(text, next: "Two", arrival: .top, key: key)
        var progress = [Double]()
        view.onProgress = { progress.append($0) }
        view.move(to: view.textHeight * 0.6)
        let place = top(view)
        // No teardown here: the place must be stored while the reader is still open.
        try await Task.sleep(for: .seconds(0.7))
        XCTAssertEqual(try XCTUnwrap(progress.last), view.offset / (view.textHeight - view.contentSize.height), accuracy: 0.001)

        let narrow = ReaderScrollView(chapter: Chapter(title: "One", text: text), nextTitle: "Two", arrival: .saved, positionKey: key)
        var large = ReadingStyle()
        large.size = 26
        narrow.setFrameSize(NSSize(width: 60, height: 40))
        narrow.apply(large)
        narrow.setFrameSize(NSSize(width: 640, height: 500))
        XCTAssertEqual(top(narrow), place)
        narrow.setFrameSize(NSSize(width: 1300, height: 900))
        narrow.apply(ReadingStyle())
        XCTAssertEqual(top(narrow), place)
        for _ in 0..<3 {
            narrow.savePosition()
            let again = reader(text, next: "Two", arrival: .saved, key: key)
            XCTAssertEqual(top(again), place, "Reopening does not drift")
        }
    }

    func testBookProgressWeighsChaptersByLength() {
        let chapters = [Chapter(title: "A", text: String(repeating: "a", count: 100)), Chapter(title: "B", text: String(repeating: "b", count: 300))]
        XCTAssertEqual(Chapter.progress(chapters, index: 0, fraction: 0), 0)
        XCTAssertEqual(Chapter.progress(chapters, index: 1, fraction: 0.5), 0.625, accuracy: 0.0001)
        XCTAssertEqual(Chapter.progress(chapters, index: 1, fraction: 1), 1)
        XCTAssertEqual(Chapter.progress(chapters, index: 0, fraction: 0, pages: true), 0.5)
    }

    @MainActor func testEbookProgressIsKeptWhenTheBookIsOpenedAgain() throws {
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let url = URL(fileURLWithPath: "/sample/Sample.epub")
        let book = LibraryBook(url: url, root: url.deletingLastPathComponent(), files: [url], isAudio: false)
        // The format before e-book progress existed.
        defaults.set(Data(#"{"/sample/Sample.epub":{"track":0,"seconds":0,"duration":0,"completed":false,"updated":0}}"#.utf8), forKey: "raven.positions")
        let player = BookPlayer(defaults: defaults)
        XCTAssertNotNil(player.marks[url.path])
        player.setProgress(book, 0.4)
        player.markReading(book)
        XCTAssertEqual(BookPlayer(defaults: defaults).marks[url.path]?.progress, 0.4)
    }

    @MainActor func testPDFOpensOnTheSavedPageAndReportsPageTurns() async throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".pdf")
        defer { try? FileManager.default.removeItem(at: url) }
        var box = CGRect(x: 0, y: 0, width: 300, height: 400)
        let pdf = try XCTUnwrap(CGContext(url as CFURL, mediaBox: &box, nil))
        for _ in 0..<5 { pdf.beginPDFPage(nil); pdf.endPDFPage() }
        pdf.closePDF()
        var turns = [Int]()
        let book = LibraryBook(url: url, root: url.deletingLastPathComponent(), files: [url], isAudio: false)
        let host = NSHostingView(rootView: PDFPageView(book: book, index: 3) { turns.append($0) })
        let window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 500, height: 600), styleMask: [.borderless], backing: .buffered, defer: false)
        window.isReleasedWhenClosed = false
        window.contentView = host
        host.layoutSubtreeIfNeeded()
        try await Task.sleep(for: .seconds(0.5))
        func find(_ view: NSView) -> PDFView? { view as? PDFView ?? view.subviews.lazy.compactMap(find).first }
        let view = try XCTUnwrap(find(host))
        XCTAssertEqual(turns, [])
        XCTAssertEqual(view.currentPage?.label, "4")
        view.goToNextPage(nil)
        try await Task.sleep(for: .seconds(0.2))
        XCTAssertEqual(turns.first, 4)
        window.close()
    }
}

extension ReaderTests {
    private func pieces(_ chapter: Chapter, _ style: TextStyle) -> [String] {
        chapter.marks.filter { $0.style.contains(style) }.map { (chapter.text as NSString).substring(with: $0.range) }
    }

    func testItalicsFromTagsClassesAndInlineStyles() throws {
        let page = """
        <html><head><style>p.note em { font-style: normal }</style></head><body>
        <h2>The <em>Heron</em></h2>
        <p>She read <em>The Long Night</em> twice. <span class="it">Why now?</span> he thought.</p>
        <p class="letter">A whole letter, <i class="plain">not this</i>.</p>
        <p>One <span style="font-style: oblique">leaning</span> word and <b>one strong</b>.</p>
        </body></html>
        """
        let css = "@charset 'utf-8'; /* .gone { font-style: italic } */ .it, .letter { font-style: italic } .plain { font-style: normal !important }"
        let chapters = try readEPUB([
            "OPS/content.opf": "<package><manifest><item id='s' href='one.xhtml'/><item id='c' href='book.css' media-type='text/css'/></manifest><spine><itemref idref='s'/></spine></package>",
            "OPS/one.xhtml": page,
            "OPS/book.css": css
        ])
        let chapter = try XCTUnwrap(chapters.first)
        XCTAssertEqual(pieces(chapter, .italic), ["Heron", "The Long Night", "Why now?", "A whole letter, ", ".", "leaning"])
        XCTAssertEqual(pieces(chapter, .bold), ["The ", "Heron", "one strong"])
        XCTAssertFalse(chapter.text.contains("font-style"))
    }

    func testItalicsInWordAndMarkdown() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let word = dir.appendingPathComponent("fixture.docx")
        let xml = """
        <w:document xmlns:w="w"><w:body><w:p><w:r><w:t xml:space="preserve">She read </w:t></w:r><w:r><w:rPr><w:i/></w:rPr><w:t>The Long Night</w:t></w:r>\
        <w:r><w:rPr><w:i w:val="0"/></w:rPr><w:t>.</w:t></w:r></w:p></w:body></w:document>
        """
        let zip = try Archive(url: word, accessMode: .create)
        try zip.addEntry(with: "word/document.xml", type: .file, uncompressedSize: Int64(xml.utf8.count)) { offset, count in
            Data(xml.utf8).subdata(in: Int(offset)..<Int(offset) + count)
        }
        let markdown = dir.appendingPathComponent("fixture.md")
        try "She read *The Long Night* and **slept**.".write(to: markdown, atomically: true, encoding: .utf8)
        for file in [word, markdown] {
            let chapter = try XCTUnwrap(try DocumentReader.load(LibraryBook(url: file, root: dir, files: [file], isAudio: false)).first)
            XCTAssertEqual(pieces(chapter, .italic), ["The Long Night"], file.pathExtension)
        }
    }

    @MainActor func testReaderShowsItalicsWithASlantedFont() throws {
        var source = StyledText()
        source.append("She read ")
        source.append("The Long Night", .italic)
        source.append(" twice.\nAnd slept.")
        let view = ReaderScrollView(chapter: Chapter(title: "One", styled: source), nextTitle: nil, arrival: .saved, positionKey: UUID().uuidString)
        view.setFrameSize(NSSize(width: 900, height: 600))
        let storage = try XCTUnwrap(view.text.textStorage)
        let found = (storage.string as NSString).range(of: "The Long Night")
        func isSlanted(_ location: Int) -> Bool {
            (storage.attribute(.font, at: location, effectiveRange: nil) as? NSFont)?.fontDescriptor.symbolicTraits.contains(.italic) == true
        }
        for typeface in ["Serif", "Sans", "Monospace"] {
            view.apply(ReadingStyle(typeface: typeface))
            XCTAssertTrue(isSlanted(found.location) && isSlanted(found.upperBound - 1), typeface)
            XCTAssertFalse(isSlanted(found.location - 1) || isSlanted(found.upperBound), typeface)
        }
    }
}
