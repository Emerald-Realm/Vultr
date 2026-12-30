import SwiftUI

/// Settings, in the same sections and order as the Android app.
struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @AppStorage(PreferenceKey.theme) private var theme = ThemeChoice.system
    private var choice = LayoutChoice()
    @AppStorage(PreferenceKey.libraries) private var libraries = LibraryMode.audio
    @State private var showingTheme = false
    @State private var showingMode = false
    @State private var showingLayout = false
    @State private var showingArtwork = false
    private var artwork = ArtworkChoice()
    @State private var showingImport = false
    @State private var showingVoices = false
    @AppStorage(PreferenceKey.seekSeconds) private var seekSeconds = 30
    @AppStorage(PreferenceKey.autoRewindSeconds) private var autoRewindSeconds = 2
    @AppStorage(PreferenceKey.profileBadge) private var selectedBadgeId = ""

    #if os(macOS)
    private var voiceSummary: String {
        guard model.voices.runtime.available else { return "Mac voices" }
        let count = SharedCore.voicePackages.filter { model.voices.installed.contains($0.id) }.flatMap(\.voices).count
        return count == 0 ? "Download voices" : "\(count) installed"
    }
    #endif

    var body: some View {
        let summary = SharedCore.listeningProgress(listenedMs: model.player.listenedMs, selectedBadgeId: selectedBadgeId.isEmpty ? nil : selectedBadgeId)
        Page(title: "Settings") {
            VStack(alignment: .leading, spacing: 26) {
                if choice.mode == .minimal { profileCard(summary) }

                section("Appearance", icon: .appearance) {
                    LinkRow(label: "Theme", value: theme.label, symbol: "chevron.right") { showingTheme = true }
                    RowDivider()
                    LinkRow(label: "Mode", value: choice.mode.rawValue, symbol: "chevron.right") { showingMode = true }
                    RowDivider()
                    LinkRow(label: "Layout", value: choice.value.wrappedValue.label, symbol: "chevron.right") { showingLayout = true }
                    RowDivider()
                    LinkRow(label: "Artwork", value: artwork.style.label, symbol: "chevron.right") { showingArtwork = true }
                    RowDivider()
                    PickerRow(label: "Libraries", selection: $libraries, options: LibraryMode.allCases, title: \.rawValue)
                }

                section("Playback", icon: .audio) {
                    PickerRow(label: "Skip amount", selection: $seekSeconds, options: [5, 10, 15, 20, 30, 45, 60, 90], title: { "\($0) seconds" })
                    RowDivider()
                    PickerRow(label: "Auto rewind", selection: $autoRewindSeconds, options: [0, 1, 2, 3, 5, 10, 15, 20], title: { $0 == 0 ? "Off" : "\($0) seconds" })
                }

                section("Reading", icon: .ebooks) {
                    #if os(macOS)
                    LinkRow(label: "Voices", value: voiceSummary, symbol: "chevron.right") { showingVoices = true }
                    RowDivider()
                    #endif
                    LinkRow(label: "Book import", symbol: "chevron.right") { showingImport = true }
                }

                section("Help", icon: .records) {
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
                }
            }
            .padding(.horizontal, PageLayout.gutter)
            .frame(maxWidth: 876, alignment: .leading)
        }
        .sheet(isPresented: $showingTheme) { AppearancePicker(theme: $theme, mode: choice.$mode, choosingTheme: true) }
        .sheet(isPresented: $showingMode) { AppearancePicker(theme: $theme, mode: choice.$mode, choosingTheme: false) }
        .sheet(isPresented: $showingLayout) { LayoutPicker() }
        .sheet(isPresented: $showingArtwork) { ArtworkPicker() }
        .sheet(isPresented: $showingImport) { ImportOptions() }
        #if os(macOS)
        .sheet(isPresented: $showingVoices) { VoicesPanel() }
        #endif
    }

    private func profileCard(_ summary: ListeningSummary) -> some View {
        let completed = model.booksRead
        return VStack(spacing: 12) {
            Button { model.selection = .profile } label: {
                BadgeImage(badge: summary.displayBadge, size: 92)
            }
            .buttonStyle(.plain).accessibilityLabel("Open profile achievements")
            Label("Lvl \(summary.level) Reader", systemImage: "star.square.fill")
                .font(RavenFont.font(13, .medium))
            HStack {
                Text("Exp")
                ProgressView(value: min(1, Double(model.player.listenedMs) / 3_600_000_000)).tint(RavenColor.primary)
                Text("\(summary.level)/1000")
            }
            Text(summary.isMaxLevel ? "Maximum level reached" : "\(summary.level) of 1,000 hours")
            HStack(spacing: 12) {
                statistic("Books Read", value: completed, icon: .ebooks)
                statistic("Hours Spent", value: Int(model.player.listenedMs / 3_600_000), icon: .audio)
            }
        }
        .font(RavenFont.font(14)).foregroundStyle(RavenColor.icon)
    }

    private func statistic(_ label: String, value: Int, icon: MageIcon) -> some View {
        Card {
            HStack {
                MageIconView(icon: icon, active: true, size: 18).foregroundStyle(RavenColor.primary)
                Text(label)
                Spacer()
                Text(value.formatted()).font(RavenFont.font(18, .semibold)).foregroundStyle(RavenColor.title)
            }.padding(14)
        }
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
        Menu {
            Picker(label, selection: $selection) {
                ForEach(options, id: \.self) { Text(title($0)).tag($0) }
            }.pickerStyle(.inline).labelsHidden()
        } label: {
            SettingLabel(label: label, value: title(selection), symbol: "chevron.up.chevron.down")
        }
        .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden)
        .accessibilityLabel(label).accessibilityValue(title(selection))
    }
}

private struct LinkRow: View {
    let label: String
    var value: String?
    let symbol: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            SettingLabel(label: label, value: value, symbol: symbol)
        }.buttonStyle(.plain)
    }
}

private struct SettingLabel: View {
    let label: String
    let value: String?
    let symbol: String
    @State private var hovering = false

    var body: some View {
        HStack {
            Text(label).font(RavenFont.font(15)).foregroundStyle(RavenColor.title)
            Spacer()
            HStack(spacing: 9) {
                if let value { Text(value).font(RavenFont.font(14, .medium)) }
                Image(systemName: symbol).font(.system(size: 13, weight: .semibold))
            }
            .foregroundStyle(hovering ? RavenColor.primary : RavenColor.subTitle)
            .padding(.horizontal, 11).frame(minHeight: 34)
            .background(value == nil ? .clear : RavenColor.bgTertiary, in: RoundedRectangle(cornerRadius: 8))
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 52)
        .contentShape(Rectangle())
        .onHover { hovering = $0 }
    }
}

private struct ValueRow: View {
    let label: String
    let value: String

    var body: some View {
        HStack {
            Text(label).font(RavenFont.font(15)).foregroundStyle(RavenColor.title)
            Spacer()
            Text(value).font(RavenFont.font(14)).foregroundStyle(RavenColor.icon).textSelection(.enabled)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 52)
    }
}
