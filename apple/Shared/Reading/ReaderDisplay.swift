#if os(macOS)
import SwiftUI

enum Paper: String, CaseIterable, Codable {
    case system = "System", light = "Light", sepia = "Sepia", dark = "Dark", black = "Black"
    var colors: (Color, Color) {
        switch self {
        case .system: (RavenColor.bgMain, RavenColor.title)
        case .light: (.white, Color(white: 0.10))
        case .sepia: (Color(red: 0.957, green: 0.925, blue: 0.847), Color(red: 0.231, green: 0.184, blue: 0.125))
        case .dark: (Color(white: 0.071), Color(white: 0.89))
        case .black: (.black, Color(white: 0.816))
        }
    }
}

struct ReadingStyle: Equatable, Codable {
    var paper = Paper.system
    var size = 18.0
    var typeface = "Serif"
    var pages = false
    var passage = false
    var follow = true
    var lineHeight = 1.5
    var paragraphSpacing = 0.8
    var horizontal = 20.0
    var vertical = 24.0
    var alignment = "Left"

    var font: NSFont {
        switch typeface {
        case "Monospace": .monospacedSystemFont(ofSize: size, weight: .regular)
        case "Sans": .systemFont(ofSize: size)
        default: NSFont(name: "Georgia", size: size) ?? .systemFont(ofSize: size)
        }
    }

    static func load(_ key: String) -> Self? {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(Self.self, from: $0) }
    }
}

struct ReaderDisplay: View {
    @Binding var style: ReadingStyle
    @Binding var bookOnly: Bool
    let close: () -> Void
    @State private var more = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("Display").font(RavenFont.font(19, .semibold))
                Spacer()
                Button("Done", action: close).buttonStyle(RavenButton(primary: true, compact: true))
            }
            HStack {
                ForEach(Paper.allCases, id: \.self) { paper in
                    Button { style.paper = paper } label: {
                        VStack {
                            Text("Aa").font(.title2).foregroundStyle(paper.colors.1)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(paper.colors.0, in: RoundedRectangle(cornerRadius: 8))
                                .overlay(RoundedRectangle(cornerRadius: 8).stroke(style.paper == paper ? RavenColor.primary : RavenColor.borderStrong, lineWidth: 2))
                            Text(paper.rawValue).font(RavenFont.font(12))
                        }
                    }.buttonStyle(.plain)
                }
            }
            option("Text size") {
                HStack {
                    Text("\(Int(style.size)) pt").monospacedDigit()
                    Stepper("Text size", value: $style.size, in: 12...36)
                }
            }
            option("Font") {
                Segments(label: "Font", options: ["Serif", "Sans", "Monospace"].map { ($0, $0) }, selection: $style.typeface)
            }
            option("Page turning") {
                Segments(label: "Page turning", options: [("Scroll", false), ("Pages", true)], selection: $style.pages)
            }
            option("Read-along") {
                Segments(label: "Read-along", options: [("Sentence", false), ("Passage", true)], selection: $style.passage)
            }
            option("Audio follows page") {
                Toggle("Audio follows page", isOn: $style.follow).help("Audio follows my page turns")
            }
            Button { more.toggle() } label: {
                HStack(spacing: 6) {
                    Image(systemName: "chevron.right").font(.system(size: 11, weight: .semibold))
                        .rotationEffect(.degrees(more ? 90 : 0))
                    Text("More options")
                    Spacer()
                }.frame(minHeight: 28).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityValue(more ? "Expanded" : "Collapsed")
            if more {
                VStack(alignment: .leading, spacing: 14) {
                    option("Line height") { Slider(value: $style.lineHeight, in: 1...2.4) { Text("Line height") } }
                    option("Paragraph spacing") { Slider(value: $style.paragraphSpacing, in: 0...2) { Text("Paragraph spacing") } }
                    option("Side margins") { Slider(value: $style.horizontal, in: 0...72) { Text("Side margins") } }
                    option("Vertical margins") { Slider(value: $style.vertical, in: 0...96) { Text("Vertical margins") } }
                    option("Alignment") {
                        Segments(label: "Alignment", options: ["Left", "Justified", "Center"].map { ($0, $0) }, selection: $style.alignment)
                    }
                    option("Only for this book") { Toggle("Only for this book", isOn: $bookOnly) }
                }
            }
        }
        .toggleStyle(.switch)
        .frame(width: Self.labelWidth + Self.gap + Self.controlWidth).padding(18)
        // The menu is always as tall as its rows, so nothing scrolls or crops.
        .fixedSize().controlSize(.large)
    }

    private static let labelWidth = 132.0
    private static let gap = 48.0
    private static let controlWidth = 248.0

    /// Every row shares one label column and one control column.
    private func option<Control: View>(_ label: String, @ViewBuilder control: () -> Control) -> some View {
        HStack(spacing: Self.gap) {
            Text(label).lineLimit(1).frame(width: Self.labelWidth, alignment: .leading)
            control().labelsHidden().frame(width: Self.controlWidth, alignment: .trailing)
        }
    }
}

