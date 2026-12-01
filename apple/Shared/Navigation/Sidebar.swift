import SwiftUI

/// The persistent sidebar for Mac, iPad and other wide windows. Library places sit at the top;
/// Profile and Settings are pinned to the bottom, where the Android app keeps its dock actions.
///
/// Both groups are native selection lists that share one binding, so clicks, keyboard arrows
/// and VoiceOver select exactly the row under the pointer. Search belongs to the top list only.
struct Sidebar: View {
    @Binding var selection: AppDestination
    @Binding var searchText: String

    private var listSelection: Binding<AppDestination?> {
        Binding(get: { selection }, set: { if let new = $0 { selection = new } })
    }

    var body: some View {
        VStack(spacing: 0) {
            List(selection: listSelection) {
                Section("Library") {
                    ForEach(AppDestination.library) { SidebarLabel(destination: $0, selection: selection) }
                }
            }
            .listStyle(.sidebar)
            .searchable(text: $searchText, placement: .sidebar, prompt: "Search library")

            Divider().padding(.horizontal, 16)

            List(selection: listSelection) {
                ForEach(AppDestination.account) { SidebarLabel(destination: $0, selection: selection) }
            }
            .listStyle(.sidebar)
            .scrollDisabled(true)
            .scrollContentBackground(.hidden)
            .frame(height: SidebarMetrics.accountListHeight)
        }
        .navigationSplitViewColumnWidth(min: 240, ideal: 260, max: 340)
    }
}

/// Sidebar sizes. Icons and labels are 1.4 times the system sidebar size, and rows have
/// 2.5 times the usual spacing, so the five places read clearly at desktop distance.
enum SidebarMetrics {
    static let iconSize: CGFloat = 25
    static let fontSize: CGFloat = 19.5
    static let rowPadding: CGFloat = 10
    #if os(macOS)
    static let accountListHeight: CGFloat = 128
    #else
    static let accountListHeight: CGFloat = 150
    #endif
}

private struct SidebarLabel: View {
    let destination: AppDestination
    let selection: AppDestination

    var body: some View {
        Label {
            Text(destination.label)
                .font(RavenFont.font(SidebarMetrics.fontSize, selection == destination ? .medium : .regular))
        } icon: {
            MageIconView(icon: destination.icon, active: selection == destination, size: SidebarMetrics.iconSize)
                .foregroundStyle(RavenColor.primary)
        }
        .labelStyle(SidebarLabelStyle())
        .padding(.vertical, SidebarMetrics.rowPadding)
        .tag(destination)
        .help(destination.label)
    }
}

private struct SidebarLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.icon
            configuration.title
        }
    }
}
