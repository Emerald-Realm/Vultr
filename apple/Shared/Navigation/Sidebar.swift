import SwiftUI

struct Sidebar: View {
    @Environment(AppModel.self) private var model
    @Binding var selection: AppDestination
    @Binding var searchText: String
    @AppStorage(PreferenceKey.libraries) private var libraries = LibraryMode.audio
    @FocusState private var searching: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 7) {
                #if os(macOS)
                Image(nsImage: NSApp.applicationIconImage).resizable().frame(width: 34, height: 34)
                #endif
                Text("Raven").font(RavenFont.font(20, .bold))
            }
            .padding(.leading, 5).padding(.bottom, 14)
            HStack(spacing: 8) {
                Button { searching = true } label: { MageIconView(icon: .search, size: 16) }
                    .accessibilityLabel("Find books")
                TextField("Search library", text: $searchText, prompt: Text("Search library").foregroundStyle(RavenColor.icon))
                    .textFieldStyle(.plain).focused($searching).font(RavenFont.font(14))
                if !searchText.isEmpty {
                    Button { searchText = "" } label: { Image(systemName: "xmark.circle.fill") }
                        .accessibilityLabel("Clear search")
                } else {
                    #if os(macOS)
                    Text("⌘F").font(RavenFont.font(12)).foregroundStyle(RavenColor.icon)
                    #endif
                }
            }
            #if os(macOS)
            .task(id: model.searchRequest) {
                if model.searchRequest > 0 {
                    await Task.yield()
                    searching = true
                }
            }
            #endif
            .buttonStyle(.plain)
            .padding(.horizontal, 10).frame(height: 34)
            .background(RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 8))
            .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(searching ? RavenColor.primary : RavenColor.borderStrong))
            Text("Library").font(RavenFont.font(12, .semibold)).foregroundStyle(RavenColor.icon)
                .padding(.leading, 10).padding(.top, 20).padding(.bottom, 4)
            ForEach(AppDestination.library.filter { libraries != .together || $0 != .ebooks }) { item in
                SidebarRow(item: item, selection: $selection, count: count(item), together: libraries == .together)
            }
            Spacer()
            Divider().padding(.vertical, 10)
            ForEach(AppDestination.account) { item in
                SidebarRow(item: item, selection: $selection)
            }
        }
        .padding(14)
        .background(RavenColor.bgSecondary.ignoresSafeArea())
    }

    private func count(_ item: AppDestination) -> Int? {
        switch item {
        case .audio: libraries == .together ? model.books.count : model.books.filter(\.isAudio).count
        case .ebooks: model.books.filter { !$0.isAudio }.count
        case .folders: model.folders.count
        default: nil
        }
    }
}

private struct SidebarRow: View {
    let item: AppDestination
    @Binding var selection: AppDestination
    var count: Int?
    var together = false
    @State private var hover = false

    var body: some View {
        let active = selection == item
        Button { selection = item } label: {
            HStack(spacing: 10) {
                MageIconView(icon: item.icon, active: active, size: 19)
                    .foregroundStyle(active ? RavenColor.primary : RavenColor.icon)
                Text(together && item == .audio ? "All books" : item.label).font(RavenFont.font(15, active ? .semibold : .medium))
                Spacer(minLength: 0)
                if let count, count > 0 {
                    Text(count.formatted()).font(RavenFont.font(12)).foregroundStyle(RavenColor.icon)
                }
            }
            .padding(.horizontal, 10).frame(height: 38)
            .background(active ? RavenColor.primary.opacity(0.13) : hover ? RavenColor.bgTertiary : .clear,
                        in: RoundedRectangle(cornerRadius: 8))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
        .accessibilityAddTraits(active ? .isSelected : [])
    }
}
