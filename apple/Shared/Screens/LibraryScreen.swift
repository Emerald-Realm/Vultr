import SwiftUI

enum Shelf: String, CaseIterable {
    case all = "All"
    case current = "Current"
    case new = "Not started"
    case completed = "Completed"

    static func status(_ mark: Bookmark?) -> Shelf {
        guard let mark else { return .new }
        return mark.completed ? .completed : .current
    }
}

struct LibraryScreen: View {
    enum Kind { case audio, ebooks }
    let kind: Kind
    @Environment(AppModel.self) private var model
    private var choice = LayoutChoice()
    private var layout: LibraryLayout { choice.value.wrappedValue }
    @AppStorage(PreferenceKey.libraries) private var libraries = LibraryMode.audio
    @State private var width: CGFloat = 0
    @AppStorage private var shelf: Shelf
    @AppStorage(PreferenceKey.sort) private var sort = LibrarySort.title

    init(kind: Kind) {
        self.kind = kind
        _shelf = AppStorage(wrappedValue: .all, kind == .audio ? PreferenceKey.audioShelf : PreferenceKey.ebookShelf)
    }

    var body: some View {
        let audio = kind == .audio && libraries != .together
        let books = model.books.filter { libraries == .together || $0.isAudio == audio }
        let query = model.searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let marks = model.player.marks
        let matches = books.filter {
            (shelf == .all || shelf == Shelf.status(marks[$0.url.path])) &&
            (query.isEmpty || model.title($0).localizedStandardContains(query))
        }
        let visible: [LibraryBook] = switch sort {
        case .title: matches.sorted { model.title($0).localizedStandardCompare(model.title($1)) == .orderedAscending }
        case .reverse: matches.sorted { model.title($0).localizedStandardCompare(model.title($1)) == .orderedDescending }
        case .added: matches.sorted { $0.added > $1.added }
        case .recent: matches.sorted {
            (marks[$0.url.path]?.updated ?? .distantPast) > (marks[$1.url.path]?.updated ?? .distantPast)
        }
        }
        let columns = layout.columnCount(width: width, preferred: choice.columns)

        Page(title: libraries == .together ? "All books" : audio ? "Audio" : "E-books") {
            if !books.isEmpty { AddFolderButton() }
        } content: {
            if model.scanning && books.isEmpty {
                ProgressView("Scanning folders…").frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if books.isEmpty {
                EmptyState(icon: audio ? .audio : .ebooks,
                           title: libraries == .together ? "Add your books" : model.folders.isEmpty ? (audio ? "Add your first audiobook" : "Add your first e-book") : (audio ? "No audiobooks found" : "No e-books found"),
                           message: libraries == .together ? "Choose a folder, or pick single audiobooks and e-books." : audio ? "Choose a folder or single files such as MP3, MP4 and M4B, or drop them here. Raven groups audio tracks in each subfolder into one book." :
                               "Add a folder or single EPUB, PDF, Word, rich text, HTML, plain text or Markdown files.",
                           actionTitle: "Add books") { model.isImportingFolder = true }
            } else {
                VStack(spacing: 20) {
                    HStack(spacing: 12) {
                        ViewThatFits(in: .horizontal) {
                            filters
                            ScrollView(.horizontal, showsIndicators: false) { filters }
                        }
                        Spacer(minLength: 0)
                        LibraryMenu()
                    }
                    if visible.isEmpty {
                        EmptyState(icon: .search, title: "No matching books",
                                   message: "Try another title or clear your filters.",
                                   actionTitle: "Show all books") {
                            model.searchText = ""
                            shelf = .all
                        }
                    } else if layout == .list {
                        LazyVStack(spacing: 0) {
                            ForEach(visible) { book in
                                LibraryItem(book: book, layout: layout)
                                Divider().padding(.leading, 68)
                            }
                        }
                    } else if layout.shelf {
                        LazyVStack(spacing: 0) {
                            if layout == .wood { WoodTexture(surface: .top).frame(height: 18) }
                            ForEach(Array(stride(from: 0, to: visible.count, by: columns)), id: \.self) { index in
                                HStack(alignment: .bottom, spacing: 16) {
                                    ForEach(visible[index..<min(index + columns, visible.count)]) { book in
                                        LibraryItem(book: book, layout: layout)
                                    }
                                    ForEach(0..<max(0, index + columns - visible.count), id: \.self) { _ in
                                        Color.clear.frame(maxWidth: .infinity).frame(height: 1)
                                    }
                                }
                                .padding(.horizontal, 16).padding(.top, 20)
                                .background { if layout == .wood { WoodTexture() } }
                                ShelfLedge(wood: layout == .wood).frame(height: layout == .wood ? 18 : 12)
                            }
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    } else {
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 16, alignment: .topLeading), count: columns), spacing: layout == .grid ? 16 : 22) {
                            ForEach(visible) { book in
                                LibraryItem(book: book, layout: layout)
                            }
                        }
                    }
                }
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
                .padding(.horizontal, PageLayout.gutter)
            }
        }
    }

    private var filters: some View {
        HStack(spacing: 4) {
            ForEach(Shelf.allCases, id: \.self) { option in
                Button { shelf = option } label: {
                    Text(option.rawValue).font(RavenFont.font(14, .medium))
                        .foregroundStyle(shelf == option ? RavenColor.bgMain : RavenColor.subTitle)
                        .padding(.horizontal, 12).frame(height: 36)
                        .background(shelf == option ? RavenColor.title : RavenColor.bgStyle, in: Capsule())
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain).accessibilityAddTraits(shelf == option ? .isSelected : [])
            }
        }.fixedSize()
    }
}