/// A segmented control that fills its column. The SwiftUI picker shrinks to fit its labels.
private struct Segments<Value: Equatable>: NSViewRepresentable {
    let label: String
    let options: [(String, Value)]
    @Binding var selection: Value

    final class Target: NSObject {
        var pick: (Int) -> Void = { _ in }
        @objc func changed(_ sender: NSSegmentedControl) { pick(sender.selectedSegment) }
    }

    func makeCoordinator() -> Target { Target() }

    func makeNSView(context: Context) -> NSSegmentedControl {
        let view = NSSegmentedControl(labels: options.map(\.0), trackingMode: .selectOne,
                                      target: context.coordinator, action: #selector(Target.changed))
        view.segmentDistribution = .fillEqually
        view.controlSize = .large
        view.setAccessibilityLabel(label)
        return view
    }

    func updateNSView(_ view: NSSegmentedControl, context: Context) {
        context.coordinator.pick = { selection = options[$0].1 }
        view.selectedSegment = options.firstIndex { $0.1 == selection } ?? -1
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: NSSegmentedControl, context: Context) -> CGSize? {
        let fit = nsView.intrinsicContentSize
        return CGSize(width: proposal.width ?? fit.width, height: fit.height)
    }
}

/// Where a chapter opens: the saved place, or the edge the reader scrolled in from.
enum Arrival { case saved, top, end }

struct ChapterText: NSViewRepresentable {
    let chapter: Chapter
    var nextTitle: String?
    var arrival = Arrival.saved
    let style: ReadingStyle
    let active: Int?
    let page: Int
    let onSentence: (Int) -> Void
    let turn: (Int) -> Void
    var onProgress: (Double) -> Void = { _ in }
    let positionKey: String

    func makeNSView(context: Context) -> ReaderScrollView {
        let view = ReaderScrollView(chapter: chapter, nextTitle: nextTitle, arrival: arrival, positionKey: positionKey)
        view.page = page
        if !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion {
            view.alphaValue = 0
            DispatchQueue.main.async {
                NSAnimationContext.runAnimationGroup { $0.duration = 0.2; view.animator().alphaValue = 1 }
            }
        }
        return view
    }

    static func dismantleNSView(_ view: ReaderScrollView, coordinator: ()) {
        view.onProgress = nil
        view.savePosition()
    }

    func updateNSView(_ view: ReaderScrollView, context: Context) {
        view.text.onSentence = onSentence
        view.turn = turn
        view.onProgress = onProgress
        let changed = view.style != style
        if changed { view.apply(style) }
        if view.page != page {
            let direction = page > view.page ? 1 : -1
            view.page = page
            DispatchQueue.main.async { view.advance(direction) }
        }
        if changed || active != view.active { view.highlight(active) }
    }
}

final class ReaderTextView: NSTextView {
    var ranges: [NSRange] = []
    var passages: [NSRange] = []
    var marks: [TextMark] = []
    var onSentence: ((Int) -> Void)?

