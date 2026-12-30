import SwiftUI

struct FoldersScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Page(title: "Book folders", subtitle: "Audio and e-books stay on your device.") {
            if !model.folders.isEmpty { AddFolderButton() }
        } content: {
            if model.folders.isEmpty {
                EmptyState(
                    icon: .folders,
                    title: "No books added",
                    message: "Add a folder of audiobooks or e-books, or pick single files. You can also drop them on this window.",
                    actionTitle: "Add books"
                ) { model.isImportingFolder = true }
            } else {
                Card {
                    ForEach(model.folders) { folder in
                        FolderRow(folder: folder) { model.removeFolder(folder) }
                        if folder.id != model.folders.last?.id { Divider().padding(.leading, 86) }
                    }
                }
                .padding(.horizontal, PageLayout.gutter)
                .frame(maxWidth: 820, alignment: .leading)
            }
        }
    }
}

private struct FolderRow: View {
    let folder: BookFolder
    let remove: () -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        let books = model.books.filter { $0.root == folder.url }
        HStack(spacing: 12) {
            FolderArtwork(books: books)
            VStack(alignment: .leading, spacing: 2) {
                Text(folder.name).font(RavenFont.font(14, .medium)).foregroundStyle(RavenColor.title)
                Text(folder.url.path(percentEncoded: false))
                    .font(RavenFont.font(12))
                    .foregroundStyle(RavenColor.icon)
                    .lineLimit(1)
                    .truncationMode(.middle)
            }
            Spacer()
            if !model.scanning {
                let count = books.count
                Text(count == 1 ? "1 book" : "\(count) books")
                    .font(RavenFont.font(12))
                    .foregroundStyle(RavenColor.icon)
            }
            Menu {
                #if os(macOS)
                Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([folder.url]) }
                #endif
                Button("Remove from Raven", role: .destructive, action: remove)
            } label: {
                Image(systemName: "chevron.down").font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(RavenColor.subTitle).frame(width: 36, height: 36)
                    .background(RavenColor.bgTertiary, in: Circle())
            }
            .menuStyle(.button)
            .buttonStyle(.plain)
            .menuIndicator(.hidden)
            .fixedSize()
            .accessibilityLabel("More for \(folder.name)")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .contextMenu {
            #if os(macOS)
            Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([folder.url]) }
            #endif
            Button("Remove from Raven", role: .destructive, action: remove)
        }
    }
}

private struct FolderArtwork: View {
    let books: [LibraryBook]

    var body: some View {
        ZStack {
            if books.isEmpty {
                MageIconView(icon: .folders, size: 28).foregroundStyle(RavenColor.icon)
            } else {
                let stack = books.prefix(3)
                ForEach(Array(stack.enumerated().reversed()), id: \.element.id) { index, book in
                    let offset = CGFloat(index) - CGFloat(stack.count - 1) / 2
                    BookCover(book: book, grid: true, showTitle: false, placement: .folder)
                        .frame(width: 40, height: 44)
                        .offset(x: offset * 7, y: -offset * 4)
                }
            }
        }
        .frame(width: 60, height: 56)
        .accessibilityHidden(true)
    }
}
