import SwiftUI

/// Settings, in the same sections and order as the Android app.
struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @AppStorage(PreferenceKey.theme) private var theme = ThemeChoice.system
    @AppStorage(PreferenceKey.layout) private var layout = LibraryLayout.grid
    @AppStorage(PreferenceKey.seekSeconds) private var seekSeconds = 30
    @AppStorage(PreferenceKey.autoRewindSeconds) private var autoRewindSeconds = 2
    @AppStorage(PreferenceKey.profileName) private var name = "Reader"
    @AppStorage(PreferenceKey.profileBadge) private var selectedBadgeId = ""

    var body: some View {
        let summary = SharedCore.listeningProgress(listenedMs: model.listenedMs, selectedBadgeId: selectedBadgeId.isEmpty ? nil : selectedBadgeId)
        Page(title: "Settings") {
            VStack(alignment: .leading, spacing: 26) {
                profileCard(summary)

                section("Appearance", icon: .settings) {
                    PickerRow(label: "Theme", selection: $theme, options: ThemeChoice.allCases, title: \.label)
                    RowDivider()
                    PickerRow(label: "Library layout", selection: $layout, options: LibraryLayout.allCases, title: \.label)
                }

                section("Playback", icon: .audio) {
                    PickerRow(label: "Skip amount", selection: $seekSeconds, options: [5, 10, 15, 20, 30, 45, 60, 90], title: { "\($0) seconds" })
                    RowDivider()
                    PickerRow(label: "Auto rewind", selection: $autoRewindSeconds, options: [0, 1, 2, 3, 5, 10, 15, 20], title: { $0 == 0 ? "Off" : "\($0) seconds" })
                }

                section("Reading", icon: .ebooks) {
                    LinkRow(label: "Book import", value: model.folders.isEmpty ? "No folders" : "\(model.folders.count) folders", symbol: "chevron.right") {
                        model.selection = .folders
                    }
                }

                section("Help", icon: .folders) {
                    LinkRow(label: "Report a problem", symbol: "arrow.up.right") { openURL(RavenLinks.reportIssue) }
                    RowDivider()
                    LinkRow(label: "Visit Website", symbol: "arrow.up.right") { openURL(RavenLinks.website) }
                }

                section("About", icon: .profile) {
                    LinkRow(label: "Terms of Service", symbol: "arrow.up.right") { openURL(RavenLinks.terms) }
                    RowDivider()
                    LinkRow(label: "Privacy Policy", symbol: "arrow.up.right") { openURL(RavenLinks.privacy) }
                    RowDivider()
                    LinkRow(label: "Open-Source License", symbol: "arrow.up.right") { openURL(RavenLinks.licenses) }
                    RowDivider()
                    ValueRow(label: "Version", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "Development")
                    RowDivider()
                    ValueRow(label: "Shared core", value: SharedCore.isUsingKotlin ? "Kotlin (RavenShared)" : "Preview build without Kotlin")
                }
            }
            .padding(.horizontal, PageLayout.gutter)
            .frame(maxWidth: 720, alignment: .leading)
        }
    }

    private func profileCard(_ summary: ListeningSummary) -> some View {
        Button {
            model.selection = .profile
        } label: {
            HStack(spacing: 14) {
                BadgeImage(badge: summary.displayBadge, size: 56)
                VStack(alignment: .leading, spacing: 3) {
                    Text(name.isEmpty ? "Reader" : name).font(RavenFont.font(17, .semibold)).foregroundStyle(RavenColor.title)
                    Text("Lvl \(summary.level) Reader").font(RavenFont.font(12)).foregroundStyle(RavenColor.caption)
                    ProgressView(value: summary.milestoneFraction).tint(RavenColor.primary).frame(maxWidth: 220)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(RavenColor.caption)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(RavenColor.bgSecondary))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(RavenColor.borderStrong.opacity(0.6), lineWidth: 0.5))
            .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Open profile")
    }

    private func section<Content: View>(_ title: String, icon: MageIcon, @ViewBuilder content: @escaping () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle(text: title, icon: icon)
            Card(content: content)
        }
    }
}

private struct RowDivider: View {
    var body: some View { Divider().padding(.leading, 16) }
}

private struct PickerRow<Value: Hashable>: View {
    let label: String
    @Binding var selection: Value
    let options: [Value]
    let title: (Value) -> String

    init(label: String, selection: Binding<Value>, options: [Value], title: @escaping (Value) -> String) {
        self.label = label
        _selection = selection
        self.options = options
        self.title = title
    }

    init(label: String, selection: Binding<Value>, options: [Value], title: KeyPath<Value, String>) {
        self.init(label: label, selection: selection, options: options, title: { $0[keyPath: title] })
    }

    var body: some View {
        HStack {
            Text(label).font(RavenFont.font(14)).foregroundStyle(RavenColor.title)
            Spacer()
            Picker(label, selection: $selection) {
                ForEach(options, id: \.self) { Text(title($0)).tag($0) }
            }
            .labelsHidden()
            .fixedSize()
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 46)
    }
}

private struct LinkRow: View {
    let label: String
    var value: String?
    let symbol: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Text(label).font(RavenFont.font(14)).foregroundStyle(RavenColor.title)
                Spacer()
                if let value { Text(value).font(RavenFont.font(13)).foregroundStyle(RavenColor.caption) }
                Image(systemName: symbol).font(.system(size: 11, weight: .semibold)).foregroundStyle(RavenColor.caption)
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 46)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct ValueRow: View {
    let label: String
    let value: String

    var body: some View {
        HStack {
            Text(label).font(RavenFont.font(14)).foregroundStyle(RavenColor.title)
            Spacer()
            Text(value).font(RavenFont.font(13)).foregroundStyle(RavenColor.caption).textSelection(.enabled)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 46)
    }
}
