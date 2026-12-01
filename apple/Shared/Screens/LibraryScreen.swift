import SwiftUI

/// The audiobook and e-book libraries. The grid adapts its column count to the window width.
struct LibraryScreen: View {
    enum Kind { case audio, ebooks }

    let kind: Kind
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.layout) private var layout = LibraryLayout.grid
    @State private var books: [LibraryBook] = []

    private var title: String { kind == .audio ? "Audio" : "E-books" }

    private var visibleBooks: [LibraryBook] {
        let query = model.searchText.trimmingCharacters(in: .whitespaces)
        guard !query.isEmpty else { return books }
        return books.filter { $0.title.localizedCaseInsensitiveContains(query) }
    }

    var body: some View {
        Page(title: title, subtitle: subtitle) {
            HStack(spacing: 12) {
            if kind == .audio, !books.isEmpty {
                Picker("Layout", selection: $layout) {
                    Image(systemName: "square.grid.2x2").tag(LibraryLayout.grid).accessibilityLabel("Grid")
                    Image(systemName: "list.bullet").tag(LibraryLayout.list).accessibilityLabel("List")
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .fixedSize()
                .help("Library layout")
            }
            if kind == .audio { AddFolderButton() }
            }
        } content: {
            content
        }
        .task(id: model.folders) {
            guard kind == .audio else { return }
            let folders = model.folders
            books = await Task.detached { LibraryBook.scan(folders) }.value
        }
    }

    private var subtitle: String? {
        guard kind == .audio, !books.isEmpty else { return nil }
        if !model.searchText.isEmpty { return "\(visibleBooks.count) of \(books.count) books" }
        return books.count == 1 ? "1 book" : "\(books.count) books"
    }

    @ViewBuilder
    private var content: some View {
        if kind == .ebooks {
            EmptyState(
                icon: .ebooks,
                title: "No e-books yet",
                message: "E-book reading and audiobook conversion come to the Mac after the audio library."
            )
        } else if model.folders.isEmpty {
            EmptyState(
                icon: .folders,
                title: "Add your audiobooks",
                message: "Choose a folder, or drop one on this window. Each folder of audio files becomes a book.",
                actionTitle: "Add book folder"
            ) { model.isImportingFolder = true }
        } else if books.isEmpty {
            EmptyState(icon: .audio, title: "No audiobooks found", message: "The chosen folders have no audio files Raven can play.")
        } else if visibleBooks.isEmpty {
            EmptyState(icon: .search, title: "No results", message: "No book title matches \u{201C}\(model.searchText)\u{201D}.")
        } else if layout == .grid {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150, maximum: 210), spacing: 20)], spacing: 24) {
                ForEach(visibleBooks) { BookCard(book: $0) }
            }
            .padding(.horizontal, PageLayout.gutter)
        } else {
            LazyVStack(spacing: 0) {
                ForEach(visibleBooks) { book in
                    BookRow(book: book)
                    Divider().padding(.leading, 76)
                }
            }
            .padding(.horizontal, PageLayout.gutter)
        }
    }
}

struct LibraryBook: Identifiable, Hashable {
    let url: URL
    let fileCount: Int
    var id: URL { url }
    var title: String { url.deletingPathExtension().lastPathComponent }

    /// A book is an audio file at the top of a folder, or a sub-folder that holds audio files.
    static func scan(_ folders: [BookFolder]) -> [LibraryBook] {
        let fm = FileManager.default
        var result: [LibraryBook] = []
        for folder in folders {
            let scoped = folder.url.startAccessingSecurityScopedResource()
            defer { if scoped { folder.url.stopAccessingSecurityScopedResource() } }
            let children = (try? fm.contentsOfDirectory(at: folder.url, includingPropertiesForKeys: [.isDirectoryKey], options: .skipsHiddenFiles)) ?? []
            for child in children {
                let isDirectory = (try? child.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) ?? false
                if isDirectory {
                    let count = (fm.enumerator(at: child, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? [])
                        .filter(SharedCore.isAudioFile).count
                    if count > 0 { result.append(LibraryBook(url: child, fileCount: count)) }
                } else if SharedCore.isAudioFile(child) {
                    result.append(LibraryBook(url: child, fileCount: 1))
                }
            }
        }
        return result.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
    }
}

private struct BookCard: View {
    let book: LibraryBook

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(RavenColor.bgTertiary)
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    MageIconView(icon: .audio, size: 36).foregroundStyle(RavenColor.caption)
                }
            Text(book.title)
                .font(RavenFont.font(14, .medium))
                .foregroundStyle(RavenColor.title)
                .lineLimit(2)
            Text(book.fileCount == 1 ? "1 file" : "\(book.fileCount) files")
                .font(RavenFont.font(12))
                .foregroundStyle(RavenColor.caption)
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

private struct BookRow: View {
    let book: LibraryBook

    var body: some View {
        HStack(spacing: 14) {
            RoundedRectangle(cornerRadius: 6, style: .continuous)
                .fill(RavenColor.bgTertiary)
                .frame(width: 52, height: 52)
                .overlay { MageIconView(icon: .audio, size: 20).foregroundStyle(RavenColor.caption) }
            VStack(alignment: .leading, spacing: 3) {
                Text(book.title).font(RavenFont.font(14, .medium)).foregroundStyle(RavenColor.title).lineLimit(1)
                Text(book.fileCount == 1 ? "1 file" : "\(book.fileCount) files").font(RavenFont.font(12)).foregroundStyle(RavenColor.caption)
            }
            Spacer()
        }
        .padding(.vertical, 8)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

struct EmptyState: View {
    let icon: MageIcon
    let title: String
    let message: String
    var actionTitle: String?
    var action: (() -> Void)?

    var body: some View {
        VStack(spacing: 12) {
            MageIconView(icon: icon, size: 44).foregroundStyle(RavenColor.caption)
            Text(title)
                .font(RavenFont.font(20, .semibold))
                .foregroundStyle(RavenColor.title)
            Text(message)
                .font(RavenFont.font(14))
                .foregroundStyle(RavenColor.caption)
                .multilineTextAlignment(.center)
                .frame(maxWidth: 360)
            if let actionTitle, let action {
                Button(actionTitle, action: action)
                    .buttonStyle(.borderedProminent)
                    .tint(RavenColor.primary)
                    .controlSize(.large)
                    .padding(.top, 6)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity)
        .padding(.top, 90)
    }
}
