import Foundation

struct LibraryBook: Identifiable, Hashable, Sendable {
    let url: URL
    let root: URL
    let files: [URL]
    let isAudio: Bool
    var source: URL? = nil
    var added = Date.distantPast
    var id: URL { url }
    var title: String {
        if let source { return source.deletingPathExtension().lastPathComponent }
        return url.hasDirectoryPath ? url.lastPathComponent : url.deletingPathExtension().lastPathComponent
    }
    func trackName(_ index: Int) -> String {
        let name = files[index].deletingPathExtension().lastPathComponent
        if source != nil, let number = Int(name) { return "Chapter \(number + 1)" }
        return name
    }

    var format: String {
        if !isAudio || files.first == url { return url.pathExtension.uppercased() }
        return files.count == 1 ? "1 track" : "\(files.count) tracks"
    }

    static func scan(_ folders: [BookFolder], formats: Int = ImportFormat.all) -> [LibraryBook] {
        let fm = FileManager.default
        var books = [URL: LibraryBook]()
        func added(_ url: URL) -> Date {
            let dates = try? url.resourceValues(forKeys: [.addedToDirectoryDateKey, .creationDateKey])
            return dates?.addedToDirectoryDate ?? dates?.creationDate ?? .distantPast
        }
        // Folders go first, so that a file chosen on its own does not repeat a book from a folder.
        for folder in folders.filter(\.url.isFolderOnDisk) + folders.filter({ !$0.url.isFolderOnDisk }) {
            let root = folder.url
            let scoped = root.startAccessingSecurityScopedResource()
            defer { if scoped { root.stopAccessingSecurityScopedResource() } }
            if !root.isFolderOnDisk {
                // A single chosen file. When a chosen folder already holds this book, the folder keeps it.
                let path = root.resolvingSymlinksInPath().path
                guard !books.keys.contains(where: { $0.resolvingSymlinksInPath().path == path }), fm.isReadableFile(atPath: root.path) else { continue }
                let isAudio = SharedCore.isAudioFile(root)
                guard isAudio || ImportFormat.allows(root.pathExtension, mask: formats) else { continue }
                books[root] = LibraryBook(url: root, root: root, files: [root], isAudio: isAudio, added: added(root))
                continue
            }
            guard let entries = fm.enumerator(at: root, includingPropertiesForKeys: [.isRegularFileKey, .addedToDirectoryDateKey, .creationDateKey],
                                              options: [.skipsHiddenFiles, .skipsPackageDescendants]) else { continue }
            var tracks = [URL: [URL]]()
            for case let file as URL in entries {
                if Task.isCancelled { return [] }
                guard (try? file.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) == true else { continue }
                if ImportFormat.allows(file.pathExtension, mask: formats) {
                    books[file] = LibraryBook(url: file, root: root, files: [file], isAudio: false, added: added(file))
                } else if SharedCore.isAudioFile(file) {
                    let relative = file.pathComponents.suffix(entries.level)
                    guard let first = relative.first else { continue }
                    let key = relative.count == 1 ? file : root.appendingPathComponent(first, isDirectory: true)
                    tracks[key, default: []].append(file)
                }
            }
            for (key, files) in tracks {
                let sorted = files.sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }
                books[key] = LibraryBook(url: key, root: root, files: sorted, isAudio: true, added: added(key))
            }
        }
        #if os(macOS)
        for book in books.values where !book.isAudio {
            if let audio = Narration(book).audiobook(for: book) { books[audio.url] = audio }
        }
        #endif
        return books.values.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }
}
