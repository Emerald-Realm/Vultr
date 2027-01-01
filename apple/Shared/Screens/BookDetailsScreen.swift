#if os(macOS)
import SwiftUI

struct BookPageHeader<Actions: View>: View {
    let title: String
    @ViewBuilder var actions: () -> Actions

    var body: some View {
        HStack(spacing: 12) {
            Text(title).font(RavenFont.font(24, .bold)).accessibilityAddTraits(.isHeader)
            Spacer()
            actions()
        }
        .foregroundStyle(RavenColor.title)
        .padding(.horizontal, PageLayout.gutter).frame(height: 68)
        .overlay(alignment: .bottom) { Divider() }
    }
}

struct HeroCover: View {
    let book: LibraryBook
    let width: CGFloat
    let label: String
    let action: () -> Void
    @State private var hovering = false
    private var choice = ArtworkChoice()

    init(book: LibraryBook, width: CGFloat, label: String, action: @escaping () -> Void) {
        self.book = book
        self.width = width
        self.label = label
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            BookCover(book: book, grid: true, showTitle: false, placement: .focus, playing: label == "Pause")
                .frame(width: width, height: book.isAudio || choice.style.round ? width : width / 0.75)
                .overlay {
                    if hovering {
                        Label(label, systemImage: book.isAudio ? (label == "Pause" ? "pause.fill" : "play.fill") : "book.fill")
                            .font(RavenFont.font(15, .semibold)).foregroundStyle(.white)
                            .padding(.horizontal, 18).frame(height: 42).background(.black.opacity(0.75), in: Capsule())
                    }
                }
        }
        .buttonStyle(.plain).onHover { hovering = $0 }.accessibilityLabel(label).help(label)
    }
}

struct BookDetailsScreen: View {
    let book: LibraryBook
    @Environment(AppModel.self) private var model
    @State private var chapters: [Chapter] = []
    @State private var problem: String?
    @State private var expanded = false
    @State private var editing = false
    @State private var converting = false
    @State private var loaded = false
    private var player: BookPlayer { model.player }
    private var data: BookInfo { player.info[book] }
    private var active: Bool { player.book?.id == book.id }
    private var playing: Bool { active && player.playing }
    private var mark: Bookmark? { player.marks[book.url.path] }
    private var source: LibraryBook? { model.books.first { $0.url == book.source } }
    private var linked: LibraryBook? { model.books.first { $0.source == book.url } }
    private var pdf: Bool { book.url.pathExtension.lowercased() == "pdf" }
    private var count: Int { book.isAudio ? data.chapters.count : chapters.count }
    private var current: Int? {
        guard mark?.completed != true else { return nil }
        if !book.isAudio {
            return UserDefaults.standard.object(forKey: "raven.reader." + book.storageID) as? Int
        }
        guard active || mark != nil else { return nil }
        return data.index(track: active ? player.track : mark?.track ?? 0, seconds: active ? player.seconds : mark?.seconds ?? 0)
    }
    private var progress: Double {
        if mark?.completed == true { return 1 }
        if !book.isAudio, let read = mark?.progress { return read }
        if !book.isAudio { return min(1, Double(current ?? 0) / Double(max(1, count))) }
        return data.progress(track: active ? player.track : mark?.track ?? 0, seconds: active ? player.seconds : mark?.seconds ?? 0)
    }
    private var primaryLabel: String {
        if !book.isAudio { return mark == nil ? "Read" : "Continue reading" }
        if playing { return "Pause" }
        if mark?.completed == true { return "Play again" }
        return mark == nil ? "Play" : "Resume"
    }

