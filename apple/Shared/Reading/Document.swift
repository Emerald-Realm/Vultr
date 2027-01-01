#if os(macOS)
import AppKit
import PDFKit
import ZIPFoundation

struct Chapter: Sendable {
    let title: String
    let text: String
    /// The pieces of the text that are not plain.
    var marks = [TextMark]()

    init(title: String, text: String, marks: [TextMark] = []) {
        self.title = title
        self.text = text
        self.marks = marks
    }

    init(title: String, styled: StyledText) {
        let (text, marks) = styled.trimmed()
        self.init(title: title, text: text, marks: marks)
    }

    /// How far a place is through the whole book, from 0 to 1. Long chapters count for more than short ones.
    static func progress(_ chapters: [Chapter], index: Int, fraction: Double, pages: Bool = false) -> Double {
        guard chapters.indices.contains(index) else { return 0 }
        if pages { return Double(index + 1) / Double(chapters.count) }
        let lengths = chapters.map { Double($0.text.utf8.count) }
        let total = lengths.reduce(0, +)
        guard total > 0 else { return 0 }
        return min(1, (lengths[..<index].reduce(0, +) + fraction * lengths[index]) / total)
    }

    var paragraphs: [String] {
        text.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }
}

enum DocumentError: LocalizedError {
    case unreadable, tooLarge, missingCore
    var errorDescription: String? {
        switch self {
        case .unreadable: "Raven couldn’t read this document. Check that the file is complete and unlocked."
        case .tooLarge: "This document is too large to open safely."
        case .missingCore: "EPUB requires the shared Raven reader. Build the app with the Kotlin framework."
        }
    }
}

