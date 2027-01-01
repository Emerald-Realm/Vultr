#if os(macOS)
import AppKit

/// How the book prints a piece of text.
struct TextStyle: OptionSet, Hashable, Sendable {
    let rawValue: UInt8
    static let italic = TextStyle(rawValue: 1)
    static let bold = TextStyle(rawValue: 2)
    static let heading = TextStyle(rawValue: 4)
    static let largeHeading = TextStyle(rawValue: 8)

    func font(from base: NSFont) -> NSFont {
        let scale = contains(.largeHeading) ? 1.4 : contains(.heading) ? 1.18 : 1
        let size = base.pointSize * scale
        var traits = base.fontDescriptor.symbolicTraits
        if contains(.italic) { traits.insert(.italic) }
        if contains(.bold) { traits.insert(.bold) }
        return NSFont(descriptor: base.fontDescriptor.withSymbolicTraits(traits), size: size)
            ?? NSFontManager.shared.convert(base, toSize: size)
    }
}

/// A styled piece of a chapter's text, counted in UTF-16 units.
struct TextMark: Equatable, Sendable {
    let range: NSRange
    let style: TextStyle
}

/// Text that grows piece by piece and keeps the style of each piece.
struct StyledText {
    private var units = [UInt16]()
    private var styles = [TextStyle]()

    mutating func append(_ text: String, _ style: TextStyle = []) {
        units.append(contentsOf: text.utf16)
        styles.append(contentsOf: repeatElement(style, count: units.count - styles.count))
    }

    /// The text without blank lines and without spaces at the ends of lines.
    func trimmed() -> (text: String, marks: [TextMark]) {
        var kept = [Int]()
        var line = [Int]()
        func isSpace(_ unit: UInt16) -> Bool { Unicode.Scalar(unit).map(CharacterSet.whitespaces.contains) ?? false }
        func close() {
            let trimmed = line.drop { isSpace(units[$0]) }
            if let last = trimmed.lastIndex(where: { !isSpace(units[$0]) }) {
                if !kept.isEmpty { kept.append(-1) }
                kept.append(contentsOf: trimmed[...last])
            }
            line.removeAll(keepingCapacity: true)
        }
        for (index, unit) in units.enumerated() {
            if unit == 10 { close() } else { line.append(index) }
        }
        close()
        var marks = [TextMark]()
        var start = 0
        var current = TextStyle()
        for (offset, index) in kept.enumerated() {
            let style = index < 0 ? [] : styles[index]
            guard style != current else { continue }
            if !current.isEmpty { marks.append(TextMark(range: NSRange(location: start, length: offset - start), style: current)) }
            start = offset
            current = style
        }
        if !current.isEmpty { marks.append(TextMark(range: NSRange(location: start, length: kept.count - start), style: current)) }
        return (String(decoding: kept.map { $0 < 0 ? 10 : units[$0] }, as: UTF16.self), marks)
    }
}

/// The part of CSS that makes text italic or bold. Many books mark italics only with a class.
struct BookCSS {
    private struct Part {
        var name: String?
        var id: String?
        var classes = [String]()

        func matches(_ node: XMLElement) -> Bool {
            if let name, node.localName?.lowercased() != name { return false }
            if let id, node.attribute(forName: "id")?.stringValue != id { return false }
            guard !classes.isEmpty else { return true }
            let own = (node.attribute(forName: "class")?.stringValue ?? "").split(whereSeparator: \.isWhitespace)
            return classes.allSatisfy { wanted in own.contains { $0 == wanted } }
        }
    }

    private struct Rule {
        let parts: [Part]
        let weight: Int
        let italic: Bool?
        let bold: Bool?
    }

    private var rules = [Rule]()

    init(_ css: String = "") {
        let text = css.replacing(#/\/\*[\s\S]*?\*\//#, with: "").replacing(#/@(?:charset|import|namespace)[^;{}]*;/#, with: "")
        for block in text.matches(of: #/([^{}]+)\{([^{}]*)\}/#) {
            let (italic, bold) = Self.declared(String(block.2))
            guard italic != nil || bold != nil else { continue }
            for selector in block.1.split(separator: ",") {
                guard let parts = Self.parts(selector) else { continue }
                let weight = parts.reduce(0) { $0 + ($1.id == nil ? 0 : 100) + 10 * $1.classes.count + ($1.name == nil ? 0 : 1) }
                rules.append(Rule(parts: parts, weight: weight, italic: italic, bold: bold))
            }
        }
        // A later rule wins over an earlier one of the same weight.
        rules = rules.enumerated().sorted { ($0.element.weight, $0.offset) < ($1.element.weight, $1.offset) }.map(\.element)
    }

    func apply(to node: XMLElement, style: inout TextStyle) {
        for rule in rules where Self.matches(rule.parts, node) { Self.set(&style, rule.italic, rule.bold) }
        if let own = node.attribute(forName: "style")?.stringValue {
            let (italic, bold) = Self.declared(own)
            Self.set(&style, italic, bold)
        }
    }

    private static func set(_ style: inout TextStyle, _ italic: Bool?, _ bold: Bool?) {
        if let italic { if italic { style.insert(.italic) } else { style.remove(.italic) } }
        if let bold { if bold { style.insert(.bold) } else { style.remove(.bold) } }
    }

    private static func declared(_ text: String) -> (Bool?, Bool?) {
        var italic: Bool?
        var bold: Bool?
        for line in text.split(separator: ";") {
            let pair = line.split(separator: ":", maxSplits: 1).map {
                $0.replacing("!important", with: "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            }
            guard pair.count == 2 else { continue }
            let words = pair[1].split(whereSeparator: \.isWhitespace)
            switch pair[0] {
            case "font-style" where pair[1] != "inherit": italic = words.contains { $0 == "italic" || $0 == "oblique" }
            case "font-weight" where pair[1] != "inherit": bold = pair[1] == "bold" || pair[1] == "bolder" || (Int(pair[1]) ?? 0) >= 600
            case "font" where pair[1] != "inherit":
                italic = words.contains { $0 == "italic" || $0 == "oblique" }
                bold = words.contains { $0 == "bold" }
            default: break
            }
        }
        return (italic, bold)
    }

    /// Nil for a selector with states, attributes or siblings, which no book needs for plain text.
    private static func parts(_ selector: Substring) -> [Part]? {
        var result = [Part]()
        for word in selector.replacing(">", with: " ").split(whereSeparator: \.isWhitespace) {
            guard let match = word.wholeMatch(of: #/(\*|[A-Za-z][\w-]*)?((?:[.#][\w-]+)*)/#) else { return nil }
            var part = Part()
            if let name = match.1, name != "*" { part.name = name.lowercased() }
            for piece in match.2.matches(of: #/([.#])([\w-]+)/#) {
                if piece.1 == "#" { part.id = String(piece.2) } else { part.classes.append(String(piece.2)) }
            }
            result.append(part)
        }
        return result.isEmpty ? nil : result
    }

    private static func matches(_ parts: [Part], _ node: XMLElement) -> Bool {
        guard let last = parts.last, last.matches(node) else { return false }
        var wanted = parts.dropLast()
        var above = node.parent as? XMLElement
        while let part = wanted.last, let element = above {
            if part.matches(element) { wanted.removeLast() }
            above = element.parent as? XMLElement
        }
        return wanted.isEmpty
    }
}
#endif
