import SwiftUI

/// Chooses the navigation shape for the window size. Wide windows (Mac, iPad, large iPhone in
/// landscape) get the persistent sidebar. Compact iPhone windows keep a bottom tab bar, as on Android.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.formats) private var formats = ImportFormat.all
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var sizeClass
    #endif

    var body: some View {
        Group {
            layout
        }
        .task(id: ScanRequest(folders: model.folders, formats: formats)) { await model.refresh() }
        .alert("Raven", isPresented: Binding(
            get: { model.errorMessage != nil || model.player.errorMessage != nil },
            set: { if !$0 { model.errorMessage = nil; model.player.errorMessage = nil } }
        )) {
            Button("OK") {}
        } message: {
            Text(model.errorMessage ?? model.player.errorMessage ?? "")
        }
    }

    @ViewBuilder private var layout: some View {
        #if os(iOS)
        if sizeClass == .compact {
            CompactTabs()
        } else {
            SplitLayout()
        }
        #else
        SplitLayout()
        #endif
    }
}

private struct ScanRequest: Equatable {
    let folders: [BookFolder]
    let formats: Int
}

private struct SplitLayout: View {
    @AppStorage("raven.sidebarWidth") private var width = 252.0
    private var sidebarVisible: Bool {
        #if os(macOS)
        model.sidebarVisible
        #else
        true
        #endif
    }
    @GestureState private var drag: CGFloat = 0
    private var sidebarWidth: CGFloat { min(320, max(232, width + drag)) }
    @Environment(AppModel.self) private var model
    var body: some View {
        @Bindable var model = model
        HStack(spacing: 0) {
            if sidebarVisible {
                Sidebar(selection: $model.selection, searchText: $model.searchText)
                    .frame(width: sidebarWidth)
                Divider().overlay {
                    Color.clear.frame(width: 8).contentShape(Rectangle())
                        .gesture(DragGesture(coordinateSpace: .global)
                            .updating($drag) { value, delta, _ in delta = value.translation.width }
                            .onEnded { width = min(320, max(232, width + $0.translation.width)) })
                        .onTapGesture(count: 2) { width = 252 }
                        #if os(macOS)
                        .onHover { inside in
                            if inside { NSCursor.resizeLeftRight.push() } else { NSCursor.pop() }
                        }
                        #endif
                }.zIndex(1)
            }
            VStack(spacing: 0) {
                #if os(macOS)
                ZStack {
                    DestinationView(destination: model.selection)
                        .opacity(model.page == nil ? 1 : 0)
                        .allowsHitTesting(model.page == nil)
                        .accessibilityHidden(model.page != nil)
                        .disabled(model.page != nil)
                    switch model.page {
                    case .details(let book):
                        BookDetailsScreen(book: model.books.first { $0.id == book.id } ?? book).id(book.id)
                    case .reader(let book):
                        ReaderScreen(book: book).id(book.id)
                    case .playing:
                        if let book = model.player.book { NowPlayingScreen(book: book).id(book.id) }
                    case nil: EmptyView()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RavenColor.bgMain.ignoresSafeArea())
                ConversionStatus()
                if model.page != .playing { MiniPlayerBar() }
                #else
                DestinationView(destination: model.selection)
                MiniPlayerBar()
                #endif
            }
        }
        #if os(macOS)
        .toolbar { WindowNavigation(model: model, sidebarWidth: sidebarWidth) }
        .modifier(TransparentTitleBar())
        .onReceive(NotificationCenter.default.publisher(for: NSApplication.willTerminateNotification)) { _ in
            model.player.pause()
        }
        .onChange(of: model.player.book?.id) { _, id in
            if id == nil { model.dismissPlayer() }
            model.bookmarkDraft = nil
        }
        .sheet(item: $model.bookmarkDraft) { point in BookmarkEditor(point: point) }
        #endif
        .onChange(of: model.searchText) { _, text in
            #if os(macOS)
            if !text.isEmpty { model.returnToLibrary() }
            #endif
            if !text.isEmpty, model.selection != .audio, model.selection != .ebooks {
                model.selection = .audio
            }
        }
    }
}

#if os(macOS)
private struct WindowNavigation: ToolbarContent {
    let model: AppModel
    let sidebarWidth: CGFloat