enum DocumentReader {
    static func load(_ book: LibraryBook) throws -> [Chapter] {
        let scoped = book.root.startAccessingSecurityScopedResource()
        defer { if scoped { book.root.stopAccessingSecurityScopedResource() } }
        let file = book.url
        let head = try FileHandle(forReadingFrom: file)
        defer { try? head.close() }
        let prefix = try head.read(upToCount: 8) ?? Data()
        if prefix.starts(with: "%PDF".utf8) {
            guard let pdf = PDFDocument(url: file), !pdf.isLocked, pdf.pageCount > 0 else { throw DocumentError.unreadable }
            return (0..<pdf.pageCount).map { Chapter(title: "Page \($0 + 1)", text: pdf.page(at: $0)?.string ?? "") }
        }
        if prefix.starts(with: [0x50, 0x4b, 3, 4]) {
            let archive = try DocumentArchive(url: file)
            if archive.contains("META-INF/container.xml") { return try archive.epub() }
            return try archive.word()
        }
        guard try head.seekToEnd() <= 32 * 1024 * 1024 else { throw DocumentError.tooLarge }
        let data = try Data(contentsOf: file)
        if prefix.starts(with: "{\\rtf".utf8) {
            guard let text = NSAttributedString(rtf: data, documentAttributes: nil) else { throw DocumentError.unreadable }
            return [Chapter(title: book.title, styled: styled(text))]
        }
        guard let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .utf16) else {
            throw DocumentError.unreadable
        }
        if ["html", "htm", "xhtml"].contains(file.pathExtension.lowercased()) || text.prefix(256).localizedCaseInsensitiveContains("<html") {
            return [Chapter(title: book.title, styled: try body(text))]
        }
        var chapters = [Chapter]()
        var title = book.title
        var lines = [String]()
        let markdown = ["md", "markdown"].contains(file.pathExtension.lowercased())
        func chapter() -> Chapter {
            guard markdown else { return Chapter(title: title, text: lines.joined(separator: "\n")) }
            var text = StyledText()
            lines.forEach { append(markdown: $0, to: &text) }
            return Chapter(title: title, styled: text)
        }
        for line in text.components(separatedBy: .newlines) {
            if line.hasPrefix("# ") || line.range(of: #"(?i)^chapter\s+(?:\d+|[ivxlcdm]+)\b.{0,90}$"#, options: .regularExpression) != nil {
                if !lines.joined().isEmpty { chapters.append(chapter()) }
                lines = []
                title = line.hasPrefix("# ") ? String(line.dropFirst(2)) : line
            } else {
                lines.append(line)
            }
        }
        if !lines.joined().isEmpty || chapters.isEmpty { chapters.append(chapter()) }
        return chapters
    }

    private static func append(markdown line: String, to text: inout StyledText) {
        let heading = line.hasPrefix("##")
        let source = heading ? line.drop { $0 == "#" || $0 == " " } : line[...]
        let options = AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        if let parsed = try? AttributedString(markdown: String(source), options: options) {
            for run in parsed.runs {
                let intent = run.inlinePresentationIntent ?? []
                var style = heading ? TextStyle([.bold, .heading]) : []
                if intent.contains(.emphasized) { style.insert(.italic) }
                if intent.contains(.stronglyEmphasized) { style.insert(.bold) }
                text.append(String(parsed[run.range].characters), style)
            }
        } else { text.append(String(source)) }
        text.append("\n")
    }

    private static func styled(_ source: NSAttributedString) -> StyledText {
        var text = StyledText()
        source.enumerateAttribute(.font, in: NSRange(location: 0, length: source.length)) { font, range, _ in
            let traits = (font as? NSFont)?.fontDescriptor.symbolicTraits ?? []
            var style = TextStyle()
            if traits.contains(.italic) { style.insert(.italic) }
            if traits.contains(.bold) { style.insert(.bold) }
            text.append(source.attributedSubstring(from: range).string, style)
        }
        return text
    }

    static func bodyText(_ html: String) throws -> String { try body(html).trimmed().text }

    static func body(_ html: String, css: BookCSS? = nil) throws -> StyledText {
        let css = css ?? BookCSS(styleSheets(in: html))
        // With an XML header, the parser drops the spaces between inline tags and joins the words.
        let markup = html.replacingOccurrences(of: #"^\s*<\?xml[^>]*\?>"#, with: "", options: .regularExpression)
        let document = try XMLDocument(xmlString: markup, options: [.documentTidyHTML, .documentTidyXML, .nodeLoadExternalEntitiesNever])
        guard let body = try document.nodes(forXPath: "//*[local-name()='body']").first ?? document.rootElement() else {
            throw DocumentError.unreadable
        }
        var text = StyledText()
        func visit(_ node: XMLNode, _ outer: TextStyle) {
            if node.kind == .text {
                text.append((node.stringValue ?? "").replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression), outer)
                return
            }
            let name = node.localName?.lowercased() ?? ""
            if ["head", "title", "script", "style", "noscript", "svg"].contains(name) { return }
            let block = ["p", "li", "br", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "div", "section", "tr"].contains(name)
            var style = outer
            switch name {
            case "i", "em", "cite", "dfn", "address": style.insert(.italic)
            case "b", "strong", "th": style.insert(.bold)
            case "h1", "h2": style.formUnion([.bold, .largeHeading])
            case "h3", "h4", "h5", "h6": style.formUnion([.bold, .heading])
            default: break
            }
            if let element = node as? XMLElement { css.apply(to: element, style: &style) }
            if block { text.append("\n") }
            node.children?.forEach { visit($0, style) }
            if block { text.append("\n") }
        }
        visit(body, [])
        return text
    }

    /// The style sheets that are written inside a page.
    static func styleSheets(in html: String) -> String {
        html.matches(of: #/(?i)<style\b[^>]*>([\s\S]*?)<\/style>/#).map { String($0.1) }.joined(separator: "\n")
    }
}

final class DocumentArchive {
    let zip: Archive
    private var remaining = 64 * 1024 * 1024

    init(url: URL) throws { zip = try Archive(url: url, accessMode: .read) }
    func contains(_ path: String) -> Bool { zip[path] != nil }

    private func read(_ path: String) throws -> String {
        guard let entry = zip[path], entry.type == .file else { throw DocumentError.unreadable }
        guard entry.uncompressedSize <= min(remaining, 24 * 1024 * 1024) else { throw DocumentError.tooLarge }
        var data = Data()
        let checksum = try zip.extract(entry) { bytes in
            try Task.checkCancellation()
            guard bytes.count <= remaining else { throw DocumentError.tooLarge }
            remaining -= bytes.count
            data.append(bytes)
        }
        guard checksum == entry.checksum, let value = String(data: data, encoding: .utf8) else { throw DocumentError.unreadable }
        return value
    }

    private func xml(_ path: String) throws -> XMLDocument {
        try XMLDocument(xmlString: read(path), options: [.nodeLoadExternalEntitiesNever])
    }

    private func packagePath() throws -> String {
        let container = try xml("META-INF/container.xml")
        guard let path = try container.nodes(forXPath: "//*[local-name()='rootfile']/@full-path").first?.stringValue else {
            throw DocumentError.unreadable
        }
        return contains(path) ? path : path.removingPercentEncoding ?? path
    }