    var body: some View {
        VStack(spacing: 0) {
            BookPageHeader(title: "Book details") {
                Button { editing = true } label: { Label("Edit book", systemImage: "pencil") }
                    .buttonStyle(RavenButton(compact: true)).disabled(!loaded)
                PanelMenu(name: "Book actions") {
                    if mark?.completed != true {
                        PanelRow(title: "Mark as completed", symbol: "checkmark.circle") { player.setCompleted(book, true) }
                    }
                    if mark != nil {
                        PanelRow(title: "Mark as not started", symbol: "arrow.counterclockwise") { player.setCompleted(book, false) }
                    }
                    PanelRow(title: "Show in Finder", symbol: "folder") { NSWorkspace.shared.activateFileViewerSelecting([book.url]) }
                } label: { _ in
                    Image(systemName: "chevron.down").font(.system(size: 14, weight: .semibold))
                        .frame(width: 34, height: 34).background(RavenColor.bgStyle, in: Circle())
                }
            }
            GeometryReader { area in
                let wide = area.size.width >= 748 && area.size.height >= 325
                let width = min(440, area.size.width * 0.41, (area.size.height - 112) * (book.isAudio ? 1 : 0.75))
                if wide {
                    HStack(spacing: 38) {
                        artwork(width)
                        ScrollView { content.padding(.vertical, 30).padding(.trailing, 10) }
                            .frame(maxWidth: 560)
                    }
                    .padding(.horizontal, 32).frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        VStack(spacing: 24) {
                            artwork(min(area.size.width * 0.52, book.isAudio ? 232 : 174))
                            content
                        }.padding(26)
                    }
                }
            }
        }
        .foregroundStyle(RavenColor.title)
        .task(id: book) { await load() }
        .sheet(isPresented: $editing) { BookEditor(book: book, draft: data.fields) }
        .sheet(isPresented: $converting) { MakeAudiobook(book: book, chapters: chapters) }
    }

    private func artwork(_ width: CGFloat) -> some View {
        VStack(spacing: 22) {
            HeroCover(book: book, width: width, label: primaryLabel, action: perform)
            Button(action: perform) {
                Label(primaryLabel, systemImage: book.isAudio ? (playing ? "pause.fill" : "play.fill") : "book.fill")
                    .frame(maxWidth: .infinity)
            }.buttonStyle(RavenButton(primary: true)).frame(width: min(320, max(206, width)))
        }
        .disabled(!book.isAudio && chapters.isEmpty)
    }

    private func perform() {
        if !book.isAudio { model.read(book) }
        else if playing { player.pause() }
        else { model.listen(book) }
    }

    private var content: some View {
        LazyVStack(alignment: .leading, spacing: 17) {
            VStack(alignment: .leading, spacing: 5) {
                Text(data.fields.title).font(RavenFont.font(28, .bold))
                    .fixedSize(horizontal: false, vertical: true).textSelection(.enabled)
                if !data.fields.author.isEmpty {
                    Text(data.fields.author).font(RavenFont.font(17, .medium)).foregroundStyle(RavenColor.subTitle)
                }
            }
            if let problem {
                Text(problem).font(RavenFont.font(15)).foregroundStyle(RavenColor.icon)
            } else if !loaded {
                ProgressView("Loading chapters…").controlSize(.small)
            } else {
                HStack(spacing: 16) {
                    if book.isAudio && data.duration > 0 { stat(.clock, durationText(data.duration)) }
                    if !book.isAudio { Text(book.format) }
                    stat(.ebooks, "\(count) " + (pdf ? "page" : "chapter") + (count == 1 ? "" : "s"))
                    if !data.fields.year.isEmpty { stat(.calendar, data.fields.year) }
                }.font(RavenFont.font(14, .medium)).foregroundStyle(RavenColor.icon)
                if book.isAudio || mark != nil {
                    HStack(spacing: 12) {
                        ProgressView(value: progress).tint(RavenColor.primary)
                        Text(progressLabel).font(RavenFont.font(13, .medium)).foregroundStyle(RavenColor.icon)
                    }
                }
                relatedActions
                if !data.fields.summary.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(data.fields.summary).font(RavenFont.font(15)).lineSpacing(4)
                            .lineLimit(expanded ? nil : 3).foregroundStyle(RavenColor.subTitle)
                            .fixedSize(horizontal: false, vertical: true)
                        if data.fields.summary.count > 110 {
                            Button(expanded ? "Read less" : "Read more") { expanded.toggle() }
                                .buttonStyle(.plain).font(RavenFont.font(14, .semibold)).foregroundStyle(RavenColor.primary)
                        }
                    }.padding(.top, 10)
                }
                Text(pdf ? "Pages" : "Chapters").font(RavenFont.font(19, .semibold)).padding(.top, 6)
                ForEach(0..<count, id: \.self) { i in
                    chapterRow(i).padding(.vertical, -7)
                }
            }
        }
    }

    private var progressLabel: String {
        if mark?.completed == true { return "Completed" }
        if book.isAudio && data.duration > 0 { return durationText(data.duration * (1 - progress)) + " left" }
        return (pdf ? "Page " : "Chapter ") + "\((current ?? 0) + 1) of \(count)"
    }

    private func stat(_ icon: MageIcon, _ text: String) -> some View {
        HStack(spacing: 5) {
            MageIconView(icon: icon, size: 18).foregroundStyle(RavenColor.primary)
            Text(text)
        }
    }

    @ViewBuilder private var relatedActions: some View {
        if active {
            Button { model.show(.playing) } label: { Label("Now Playing", systemImage: "waveform") }
                .buttonStyle(RavenButton(compact: true))
        }
        if let source {
            HStack {
                Button("Read along") { model.read(source) }
                Button("Add audio") { model.read(source, convert: true) }
            }.buttonStyle(RavenButton(compact: true))
        } else if !book.isAudio {
            HStack {
                Button { converting = true } label: {
                    Label(linked == nil ? "Make audiobook" : "Add audio", systemImage: "waveform.badge.plus")
                }
                .disabled(model.conversion.job != nil || !chapters.contains { !$0.text.isEmpty })
                if let linked {
                    Button { model.open(linked) } label: { Label("Audiobook", systemImage: "headphones") }
                }
            }.buttonStyle(RavenButton(compact: true))
        }
    }

    private func chapterRow(_ index: Int) -> some View {
        let chapter = book.isAudio && data.chapters.indices.contains(index) ? data.chapters[index] : nil
        let title = chapter?.title ?? (chapters.indices.contains(index) ? chapters[index].title : "")
        let isCurrent = index == current
        let done = mark?.completed == true || index < (current ?? 0)
        let recorded = linked?.files.firstIndex(of: Narration(book).file(index))
        return HStack(spacing: 8) {
            Button {
                if let chapter { model.listen(book, chapter: chapter) }
                else { model.read(book, chapter: index) }
            } label: {
                HStack(spacing: 10) {
                    Group {
                        if isCurrent { MageIconView(icon: .soundWaves, size: 20) }
                        else if done { Image(systemName: "checkmark") }
                        else { Text("\(index + 1)").monospacedDigit() }
                    }.frame(width: 26)
                    Text(title).lineLimit(2).multilineTextAlignment(.leading)
                    Spacer()
                    if let chapter, chapter.length > 0 {
                        Text(playbackTime(chapter.length)).font(RavenFont.font(13)).monospacedDigit()
                    }
                }
                .frame(minHeight: 48).contentShape(Rectangle())
            }.buttonStyle(.plain)
            if let recorded, let linked {
                Button {
                    player.play(linked, track: recorded, at: 0)
                    if player.book != nil { model.show(.playing) }
                } label: { MageIconView(icon: .audio, size: 20).frame(width: 36, height: 36) }
                    .buttonStyle(.plain).help("Listen to this chapter").accessibilityLabel("Listen to this chapter")
            }
        }
        .font(RavenFont.font(15, isCurrent ? .semibold : .regular))
        .foregroundStyle(isCurrent ? RavenColor.primary : done ? RavenColor.icon : RavenColor.subTitle)
        .overlay(alignment: .bottom) { Divider() }
    }

    private func load() async {
        loaded = false
        problem = nil
        await player.info.load(book)
        if !book.isAudio {
            let item = book
            let task = Task.detached { try DocumentReader.load(item) }
            do {
                let result = try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
                guard !Task.isCancelled else { return }
                guard !result.isEmpty else { throw DocumentError.unreadable }
                chapters = result
            } catch { problem = error.localizedDescription }
        }
        loaded = true
    }
}

#endif