    override func mouseDown(with event: NSEvent) {
        if event.clickCount == 2 {
            let index = characterIndexForInsertion(at: convert(event.locationInWindow, from: nil))
            if let n = ranges.firstIndex(where: { NSLocationInRange(index, $0) }) { onSentence?(n) }
        }
        super.mouseDown(with: event)
    }
}

/// One chapter in a centered column, then a blank page that names the next chapter.
/// The scroll view fills the window, so its scroll bar stays at the window edge.
final class ReaderScrollView: NSScrollView {
    private final class Page: NSView { override var isFlipped: Bool { true } }

    static let columnWidth = 810.0
    let text = ReaderTextView(usingTextLayoutManager: false)
    let divider: NSTextField?
    var turn: ((Int) -> Void)?
    var onProgress: ((Double) -> Void)?
    var page = 0
    private(set) var style: ReadingStyle?
    private(set) var active: Int?
    private(set) var textHeight = 0.0
    private let nextTitle: String?
    private let positionKey: String
    private var arrival: Arrival?
    private var laidOut = NSSize.zero
    private var arranging = false
    /// The first line in view. It stays the same when the window or the text style changes.
    private enum Spot: Equatable { case text(Int), divider }
    private var spot = Spot.text(0)
    private var pendingSave: DispatchWorkItem?
    private static let headroom = 8.0
    private var armed = false
    private var lastMove = Date.distantPast
    private var lastTurn = Date.distantPast
    /// Drops the rest of the gesture that turned the chapter, so it cannot scroll the new one.
    private static var settling = false
    private static var lastChapterTurn = Date.distantPast

    init(chapter: Chapter, nextTitle: String?, arrival: Arrival, positionKey: String) {
        self.nextTitle = nextTitle
        self.arrival = arrival
        self.positionKey = positionKey
        divider = nextTitle.map { _ in NSTextField(wrappingLabelWithString: "") }
        super.init(frame: .zero)
        drawsBackground = false
        text.drawsBackground = false
        text.isEditable = false
        text.isSelectable = true
        text.isVerticallyResizable = false
        text.isHorizontallyResizable = false
        text.textContainer?.widthTracksTextView = true
        text.textContainer?.heightTracksTextView = false
        let content = NSMutableString(capacity: chapter.text.utf8.count)
        let source = chapter.text as NSString
        var cursor = 0
        var mark = 0
        for paragraph in chapter.paragraphs {
            let start = content.length
            for sentence in SharedCore.sentences(paragraph) {
                if content.length > start { content.append(" ") }
                let shown = NSRange(location: content.length, length: sentence.utf16.count)
                text.ranges.append(shown)
                let found = source.range(of: sentence, options: .literal, range: NSRange(location: cursor, length: source.length - cursor))
                if found.location != NSNotFound {
                    while mark < chapter.marks.count, chapter.marks[mark].range.upperBound <= found.location { mark += 1 }
                    for piece in chapter.marks[mark...] {
                        guard let part = piece.range.intersection(found) else { break }
                        text.marks.append(TextMark(range: NSRange(location: shown.location + part.location - found.location, length: part.length),
                                                   style: piece.style))
                    }
                    cursor = found.upperBound
                }
                content.append(sentence)
            }
            text.passages.append(NSRange(location: start, length: content.length - start))
            content.append("\n")
        }
        text.string = content as String
        let document = Page()
        document.addSubview(text)
        if let divider { document.addSubview(divider) }
        documentView = document
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }

    var offset: Double { contentView.bounds.minY }
    private var textBottom: Double { max(0, textHeight - contentSize.height) }
    private var bottom: Double { max(0, (documentView?.frame.height ?? 0) - contentSize.height) }

    func move(to y: Double) {
        contentView.scroll(to: NSPoint(x: 0, y: min(bottom, max(0, y))))
        reflectScrolledClipView(contentView)
    }

    /// How far the reader is through this chapter, from 0 to 1.
    var fraction: Double {
        if spot == .divider { return 1 }
        if textBottom > 0 { return min(1, max(0, offset / textBottom)) }
        return divider == nil ? 1 : 0
    }

