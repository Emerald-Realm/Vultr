import SwiftUI
import UniformTypeIdentifiers

@main
struct RavenApp: App {
    @State private var model = AppModel()
    @AppStorage("raven.theme") private var theme = ThemeChoice.system

    init() {
        RavenFont.register()
    }

    var body: some Scene {
        WindowGroup("Raven") {
            @Bindable var model = model
            RootView()
                .environment(model)
                .tint(RavenColor.primary)
                .preferredColorScheme(theme.colorScheme)
                .fileImporter(isPresented: $model.isImportingFolder, allowedContentTypes: [.folder], allowsMultipleSelection: true) { result in
                    if case .success(let urls) = result { model.addFolders(urls) }
                }
                .dropDestination(for: URL.self) { urls, _ in
                    let folders = urls.filter { $0.hasDirectoryPath }
                    model.addFolders(folders)
                    return !folders.isEmpty
                }
                #if os(macOS)
                .frame(minWidth: 760, minHeight: 520)
                #endif
        }
        #if os(macOS)
        .defaultSize(width: 1180, height: 760)
        .windowToolbarStyle(.unified(showsTitle: false))
        #endif
        .commands { RavenCommands(model: model) }
    }
}

private struct RavenCommands: Commands {
    let model: AppModel

    var body: some Commands {
        CommandGroup(replacing: .appSettings) {
            Button("Settings…") { model.selection = .settings }
                .keyboardShortcut(",", modifiers: .command)
        }
        CommandGroup(after: .newItem) {
            Button("Add Book Folder…") { model.isImportingFolder = true }
                .keyboardShortcut("o", modifiers: .command)
            Button("Refresh Library") { Task { await model.refresh() } }
                .keyboardShortcut("r", modifiers: .command)
                .disabled(model.scanning)
        }
        #if os(macOS)
        CommandGroup(after: .sidebar) {
            Button(model.sidebarVisible ? "Hide Sidebar" : "Show Sidebar") { model.sidebarVisible.toggle() }
                .keyboardShortcut("s", modifiers: [.control, .command])
            Button("Find Books") {
                model.sidebarVisible = true
                model.searchRequest += 1
            }.keyboardShortcut("f")
        }
        CommandMenu("Playback") {
            Button(model.player.playing ? "Pause" : "Play") {
                if let book = model.player.book { model.player.toggle(book) }
            }.keyboardShortcut("p", modifiers: [.command, .shift]).disabled(model.player.book == nil)
            Button("Add Bookmark…") { model.bookmarkDraft = model.player.point() }
                .keyboardShortcut("d").disabled(model.player.book == nil)
            Button("Now Playing") { model.show(.playing) }
                .keyboardShortcut("0").disabled(model.player.book == nil)
        }
        #endif
        CommandMenu("Go") {
            #if os(macOS)
            Button("Back") { model.back() }.keyboardShortcut("[").disabled(model.page == nil)
            Divider()
            #endif
            ForEach(AppDestination.allCases.filter { $0 != .settings }) { destination in
                Button(destination.label) { model.selection = destination }
                    .keyboardShortcut(destination.shortcut, modifiers: .command)
            }
        }
    }
}
