#if os(macOS)
import SwiftUI
import PDFKit

struct ReaderScreen: View {
    let book: LibraryBook
    @Environment(AppModel.self) private var model
    @State private var chapters = [Chapter]()
    @State private var index = 0
    @State private var arrival = Arrival.saved
    @State private var page = 0
    @State private var display = false
    @State private var contents = false
    @State private var style = ReadingStyle()
    @State private var bookOnly = false
    @State private var cues = [SpokenLine]()
    @State private var problem: String?
    @State private var originalPDF = false
    @State private var converting = false
    @State private var access = false
    private var key: String { "raven.reader." + Narration(book).directory.lastPathComponent }
    private var audio: LibraryBook? { model.books.first { $0.source == book.url } }
    private var track: Int? { audio?.files.firstIndex(of: Narration(book).file(index)) }
    private var isPDF: Bool { book.url.pathExtension.lowercased() == "pdf" }
    private var playingChapter: Int? {
        let player = model.player
        guard let current = player.book, current.source == book.url, current.files.indices.contains(player.track) else { return nil }
        return Int(current.files[player.track].deletingPathExtension().lastPathComponent)
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                Button { model.open(book) } label: {
                    Text(model.title(book)).font(RavenFont.font(16, .semibold)).lineLimit(1)
                }.buttonStyle(.plain).help("Book details")
                Spacer()
                if isPDF { Button(originalPDF ? "Text" : "PDF") { originalPDF.toggle() } }
                if !originalPDF {
                    Button("Aa") { display.toggle() }.help("Display")
                        .inWindowPanel("Display", isOpen: $display) {
                            ReaderDisplay(style: $style, bookOnly: $bookOnly) { display = false }
                        }
                }
                Button("Make audiobook") { converting = true }
                    .buttonStyle(RavenButton(primary: true))
                    .disabled(!chapters.contains { !$0.text.isEmpty } || model.conversion.job != nil)
            }.controlSize(.large).padding(16)
            Divider()
            if chapters.indices.contains(index) {
                controls
                Divider()
                Group {
                    if originalPDF {
                        PDFPageView(book: book, index: index) { index = $0 }
                    } else if chapters[index].text.isEmpty {
                        Text("No selectable text on this page.").foregroundStyle(RavenColor.icon)
                    } else {
                        ChapterText(chapter: chapters[index], nextTitle: nextTitle, arrival: arrival, style: style, active: activeLine, page: page,
                                    onSentence: playSentence, turn: { select(index + $0, from: $0 > 0 ? .top : .end) },
                                    onProgress: { [index] in saveProgress($0, at: index) }, positionKey: key + ".offset.\(index)")
                            .id(index)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(style.paper.colors.0)
                .sheet(isPresented: $converting) { MakeAudiobook(book: book, chapters: chapters) }
            } else if let problem {
                ContentUnavailableView("Couldn’t open book", systemImage: "book.closed",
                                       description: Text(problem))
            } else {
                ProgressView("Opening book…").frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(RavenColor.bgMain.ignoresSafeArea())
        .task(id: book) {
            access = book.root.startAccessingSecurityScopedResource()
            await load()
        }
        .task(id: book) {
            // Time counts while Raven is in front, until five minutes after the last key, click or scroll.
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(10))
                let idle = CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: CGEventType(rawValue: ~0)!)
                if !Task.isCancelled, NSApp.isActive, idle < 300 { model.player.addReading(seconds: 10) }
            }
        }
        .onDisappear {
            if access { book.root.stopAccessingSecurityScopedResource(); access = false }
        }
        .onChange(of: index) { _, next in
            UserDefaults.standard.set(next, forKey: key)
            cues = Narration(book).lines(next)
            if isPDF { saveProgress(1, at: next) }
        }
        .onChange(of: audio) { _, _ in cues = Narration(book).lines(index) }
        .onChange(of: model.conversion.source) { _, source in
            if source == nil { cues = Narration(book).lines(index) }
        }
        .onChange(of: playingChapter) { _, next in
            if let next, chapters.indices.contains(next), style.follow, next != index { arrival = .saved; index = next }
        }
        .onChange(of: style) { _, value in
            UserDefaults.standard.set(try? JSONEncoder().encode(value), forKey: bookOnly ? key + ".style" : "raven.display")
        }
        .onChange(of: bookOnly) { _, local in
            if local { UserDefaults.standard.set(try? JSONEncoder().encode(style), forKey: key + ".style") }
            else {
                UserDefaults.standard.removeObject(forKey: key + ".style")
                style = ReadingStyle.load("raven.display") ?? ReadingStyle()
            }
        }
    }

    private var controls: some View {
        HStack(spacing: 10) {
            Button { select(index - 1) } label: { Image(systemName: "chevron.left") }
                .help("Previous chapter").disabled(index == 0)
            Button { contents.toggle() } label: {
                HStack {
                    Text("\(index + 1). \(chapters[index].title)").lineLimit(1).monospacedDigit()
                    Spacer(minLength: 8)
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(RavenColor.icon)
                }
                .font(RavenFont.font(14, .medium)).padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 32)
                .background(RavenColor.bgStyle, in: RoundedRectangle(cornerRadius: 8))
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain).accessibilityLabel("Chapters").accessibilityValue(chapters[index].title)
            .inWindowPanel("Chapters", edge: .leading, isOpen: $contents) { chapterList }
            Button { select(index + 1) } label: { Image(systemName: "chevron.right") }
                .help("Next chapter").disabled(index + 1 >= chapters.count)
            if style.pages && !originalPDF {
                Button { page -= 1 } label: { Image(systemName: "arrow.left") }.help("Previous page")
                Button { page += 1 } label: { Image(systemName: "arrow.right") }.help("Next page")
            }
            if track != nil {
                Button {
                    if playingChapter == index, let book = model.player.book { model.player.toggle(book) }
                    else { playSentence(0) }
                } label: {
                    Label(playingChapter == index && model.player.playing ? "Pause" : "Read along", systemImage: "headphones")
                }
            }
        }.controlSize(.large).padding(.horizontal, 16).padding(.vertical, 10)
    }

    private var chapterList: some View {
        ScrollViewReader { list in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 2) {
                    ForEach(chapters.indices, id: \.self) { n in
                        PanelRow(title: "\(n + 1). \(chapters[n].title)", selected: n == index) {
                            contents = false
                            select(n)
                        }.monospacedDigit()
                    }
                }.padding(6)
            }
            .frame(width: 400, height: min(420, CGFloat(chapters.count) * 36 + 10))
            .onAppear { list.scrollTo(index, anchor: .center) }
        }
    }

    private var activeLine: Int? {
        guard playingChapter == index else { return nil }
        let seconds = model.player.seconds
        return cues.last { $0.start <= seconds }?.sentence
    }

    private func saveProgress(_ fraction: Double, at chapter: Int) {
        // A chapter that is leaving the screen must not overwrite the new one.
        guard chapter == index, !chapters.isEmpty else { return }
        model.player.setProgress(book, Chapter.progress(chapters, index: index, fraction: fraction, pages: isPDF))
    }

    /// PDF chapters are single pages, so they need no page between them.
    private var nextTitle: String? {
        !isPDF && chapters.indices.contains(index + 1) ? chapters[index + 1].title : nil
    }

    private func select(_ next: Int, from edge: Arrival = .saved) {
        guard chapters.indices.contains(next), next != index else { return }
        let follow = style.follow && playingChapter != nil && model.player.playing
        arrival = edge
        index = next
        if follow {
            if let audio, let track { model.player.play(audio, track: track, at: 0) }
            else if let current = model.player.book { model.player.toggle(current) }
        }
    }

    private func playSentence(_ sentence: Int) {
        guard let audio, let track else { return }
        model.player.play(audio, track: track, at: cues.first { $0.sentence == sentence }?.start ?? 0)
    }

    private func load() async {
        let requested = model.initialChapter
        model.initialChapter = nil
        let shouldConvert = model.showConversion
        model.showConversion = false
        let local = ReadingStyle.load(key + ".style")
        bookOnly = local != nil
        style = local ?? ReadingStyle.load("raven.display") ?? ReadingStyle()
        let source = book
        let task = Task.detached(priority: .userInitiated) { try DocumentReader.load(source) }
        do {
            let result = try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
            try Task.checkCancellation()
            guard !result.isEmpty else { throw DocumentError.unreadable }
            index = min(result.count - 1, max(0, requested ?? playingChapter ?? UserDefaults.standard.integer(forKey: key)))
            chapters = result
            if !shouldConvert {
                model.player.markReading(book)
                if isPDF { saveProgress(1, at: index) }
            }
            cues = Narration(book).lines(index)
            originalPDF = isPDF
            converting = shouldConvert && result.contains { !$0.text.isEmpty }
        } catch { problem = (error as? DocumentError ?? .unreadable).localizedDescription }
    }
}

