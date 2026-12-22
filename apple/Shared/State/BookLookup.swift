#if os(macOS)
import Foundation
import ImageIO
import UniformTypeIdentifiers

enum CoverChange {
    case unchanged, original, replace(CoverImage)
}

struct CoverImage: Sendable {
    let preview: CGImage
    let png: Data

    init(file: URL) throws {
        let scoped = file.startAccessingSecurityScopedResource()
        defer { if scoped { file.stopAccessingSecurityScopedResource() } }
        try self.init(source: CGImageSourceCreateWithURL(file as CFURL, nil))
    }

    init(data: Data) throws {
        try self.init(source: CGImageSourceCreateWithData(data as CFData, nil))
    }

    // Re-encode just the oriented pixels. Do not keep the original location or camera metadata.
    private init(source: CGImageSource?) throws {
        let bytes = NSMutableData()
        guard let source, let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 1600,
            kCGImageSourceCreateThumbnailWithTransform: true
        ] as CFDictionary), let output = CGImageDestinationCreateWithData(bytes, UTType.png.identifier as CFString, 1, nil)
        else { throw CocoaError(.fileReadCorruptFile) }
        CGImageDestinationAddImage(output, image, nil)
        guard CGImageDestinationFinalize(output) else { throw CocoaError(.fileWriteUnknown) }
        preview = image
        png = bytes as Data
    }
}

enum BookLookupKind: String, Identifiable, Sendable {
    case cover = "cover", description = "description"
    var id: String { rawValue }
}

struct BookSuggestion: Sendable {
    let source: String
    let title: String
    enum Value: Sendable {
        case text(String), image(URL)
    }
    let value: Value
}

struct BookLookup: Sendable {
    typealias Fetch = @Sendable (URL) async throws -> Data
    var fetch: Fetch = { url in
        var request = URLRequest(url: url, timeoutInterval: 12)
        request.setValue("Raven/1.9 (macOS)", forHTTPHeaderField: "User-Agent")
        let (data, response) = try await session.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return data
    }
    private static let session = URLSession(configuration: .ephemeral)

    static func cleanTitle(_ title: String) -> String {
        title.replacingOccurrences(of: #"(?i)\s*[(\[][^)\]]*(unabridged|abridged|audio ?book|retail|mp3|m4b)[^)\]]*[)\]]"#,
                                   with: "", options: .regularExpression)
            .replacingOccurrences(of: "_", with: " ").split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    static func cleanDescription(_ text: String) -> String {
        var value = text.replacingOccurrences(of: #"(?i)<br\s*/?>|</p>\s*<p[^>]*>"#, with: "\n", options: .regularExpression)
            .replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
        for (escaped, plain) in [("&nbsp;", " "), ("&quot;", "\""), ("&#39;", "'"), ("&apos;", "'"),
                                 ("&lt;", "<"), ("&gt;", ">"), ("&amp;", "&")] {
            value = value.replacingOccurrences(of: escaped, with: plain)
        }
        return (value.components(separatedBy: "\n----------").first ?? "")
            .replacingOccurrences(of: #"\[([^\]]+)]\([^)]*\)"#, with: "$1", options: .regularExpression)
            .replacingOccurrences(of: #"[ \t]+"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\n{3,}"#, with: "\n\n", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    func find(_ kind: BookLookupKind, title: String, author: String) async throws -> [BookSuggestion] {
        let query = Self.cleanTitle(title)
        guard !query.isEmpty else { return [] }
        let writer = author.trimmingCharacters(in: .whitespacesAndNewlines)
        async let google = try? googleBooks(kind, query, writer)
        async let library = try? openLibrary(kind, query, writer)
        let (first, second) = await (google, library)
        try Task.checkCancellation()
        guard first != nil || second != nil else { throw URLError(.cannotConnectToHost) }
        var seen = Set<String>()
        let results = ((first ?? []) + (second ?? [])).filter { match in
            switch match.value {
            case .text(let text):
                let key = text.lowercased().filter { $0.isLetter || $0.isNumber }.prefix(120)
                return text.count >= 40 && seen.insert(String(key)).inserted
            case .image(let url): return seen.insert(url.absoluteString).inserted
            }
        }
        return Array(results.prefix(6))
    }

    private struct Volumes: Decodable {
        struct Item: Decodable {
            struct Info: Decodable {
                let title: String?
                let description: String?
                let imageLinks: [String: String]?
            }
            let volumeInfo: Info?
        }
        let items: [Item]?
    }

    private func googleBooks(_ kind: BookLookupKind, _ title: String, _ author: String) async throws -> [BookSuggestion] {
        let query = "intitle:" + title + (author.isEmpty ? "" : " inauthor:" + author)
        let url = URL(string: "https://www.googleapis.com/books/v1/volumes")!.appending(queryItems: [
            .init(name: "q", value: query), .init(name: "maxResults", value: "5"), .init(name: "printType", value: "books")
        ])
        let volumes = try JSONDecoder().decode(Volumes.self, from: await fetch(url))
        return (volumes.items ?? []).compactMap { item in
            guard let info = item.volumeInfo else { return nil }
            let value: BookSuggestion.Value
            switch kind {
            case .description:
                guard let text = info.description else { return nil }
                value = .text(Self.cleanDescription(text))
            case .cover:
                guard let address = info.imageLinks?["thumbnail"], var link = URLComponents(string: address),
                      link.host == "books.google.com", link.user == nil, link.password == nil, link.port == nil else { return nil }
                link.scheme = "https"
                guard let image = link.url else { return nil }
                value = .image(image)
            }
            return BookSuggestion(source: "Google Books", title: info.title ?? title, value: value)
        }
    }

    private struct Search: Decodable {
        struct Work: Decodable {
            let title: String?
            let key: String?
            let cover_i: Int?
        }
        let docs: [Work]
    }

    private func openLibrary(_ kind: BookLookupKind, _ title: String, _ author: String) async throws -> [BookSuggestion] {
        var params = [URLQueryItem(name: "title", value: title), .init(name: "limit", value: "3"),
                      .init(name: "fields", value: "key,title,cover_i")]
        if !author.isEmpty { params.append(.init(name: "author", value: author)) }
        let url = URL(string: "https://openlibrary.org/search.json")!.appending(queryItems: params)
        let matches = try JSONDecoder().decode(Search.self, from: await fetch(url))
        var suggestions = [BookSuggestion]()
        for work in matches.docs.prefix(3) {
            try Task.checkCancellation()
            let value: BookSuggestion.Value
            switch kind {
            case .description:
                guard let key = work.key, key.range(of: #"^/works/OL[0-9]+W$"#, options: .regularExpression) != nil,
                      let link = URL(string: "https://openlibrary.org" + key + ".json"),
                      let data = try? await fetch(link),
                      let details = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let text = details["description"] as? String ?? (details["description"] as? [String: Any])?["value"] as? String
                else { continue }
                value = .text(Self.cleanDescription(text))
            case .cover:
                guard let id = work.cover_i, id > 0,
                      let link = URL(string: "https://covers.openlibrary.org/b/id/\(id)-L.jpg?default=false") else { continue }
                value = .image(link)
            }
            suggestions.append(BookSuggestion(source: "Open Library", title: work.title ?? title, value: value))
        }
        return suggestions
    }
}
#endif