    func savePosition() {
        pendingSave?.cancel()
        pendingSave = nil
        guard textHeight > 0, arrival == nil else { return }
        UserDefaults.standard.set(character(at: min(offset, textBottom)), forKey: positionKey + ".text")
        onProgress?(fraction)
    }

    override func reflectScrolledClipView(_ clip: NSClipView) {
        super.reflectScrolledClipView(clip)
        guard !arranging, arrival == nil, textHeight > 0, contentSize == laidOut else { return }
        noteSpot()
        // Save while reading, so that quitting Raven does not lose the place.
        guard pendingSave == nil else { return }
        let save = DispatchWorkItem { [weak self] in self?.savePosition() }
        pendingSave = save
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5, execute: save)
    }

    private func noteSpot() {
        spot = divider != nil && offset > textBottom + contentSize.height / 2 ? .divider : .text(character(at: min(offset, textBottom)))
    }

    private func character(at y: Double) -> Int {
        guard let manager = text.layoutManager, let container = text.textContainer, manager.numberOfGlyphs > 0 else { return 0 }
        let top = y - text.textContainerInset.height
        guard top > 0 else { return 0 }
        let glyph = manager.glyphIndex(for: NSPoint(x: 0, y: top + Self.headroom + 1), in: container)
        var line = NSRange()
        manager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: &line)
        return manager.characterIndexForGlyph(at: line.location)
    }

    private func position(of character: Int) -> Double {
        guard character > 0, let manager = text.layoutManager, manager.numberOfGlyphs > 0 else { return 0 }
        let glyph = min(manager.numberOfGlyphs - 1, manager.glyphIndexForCharacter(at: min(character, text.string.utf16.count - 1)))
        let line = manager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: nil)
        return min(textBottom, line.minY + text.textContainerInset.height - Self.headroom)
    }

    func apply(_ style: ReadingStyle) {
        self.style = style
        hasVerticalScroller = !style.pages
        text.textContainerInset = NSSize(width: style.horizontal, height: style.vertical)
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineHeightMultiple = style.lineHeight
        paragraph.paragraphSpacing = style.size * style.paragraphSpacing
        paragraph.alignment = style.alignment == "Justified" ? .justified : style.alignment == "Center" ? .center : .left
        let ink = NSColor(style.paper.colors.1)
        if let storage = text.textStorage {
            storage.setAttributes([.font: style.font, .foregroundColor: ink, .paragraphStyle: paragraph],
                                  range: NSRange(location: 0, length: storage.length))
            let fonts = Dictionary(uniqueKeysWithValues: Set(text.marks.map(\.style)).map { ($0, $0.font(from: style.font)) })
            for mark in text.marks { storage.addAttribute(.font, value: fonts[mark.style] as Any, range: mark.range) }
        }
        if let divider, let nextTitle {
            let centered = NSMutableParagraphStyle()
            centered.alignment = .center
            centered.paragraphSpacing = 10
            let label = NSMutableAttributedString(string: "Next chapter\n", attributes: [
                .font: NSFont.systemFont(ofSize: 13), .foregroundColor: ink.withAlphaComponent(0.65), .paragraphStyle: centered])
            label.append(NSAttributedString(string: nextTitle, attributes: [
                .font: NSFontManager.shared.convert(style.font, toSize: style.size * 1.5), .foregroundColor: ink, .paragraphStyle: centered]))
            divider.attributedStringValue = label
        }
        laidOut = .zero
        arrange()
    }

    override func tile() {
        super.tile()
        arrange()
    }

    private func arrange() {
        let size = contentSize
        guard !arranging, style != nil, size.width > 0, size.height > 0, size != laidOut,
              let document = documentView, let manager = text.layoutManager, let container = text.textContainer else { return }
        arranging = true
        defer { arranging = false }
        laidOut = size
        let width = min(size.width, Self.columnWidth)
        let left = ((size.width - width) / 2).rounded()
        text.setFrameSize(NSSize(width: width, height: max(1, text.frame.height)))
        manager.ensureLayout(for: container)
        // The text fills at least one screen, so the chapter page never shows beside it.
        textHeight = max(size.height, ceil(manager.usedRect(for: container).height + 2 * text.textContainerInset.height))
        text.frame = NSRect(x: left, y: 0, width: width, height: textHeight)
        document.setFrameSize(NSSize(width: size.width, height: textHeight + (divider == nil ? 0 : size.height)))
        if let divider {
            let limit = max(1, width - 48)
            let fitted = divider.sizeThatFits(NSSize(width: limit, height: .greatestFiniteMagnitude))
            divider.frame = NSRect(x: left + (width - limit) / 2, y: textHeight + max(0, (size.height - fitted.height) / 2),
                                   width: limit, height: fitted.height)
        }
        if let arrival {
            self.arrival = nil
            switch arrival {
            case .saved:
                if let saved = UserDefaults.standard.object(forKey: positionKey + ".text") as? Int {
                    spot = .text(saved)
                } else {
                    // Older versions saved a distance in points.
                    spot = .text(character(at: min(textBottom, UserDefaults.standard.double(forKey: positionKey))))
                }
            case .top: spot = .text(0)
            case .end: spot = divider == nil ? .text(character(at: textBottom)) : .divider
            }
            showSpot()
            if active != nil { reveal(); noteSpot() }
            DispatchQueue.main.async { [weak self] in self?.savePosition() }
        } else {
            showSpot()
        }
    }

    private func showSpot() {
        switch spot {
        case .text(let character): move(to: position(of: character))
        case .divider: move(to: bottom)
        }
    }

    func highlight(_ sentence: Int?) {
        active = sentence
        guard let manager = text.layoutManager else { return }
        manager.removeTemporaryAttribute(.backgroundColor, forCharacterRange: NSRange(location: 0, length: text.string.utf16.count))
        guard let sentence, text.ranges.indices.contains(sentence) else { return }
        let line = text.ranges[sentence]
        let range = style?.passage == true ? text.passages.first { NSLocationInRange(line.location, $0) } ?? line : line
        manager.addTemporaryAttribute(.backgroundColor, value: NSColor(RavenColor.primary).withAlphaComponent(0.28), forCharacterRange: range)
        if arrival == nil { reveal() }
    }

    private func reveal() {
        if let active, text.ranges.indices.contains(active) { text.scrollRangeToVisible(text.ranges[active]) }
    }

    override func scrollWheel(with event: NSEvent) {
        let now = Date()
        let began = event.phase.contains(.began) || event.phase.contains(.mayBegin)
        let wheel = event.phase.isEmpty && event.momentumPhase.isEmpty
        if began || (wheel && now.timeIntervalSince(Self.lastChapterTurn) > 0.65) { Self.settling = false }
        if Self.settling { return }
        let direction = event.scrollingDeltaY < 0 ? 1 : -1
        let pages = style?.pages == true
        let atEdge = direction > 0 ? offset >= bottom - 1 : offset <= 1
        // Only a new gesture that starts at the edge turns the chapter. The gesture that reached the edge stops there.
        if began { armed = offset >= bottom - 1 || offset <= 1 }
        if wheel { armed = now.timeIntervalSince(lastMove) > 0.4 }
        if !atEdge { lastMove = now }
        if event.momentumPhase.isEmpty, abs(event.scrollingDeltaY) > (wheel ? 0 : 3), now.timeIntervalSince(lastTurn) > 0.65,
           pages || (atEdge && armed) {
            lastTurn = now
            advance(direction)
        } else if !pages {
            super.scrollWheel(with: event)
        }
    }

    /// Moves one screen. The chapter page is always a stop of its own.
    func advance(_ direction: Int) {
        let step = max(1, contentSize.height - 28)
        if direction > 0 {
            if offset < textBottom - 1 { move(to: min(textBottom, offset + step)) }
            else if offset < bottom - 1 { move(to: bottom) }
            else { turnChapter(1) }
        } else {
            if offset > textBottom + 1 { move(to: textBottom) }
            else if offset > 1 { move(to: offset - step) }
            else { turnChapter(-1) }
        }
    }

    private func turnChapter(_ direction: Int) {
        Self.settling = true
        Self.lastChapterTurn = Date()
        turn?(direction)
    }
}
#endif