struct PDFPageView: NSViewRepresentable {
    let book: LibraryBook
    let index: Int
    let turned: (Int) -> Void

    final class Pages: NSObject {
        var turned: (Int) -> Void = { _ in }
        @objc func changed(_ note: Notification) {
            guard let view = note.object as? PDFView, let page = view.currentPage, let index = view.document?.index(for: page) else { return }
            turned(index)
        }
    }

    func makeCoordinator() -> Pages { Pages() }

    func makeNSView(context: Context) -> PDFView {
        let view = PDFView()
        let scoped = book.root.startAccessingSecurityScopedResource()
        defer { if scoped { book.root.stopAccessingSecurityScopedResource() } }
        view.displayMode = .singlePage
        view.autoScales = true
        view.document = PDFDocument(url: book.url)
        if let page = view.document?.page(at: index) { view.go(to: page) }
        NotificationCenter.default.addObserver(context.coordinator, selector: #selector(Pages.changed), name: .PDFViewPageChanged, object: view)
        return view
    }
    func updateNSView(_ view: PDFView, context: Context) {
        context.coordinator.turned = { next in
            if next != index { DispatchQueue.main.async { turned(next) } }
        }
        if let page = view.document?.page(at: index), view.currentPage != page { view.go(to: page) }
    }
}
#endif