private struct LibraryItem: View {
    @Environment(AppModel.self) private var model
    let book: LibraryBook
    let layout: LibraryLayout
    private var grid: Bool { layout != .list }
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hover = false

    private var progress: Double? {
        let player = model.player
        guard let mark = player.marks[book.url.path] else { return nil }
        guard book.isAudio else { return mark.progress }
        let position = player.book == book ? player.seconds : mark.seconds
        let length = player.book == book ? player.duration : mark.duration
        return length > 0 ? (Double(mark.track) + position / length) / Double(book.files.count) : nil
    }

    var body: some View {
        let player = model.player
        let status = Shelf.status(player.marks[book.url.path])
        let playing = player.book == book && player.playing
        let stack = grid ? AnyLayout(VStackLayout(alignment: .leading, spacing: 10)) : AnyLayout(HStackLayout(spacing: 14))
        Button { model.open(book) } label: {
            stack {
                BookCover(book: book, grid: grid, showTitle: layout.shelf || layout == .grid,
                          placement: layout.coverPlacement, highlighted: hover)
                    .overlay(alignment: .bottom) {
                        if status == .current, let progress {
                            ProgressView(value: min(1, max(0, progress))).tint(RavenColor.primary)
                                .background {
                                    Capsule().fill(.white.opacity(0.8)).shadow(color: .black.opacity(0.6), radius: 1.5)
                                }.padding(6)
                                .accessibilityHidden(true)
                        }
                    }
                    .overlay(alignment: grid ? .bottomTrailing : .center) {
                        if playing {
                            Image(systemName: "waveform")
                                .foregroundStyle(.white).frame(width: 34, height: 34)
                                .background(.black.opacity(0.75), in: Circle())
                                .padding(grid ? 12 : 0)
                                .accessibilityHidden(true)
                        }
                    }
                    .scaleEffect(hover && !reduceMotion ? 1.035 : 1, anchor: layout.shelf ? .bottom : .center)
                    .animation(.easeOut(duration: 0.14), value: hover)
                if !layout.shelf && layout != .grid {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(model.title(book)).font(RavenFont.font(15, .semibold))
                            .foregroundStyle(hover ? RavenColor.primary : RavenColor.title)
                            .lineLimit(grid ? 2 : 1).multilineTextAlignment(.leading)
                        Text("\(book.format) · \(status.rawValue)").lineLimit(1)
                            .font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                    }
                }
                if !grid { Spacer(minLength: book.isAudio ? 0 : 42) }
            }
            .padding(layout == .card ? 12 : 0)
            .background(layout == .card ? RavenColor.bgSecondary : .clear, in: RoundedRectangle(cornerRadius: 14))
            .padding(.vertical, grid ? 0 : 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(model.title(book))
        .accessibilityLabel(model.title(book))
        .accessibilityValue(status == .current ? progress.map { $0.formatted(.percent.precision(.fractionLength(0))) } ?? "" : "")
        #if os(macOS)
        .overlay(alignment: grid ? .topTrailing : .trailing) {
            if !book.isAudio && (!grid || hover) {
                Button { model.read(book, convert: true) } label: {
                    Image(systemName: "waveform.badge.plus")
                        .font(.system(size: 17, weight: .medium)).foregroundStyle(grid ? Color.white : RavenColor.title)
                        .frame(width: 36, height: 36)
                        .background(grid ? .black.opacity(0.75) : RavenColor.bgTertiary, in: Circle())
                }
                .buttonStyle(.plain).padding(6)
                .help("Make audiobook").accessibilityLabel("Make audiobook")
            }
        }
        #endif
        .onHover { hover = $0 }
        .contextMenu {
            #if os(macOS)
            Button("Book details") { model.open(book) }
            Button(book.isAudio ? (playing ? "Pause" : "Play") : "Read") {
                if playing { player.toggle(book) }
                else if book.isAudio { model.listen(book) }
                else { model.read(book) }
            }
            #else
            Button(book.isAudio ? (playing ? "Pause" : "Play") : "Read") { model.open(book) }
            #endif
            #if os(macOS)
            if !book.isAudio {
                Button("Make audiobook") { model.read(book, convert: true) }
            }
            #endif
            if status != .completed {
                Button("Mark as completed") { player.setCompleted(book, true) }
            }
            if status != .new {
                Button("Mark as not started") { player.setCompleted(book, false) }
            }
            #if os(macOS)
            Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([book.url]) }
            #endif
        }
    }
}

struct EmptyState: View {
    let icon: MageIcon
    let title: String
    let message: String
    var actionTitle: String?
    var action: (() -> Void)?

    var body: some View {
        VStack(spacing: 8) {
            MageIconView(icon: icon, active: true, size: 72)
                .foregroundStyle(RavenColor.primary)
                .frame(width: 88, height: 88)
                .padding(.bottom, 10)
            Text(title).font(RavenFont.font(21, .semibold)).foregroundStyle(RavenColor.title)
            Text(message).font(RavenFont.font(14)).foregroundStyle(RavenColor.icon)
                .lineSpacing(3).frame(maxWidth: 340)
            if let actionTitle, let action {
                Button(actionTitle, action: action)
                    .buttonStyle(RavenButton(primary: true)).padding(.top, 12)
            }
        }
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
