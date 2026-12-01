import SwiftUI

struct FoldersScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Page(title: "Book folders", subtitle: "Raven reads audiobooks from folders you choose. Nothing is uploaded.") {
            AddFolderButton()
        } content: {
            if model.folders.isEmpty {
                EmptyState(
                    icon: .folders,
                    title: "No book folders",
                    message: "Add a folder that holds your audiobooks, or drop one on this window.",
                    actionTitle: "Add book folder"
                ) { model.isImportingFolder = true }
            } else {
                Card {
                    ForEach(model.folders) { folder in
                        FolderRow(folder: folder) { model.removeFolder(folder) }
                        if folder.id != model.folders.last?.id { Divider().padding(.leading, 50) }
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
    @State private var count: Int?

    var body: some View {
        HStack(spacing: 12) {
            MageIconView(icon: .folders, size: 22).foregroundStyle(RavenColor.icon)
            VStack(alignment: .leading, spacing: 2) {
                Text(folder.name).font(RavenFont.font(14, .medium)).foregroundStyle(RavenColor.title)
                Text(folder.url.path(percentEncoded: false))
                    .font(RavenFont.font(12))
                    .foregroundStyle(RavenColor.caption)
                    .lineLimit(1)
                    .truncationMode(.middle)
            }
            Spacer()
            if let count {
                Text(count == 1 ? "1 audio file" : "\(count) audio files")
                    .font(RavenFont.font(12))
                    .foregroundStyle(RavenColor.caption)
            }
            Menu {
                #if os(macOS)
                Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([folder.url]) }
                #endif
                Button("Remove from Raven", role: .destructive, action: remove)
            } label: {
                Image(systemName: "ellipsis").foregroundStyle(RavenColor.caption)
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
        .task(id: folder) {
            let folder = folder
            count = await Task.detached { folder.audioFileCount }.value
        }
    }
}
