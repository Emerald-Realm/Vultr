import SwiftUI

/// Chooses the navigation shape for the window size. Wide windows (Mac, iPad, large iPhone in
/// landscape) get the persistent sidebar. Compact iPhone windows keep a bottom tab bar, as on Android.
struct RootView: View {
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var sizeClass
    #endif

    var body: some View {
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

private struct SplitLayout: View {
    @Environment(AppModel.self) private var model
    @State private var columns = NavigationSplitViewVisibility.all

    var body: some View {
        @Bindable var model = model
        NavigationSplitView(columnVisibility: $columns) {
            Sidebar(selection: $model.selection, searchText: $model.searchText)
                #if os(macOS)
                .toolbar(removing: .sidebarToggle)
                #endif
        } detail: {
            NavigationStack {
                DestinationView(destination: model.selection)
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                MiniPlayerBar()
            }
        }
        .onChange(of: model.searchText) { _, text in
            if !text.isEmpty, model.selection != .audio, model.selection != .ebooks {
                model.selection = .audio
            }
        }
        .navigationSplitViewStyle(.balanced)
        // The sidebar stays visible: keep it open if the system tries to collapse it.
        .onChange(of: columns) { _, newValue in
            if newValue != .all { columns = .all }
        }
    }
}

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