    var body: some ToolbarContent {
        if #available(macOS 26, *) {
            controls.sharedBackgroundVisibility(.hidden)
        } else {
            controls
        }
    }

    private var controls: some ToolbarContent {
        ToolbarItem(placement: .navigation) {
            HStack(spacing: 0) {
                if !model.sidebarVisible { sidebarToggle }
                if model.page != nil {
                    Button { model.back() } label: { Label("Back", systemImage: "chevron.backward") }
                        .help("Back (⌘[)")
                }
                if let book = model.player.book {
                    Button { model.bookmarkDraft = model.player.point() } label: {
                        Label("Add bookmark", systemImage: "bookmark")
                    }.help("Bookmark playback position (⌘D)")
                    Button {
                        if model.page == .playing { model.back() } else { model.show(.playing) }
                    } label: {
                        Label(model.page == .playing ? "Minimize player" : "Now Playing",
                              systemImage: model.page == .playing ? "chevron.down" : "waveform")
                    }.help(model.page == .playing ? "Minimize player" : "Now Playing · " + (model.player.currentChapter?.title ?? model.title(book)))
                        .accessibilityValue(model.player.currentChapter?.title ?? model.title(book))
                }
                if model.sidebarVisible {
                    Spacer(minLength: 0)
                    sidebarToggle
                }
            }
            // The unified title bar starts its navigation items after the window controls.
            .frame(width: model.sidebarVisible ? sidebarWidth - 104 : nil)
            .labelStyle(.iconOnly)
            .buttonStyle(WindowControlStyle())
        }
    }

    private var sidebarToggle: some View {
        Button { model.sidebarVisible.toggle() } label: {
            Label(model.sidebarVisible ? "Hide Sidebar" : "Show Sidebar", systemImage: "sidebar.left")
        }
        .help(model.sidebarVisible ? "Hide Sidebar (⌃⌘S)" : "Show Sidebar (⌃⌘S)")
    }
}

private struct WindowControlStyle: ButtonStyle {
    @State private var hovering = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 16, weight: .medium))
            .foregroundStyle(RavenColor.subTitle)
            .frame(width: 32, height: 32)
            .background(RavenColor.title.opacity(configuration.isPressed ? 0.14 : hovering ? 0.08 : 0),
                        in: RoundedRectangle(cornerRadius: 8))
            .contentShape(Rectangle())
            .onHover { hovering = $0 }
    }
}
#endif

#if os(iOS)
private struct CompactTabs: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.selection) {
            ForEach(AppDestination.allCases) { destination in
                NavigationStack {
                    DestinationView(destination: destination)
                }
                .safeAreaInset(edge: .bottom, spacing: 0) { MiniPlayerBar() }
                .tabItem { Label(destination.label, systemImage: destination.compactSymbol) }
                .tag(destination)
            }
        }
        .searchable(text: $model.searchText, prompt: "Search library")
        .tint(RavenColor.primary)
    }
}

private extension AppDestination {
    // Tab bars only accept template images, so compact tabs use the closest SF Symbols.
    var compactSymbol: String {
        switch self {
        case .audio: "headphones"
        case .ebooks: "book"
        case .folders: "folder"
        case .profile: "person.crop.square"
        case .settings: "gearshape"
        }
    }
}
#endif

struct DestinationView: View {
    let destination: AppDestination

    var body: some View {
        Group {
            switch destination {
            case .audio: LibraryScreen(kind: .audio)
            case .ebooks: LibraryScreen(kind: .ebooks)
            case .folders: FoldersScreen()
            case .profile: ProfileScreen()
            case .settings: SettingsScreen()
            }
        }
        // The large title lives in the page; the window keeps the name for its menu and tab.
        .navigationTitle(destination.label)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(RavenColor.bgMain.ignoresSafeArea())
        .modifier(TransparentTitleBar())
    }
}
