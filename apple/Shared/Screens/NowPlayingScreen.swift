#if os(macOS)
import SwiftUI

func playbackTime(_ value: Double) -> String {
    let seconds = max(0, Int(value))
    return SharedCore.formatPlaybackTime(positionMs: Int64(seconds) * 1000, durationMs: Int64(seconds) * 1000)
}

func durationText(_ seconds: Double) -> String {
    if seconds < 120 { return playbackTime(seconds) }
    let minutes = Int(seconds / 60)
    return minutes >= 60 ? "\(minutes / 60)h \(minutes % 60)m" : "\(minutes)m"
}

func speedText(_ value: Double) -> String {
    value.formatted(.number.precision(.fractionLength(0...2))) + "×"
}

struct NowPlayingScreen: View {
    let book: LibraryBook
    @Environment(AppModel.self) private var model
    @State private var panel: PlayerPanel?
    private var player: BookPlayer { model.player }
    private var info: BookInfo { player.info[book] }

    var body: some View {
        VStack(spacing: 0) {
            BookPageHeader(title: "Now Playing") {
                if let source = model.books.first(where: { $0.url == book.source }) {
                    Button { model.read(source) } label: { Label("Read along", systemImage: "book") }
                        .labelStyle(.iconOnly).buttonStyle(RavenButton(compact: true)).help("Read along")
                }
                Button { model.open(book) } label: { Label("Book details", systemImage: "info.circle") }
                    .buttonStyle(RavenButton(compact: true))
                Button { panel = .options } label: { Image(systemName: "slider.horizontal.3") }
                    .buttonStyle(RavenButton(compact: true)).help("Playback options").accessibilityLabel("Playback options")
            }
            GeometryReader { area in
                let wide = area.size.width >= 748 && area.size.height >= 345
                if wide {
                    HStack(spacing: 40) {
                        cover(min(468, area.size.width * 0.43, area.size.height - 60))
                        VStack(spacing: 0) {
                            controls
                            actions
                        }.frame(maxWidth: 520, maxHeight: 500)
                    }.padding(.horizontal, 30).padding(.vertical, 18)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    VStack(spacing: 0) {
                        ScrollView {
                            VStack(spacing: 12) {
                                cover(max(82, min(area.size.width * 0.5, area.size.height - 374, 280)))
                                controls
                            }.padding(.vertical, 12).padding(.horizontal, 26)
                        }
                        actions.padding(.horizontal, 18).padding(.bottom, 10)
                    }
                }
            }
        }
        .foregroundStyle(RavenColor.title)
        .focusable().focusEffectDisabled()
        .onKeyPress(.space) {
            player.toggle(book)
            return .handled
        }
        .task(id: book) { await player.info.load(book) }
        .sheet(item: $panel) { PlayerPanelView(panel: $0, book: book) }
    }

    private func cover(_ size: CGFloat) -> some View {
        HeroCover(book: book, width: size, label: player.playing ? "Pause" : "Play") { player.toggle(book) }
    }

    private var controls: some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)
            Button { model.open(book) } label: {
                VStack(spacing: 6) {
                    Text(info.fields.title).lineLimit(2).multilineTextAlignment(.center)
                        .font(RavenFont.font(26, .bold)).minimumScaleFactor(0.78)
                    if !info.fields.author.isEmpty {
                        Text(info.fields.author).font(RavenFont.font(16)).lineLimit(1).foregroundStyle(RavenColor.icon)
                    }
                }.frame(maxWidth: .infinity).contentShape(Rectangle())
            }.buttonStyle(.plain).help("Book details")
            Spacer(minLength: 12)
            chapterSelector
            ChapterSlider().padding(.top, 4)
            TransportControls(book: book).padding(.top, 16)
            Spacer(minLength: 16)
        }
    }

    private var chapterSelector: some View {
        let title = player.currentChapter?.title ?? "Chapters"
        return GeometryReader { area in
            Button { panel = .chapters } label: {
                HStack(spacing: 0) {
                    Text(title)
                        .font(RavenFont.font(15, .medium))
                        .lineLimit(1).truncationMode(.tail)
                        .frame(width: area.size.width * 0.8, alignment: .leading)
                    Spacer(minLength: 0)
                    Image(systemName: "list.bullet")
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold)).padding(.leading, 7)
                }
                .foregroundStyle(RavenColor.subTitle)
                .frame(width: area.size.width, height: area.size.height)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain).disabled(info.chapters.isEmpty)
            .accessibilityLabel("Choose chapter").accessibilityValue(title)
            .help("Choose chapter · \(title)")
        }.frame(height: 36)
    }

    private var actions: some View {
        HStack(spacing: 0) {
            action(.speed, active: player.speed != 1) {
                Text(speedText(player.speed)).font(RavenFont.font(13, .semibold))
            }
            action(.bookmarks) { MageIconView(icon: .bookmark, size: 17.5) }
            action(.history) { MageIconView(icon: .clock, size: 17.5) }
            action(.sleep, active: player.sleepRemaining != nil || player.sleepChapter != nil) {
                if player.sleepRemaining != nil {
                    SleepTimeLabel().font(RavenFont.font(13, .semibold)).lineLimit(1)
                } else { MageIconView(icon: .moon, size: 17.5) }
            }
        }
        .padding(.top, 9)
        .overlay(alignment: .top) { Divider() }
    }

    private func action<Icon: View>(_ item: PlayerPanel, active: Bool = false, @ViewBuilder icon: () -> Icon) -> some View {
        Button { panel = item } label: {
            VStack(spacing: 4) {
                icon().frame(height: 21).foregroundStyle(active ? RavenColor.primary : RavenColor.title)
                Text(item.rawValue).font(RavenFont.font(11, .medium)).lineLimit(1)
                    .foregroundStyle(active ? RavenColor.primary : RavenColor.icon)
            }.frame(maxWidth: .infinity, minHeight: 56).contentShape(Rectangle())
        }.buttonStyle(PlayerActionStyle()).accessibilityLabel(item.rawValue)
    }
}

