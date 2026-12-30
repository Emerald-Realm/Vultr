import SwiftUI

#if os(macOS)
struct MiniPlayerBar: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let player = model.player
        if let book = player.book {
            VStack(spacing: 4) {
                HStack(spacing: 10) {
                    Button { model.show(.playing) } label: {
                        HStack(spacing: 12) {
                            BookCover(book: book, grid: false, showTitle: false, playing: player.playing)
                            VStack(alignment: .leading, spacing: 3) {
                                let title = model.title(book)
                                let chapter = player.currentChapter?.title ?? ""
                                HStack(spacing: 0) {
                                    Text(title).font(RavenFont.font(15, .semibold))
                                    if !chapter.isEmpty && chapter != title {
                                        Text(verbatim: " – " + chapter).font(RavenFont.font(15))
                                    }
                                }.help(chapter.isEmpty || chapter == title ? title : "\(title) – \(chapter)")
                                let author = player.info[book].fields.author
                                Text(author.isEmpty ? "Now Playing" : author)
                                    .font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                            }.lineLimit(1)
                            Spacer(minLength: 0)
                        }.contentShape(Rectangle())
                    }.help("Expand Now Playing").accessibilityLabel("Now Playing")
                        .accessibilityValue(player.currentChapter?.title ?? model.title(book))
                    TransportControls(book: book, mini: true)
                    if let source = model.books.first(where: { $0.url == book.source }), model.page != .reader(source) {
                        Button { model.read(source) } label: {
                            MageIconView(icon: .ebooks, size: 20).frame(width: 30, height: 36)
                        }.accessibilityLabel("Read along").help("Read along")
                    }
                    Button { player.close() } label: {
                        Image(systemName: "xmark").font(.system(size: 15, weight: .medium))
                            .foregroundStyle(RavenColor.icon).frame(width: 30, height: 36).contentShape(Rectangle())
                    }.help("Stop and close player").accessibilityLabel("Stop and close player")
                }
                ChapterSlider(mini: true)
            }
            .id(book.id)
            .buttonStyle(.plain).foregroundStyle(RavenColor.title)
            .padding(.horizontal, 20).padding(.vertical, 10)
            .background {
                RavenColor.bgSecondary.contentShape(Rectangle())
                    .onTapGesture { model.show(.playing) }
            }
            .overlay(alignment: .top) { Divider() }
            .task(id: book) { await player.info.load(book) }
        }
    }
}
#else
struct MiniPlayerBar: View {
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.seekSeconds) private var skip = 30

    var body: some View {
        let player = model.player
        if let book = player.book {
            VStack(spacing: 6) {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(book.title).font(RavenFont.font(14, .semibold)).lineLimit(1)
                        Menu {
                            ForEach(book.files.indices, id: \.self) { index in
                                Button(book.trackName(index)) { player.start(index) }
                            }
                        } label: {
                            Text(book.source != nil ? book.trackName(player.track) : "Track \(player.track + 1) of \(book.files.count)")
                                .font(RavenFont.font(12)).foregroundStyle(RavenColor.icon)
                        }
                        .menuStyle(.borderlessButton).fixedSize()
                    }
                    Spacer()
                    control("gobackward", "Back \(skip) seconds") { player.seek(player.seconds - Double(skip)) }
                    Button { player.toggle(book) } label: {
                        Image(systemName: player.playing ? "pause.fill" : "play.fill")
                            .foregroundStyle(.white).frame(width: 38, height: 38)
                            .background(RavenColor.primary, in: Circle())
                    }
                    .accessibilityLabel(player.playing ? "Pause" : "Play")
                    control("goforward", "Forward \(skip) seconds") { player.seek(player.seconds + Double(skip)) }
                    control("xmark", "Close player") { player.close() }
                }
                HStack {
                    Text(time(player.seconds))
                    Slider(value: Binding(get: { player.seconds }, set: player.seek), in: 0...max(1, player.duration))
                        .controlSize(.small).accessibilityLabel("Track position")
                    Text(time(player.duration))
                }
                .font(RavenFont.font(12)).monospacedDigit().foregroundStyle(RavenColor.icon)
            }
            .buttonStyle(.plain)
            .padding(.horizontal, PageLayout.gutter).padding(.vertical, 12)
            .background(RavenColor.bgSecondary)
            .overlay(alignment: .top) { Divider() }
        }
    }

    private func time(_ seconds: Double) -> String {
        Duration.seconds(seconds).formatted(.time(pattern: seconds >= 3600 ? .hourMinuteSecond : .minuteSecond))
    }

    private func control(_ symbol: String, _ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: 17)).frame(width: 36, height: 36).contentShape(Rectangle())
        }
        .help(label).accessibilityLabel(label)
    }
}
#endif
