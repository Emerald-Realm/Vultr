import XCTest
import AVFoundation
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
    @MainActor func testLocalSpeechProducesPlayableAudioAndCues() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = dir.appendingPathComponent("test.m4a")
        let voice = try XCTUnwrap(AVSpeechSynthesisVoice(language: "en-US"))
        let sample = String(repeating: "One sentence. Another sentence. ", count: 17)
        try await SpeechWriter().render(Chapter(title: "Test", text: sample), voice: voice.identifier, rate: 0.5, to: file) { _ in }
        let audio = try AVAudioPlayer(contentsOf: file)
        XCTAssertGreaterThan(audio.duration, 0.1)
        let cues = try JSONDecoder().decode([SpokenLine].self, from: Data(contentsOf: file.appendingPathExtension("json")))
        XCTAssertEqual(cues.count, SharedCore.isUsingKotlin ? 34 : 1)
        if SharedCore.isUsingKotlin { XCTAssertGreaterThan(cues.last?.start ?? 0, 0) }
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
}