private struct PlayerActionStyle: ButtonStyle {
    @State private var hovering = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(configuration.isPressed ? RavenColor.borderStrong : hovering ? RavenColor.bgStyle : .clear,
                        in: RoundedRectangle(cornerRadius: 10))
            .onHover { hovering = $0 }
    }
}

struct TransportControls: View {
    let book: LibraryBook
    var mini = false
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.seekSeconds) private var skip = 30
    private var player: BookPlayer { model.player }

    var body: some View {
        let info = player.info[book]
        let current = info.index(track: player.track, seconds: player.seconds) ?? 0
        HStack(spacing: mini ? 5 : 14) {
            if !mini && info.chapters.count > 1 {
                chapterButton(.previous, "Previous chapter", -1)
            }
            skipButton(forward: false)
            Button { player.toggle(book) } label: {
                Image(systemName: player.playing ? "pause.fill" : "play.fill")
                    .font(.system(size: mini ? 17 : 19, weight: .semibold)).foregroundStyle(.white)
                    .offset(x: player.playing ? 0 : 1)
                    .frame(width: mini ? 42 : 48, height: mini ? 42 : 48)
                    .background(RavenColor.primary, in: Circle())
                    .frame(width: mini ? 42 : 64, height: mini ? 42 : 56)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(player.playing ? "Pause" : "Play")
            .help(player.playing ? "Pause" : "Play")
            skipButton(forward: true)
            if !mini && info.chapters.count > 1 {
                chapterButton(.next, "Next chapter", 1).disabled(current + 1 >= info.chapters.count)
            }
        }
    }

    private func chapterButton(_ icon: MageIcon, _ label: String, _ delta: Int) -> some View {
        Button { player.jump(delta) } label: {
            MageIconView(icon: icon, size: 17.5).frame(width: 40, height: 44).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(label).help(label)
    }

    private func skipButton(forward: Bool) -> some View {
        let label = "\(forward ? "Forward" : "Back") \(skip) seconds"
        return Button { player.skip(Double(skip) * (forward ? 1 : -1)) } label: {
            ZStack {
                Image(systemName: forward ? "goforward" : "gobackward").font(.system(size: mini ? 22 : 21))
                Text(String(skip)).font(RavenFont.font(9, .bold)).offset(y: 1)
            }.frame(width: mini ? 34 : 44, height: mini ? 36 : 44).contentShape(Rectangle())
        }.buttonStyle(PlayerActionStyle()).accessibilityLabel(label).help(label)
    }
}

struct ChapterSlider: View {
    var mini = false
    @Environment(AppModel.self) private var model
    @State private var preview: Double?
    @State private var dragging = false

    var body: some View {
        let player = model.player
        let start = player.currentChapter?.start ?? 0
        let end = player.currentChapter?.end ?? 0
        let length = max(0.01, (end > start ? end : player.duration) - start)
        let position = min(length, max(0, (preview ?? player.seconds) - start))
        let slider = Slider(value: Binding(get: { position }, set: {
            if dragging { preview = $0 + start } else { player.seek($0 + start) }
        }), in: 0...length) { editing in
            dragging = editing
            if !editing, let preview { player.seek(preview); self.preview = nil }
        }.controlSize(mini ? .small : .regular).accessibilityLabel("Chapter position")
        Group {
            if mini {
                HStack { Text(playbackTime(position)); slider; Text(playbackTime(length)) }
            } else {
                VStack(spacing: 5) {
                    slider
                    HStack { Text(playbackTime(position)); Spacer(); Text(playbackTime(length)) }
                }
            }
        }
        .font(RavenFont.font(mini ? 12 : 14)).monospacedDigit().foregroundStyle(RavenColor.icon)
        .onChange(of: player.track) { _, _ in preview = nil }
    }
}
#endif