    func fields() throws -> BookFields {
        let package = try xml(packagePath())
        func field(_ name: String) -> String {
            let value = try? package.nodes(forXPath: "//*[local-name()='metadata']/*[local-name()='\(name)']").first?.stringValue
            return value?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        }
        let summary = field("description")
        return BookFields(title: field("title"), author: field("creator"), year: String(field("date").prefix(4)),
                          summary: summary.contains("<") ? (try? DocumentReader.bodyText(summary)) ?? summary : summary)
    }

    func epub() throws -> [Chapter] {
        let path = try packagePath()
        let package = try xml(path)
        var items = [String: String]()
        var nav = [String]()
        var ncx = [String]()
        var sheets = [String]()
        for case let item as XMLElement in try package.nodes(forXPath: "//*[local-name()='manifest']/*[local-name()='item']") {
            guard let id = item.attribute(forName: "id")?.stringValue,
                  let href = item.attribute(forName: "href")?.stringValue else { continue }
            let dir = (path as NSString).deletingLastPathComponent
            let resolved = URL(fileURLWithPath: "/" + dir, isDirectory: true)
                .appendingPathComponent(href.removingPercentEncoding ?? href).standardizedFileURL.path
            let name = String(resolved.dropFirst())
            items[id] = name
            if item.attribute(forName: "properties")?.stringValue?.split(whereSeparator: \.isWhitespace).contains("nav") == true {
                nav.append(name)
            }
            if item.attribute(forName: "media-type")?.stringValue == "application/x-dtbncx+xml" || name.lowercased().hasSuffix(".ncx") {
                ncx.append(name)
            }
            if item.attribute(forName: "media-type")?.stringValue == "text/css" || name.lowercased().hasSuffix(".css") { sheets.append(name) }
        }
        let references = try package.nodes(forXPath: "//*[local-name()='spine']/*[local-name()='itemref']/@idref")
        var spine = [String]()
        var files = [String: String]()
        for ref in references {
            guard let id = ref.stringValue, let name = items[id], files[name] == nil, contains(name) else { continue }
            files[name] = try read(name)
            spine.append(name)
        }
        if let id = try package.nodes(forXPath: "//*[local-name()='spine']/@toc").first?.stringValue, let name = items[id] {
            ncx.insert(name, at: 0)
        }
        var tocPaths = [String]()
        for name in nav + ncx where !tocPaths.contains(name) && contains(name) {
            if files[name] == nil {
                do { files[name] = try read(name) }
                catch DocumentError.unreadable { continue }
            }
            tocPaths.append(name)
        }
        // A damaged style sheet costs the italics, not the book.
        let css = sheets.compactMap { try? read($0) }.joined(separator: "\n")
        let result = try SharedCore.chapters(spine: spine, files: files, tocPaths: tocPaths, css: css)
        guard !result.isEmpty else { throw DocumentError.unreadable }
        return result
    }

    func word() throws -> [Chapter] {
        let document = try xml("word/document.xml")
        var chapters = [Chapter]()
        var title = "Opening"
        var lines = StyledText()
        var empty = true
        for paragraph in try document.nodes(forXPath: "//*[local-name()='p']") {
            let text = try paragraph.nodes(forXPath: ".//*[local-name()='t']").compactMap(\.stringValue).joined()
            let style = try paragraph.nodes(forXPath: ".//*[local-name()='pStyle']/@*[local-name()='val']").first?.stringValue
            if style == "Heading1" || style == "Title" {
                if !empty { chapters.append(Chapter(title: title, styled: lines)) }
                title = text
                lines = StyledText()
                empty = true
            } else if !text.isEmpty {
                empty = false
                let heading: TextStyle = style?.hasPrefix("Heading") == true ? [.bold, .heading] : []
                for run in try paragraph.nodes(forXPath: ".//*[local-name()='r']") {
                    let piece = try run.nodes(forXPath: "./*[local-name()='t']").compactMap(\.stringValue).joined()
                    lines.append(piece, heading.union(try self.style(of: run)))
                }
                lines.append("\n")
            }
        }
        if !empty { chapters.append(Chapter(title: title, styled: lines)) }
        guard !chapters.isEmpty else { throw DocumentError.unreadable }
        return chapters
    }

    private func style(of run: XMLNode) throws -> TextStyle {
        func isOn(_ name: String) throws -> Bool {
            guard let tag = try run.nodes(forXPath: "./*[local-name()='rPr']/*[local-name()='\(name)']").first as? XMLElement else { return false }
            let value = try tag.nodes(forXPath: "@*[local-name()='val']").first?.stringValue
            return !["0", "false", "off"].contains(value ?? "")
        }
        var style = TextStyle()
        if try isOn("i") { style.insert(.italic) }
        if try isOn("b") { style.insert(.bold) }
        return style
    }
}
#endif
