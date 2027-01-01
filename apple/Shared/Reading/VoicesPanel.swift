#if os(macOS)
import AVFoundation
import SwiftUI

struct VoiceFilter: Equatable {
    var gender: String?
    var accent: String?

    func matches(_ voice: LocalVoice) -> Bool {
        (gender == nil || voice.gender == gender) && (accent == nil || voice.accent == accent)
    }
}

/// The voices a listener keeps at hand, in the order they were saved.
struct SavedVoices: DynamicProperty {
    static let limit = 5
    @AppStorage("raven.savedVoices") private var stored = ""
    var voices: [LocalVoice] { stored.split(separator: "|").compactMap { SharedCore.voice(String($0)) } }
    var isFull: Bool { voices.count >= Self.limit }

    func contains(_ voice: LocalVoice) -> Bool { voices.contains { $0.id == voice.id } }

    func toggle(_ voice: LocalVoice) {
        let ids = voices.map(\.id)
        stored = (ids.contains(voice.id) ? ids.filter { $0 != voice.id } : ids + [voice.id]).joined(separator: "|")
    }
}

struct VoicesPanel: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(AppModel.self) private var model
    private var saved = SavedVoices()
    @State private var filter = VoiceFilter()
    @State private var playing: String?
    @State private var sample: AVAudioPlayer?
    @State private var end: Task<Void, Never>?
    @State private var sampleMissing = false
    @State private var removing = false
    private var store: VoiceStore { model.voices }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Voices").font(RavenFont.font(22, .semibold))
            if !store.ready { VoiceDownload(store: store) }
            filters
            ScrollView {
                LazyVStack(spacing: 2) {
                    ForEach(SharedCore.voices.filter(filter.matches)) { row($0) }
                }
            }
            if sampleMissing { Text("This sample is missing.").foregroundStyle(.red).font(RavenFont.font(14)) }
            Divider()
            footer
        }
        .padding(24).frame(width: 520, height: 500).ravenPresentation()
        .onDisappear { stop() }
        .alert("Remove the voices?", isPresented: $removing) {
            Button("Remove", role: .destructive) { store.remove() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This frees \(SharedCore.voicePackage?.size ?? "space"). The audiobooks you made keep their audio. You can download the voices again at any time.")
        }
    }

    private var filters: some View {
        HStack(spacing: 4) {
            Chip(title: "All", active: filter == VoiceFilter()) { filter = VoiceFilter() }
            genderChip("Male")
            genderChip("Female")
            accentChip("American")
            accentChip("British")
        }
        .accessibilityElement(children: .contain).accessibilityLabel("Show")
    }

    private func genderChip(_ title: String) -> some View {
        let value = title.lowercased()
        return Chip(title: title, active: filter.gender == value) { filter.gender = filter.gender == value ? nil : value }
    }

    private func accentChip(_ title: String) -> some View {
        Chip(title: title, active: filter.accent == title) { filter.accent = filter.accent == title ? nil : title }
    }

    private var footer: some View {
        HStack(spacing: 12) {
            Text(saved.isFull ? "You saved \(SavedVoices.limit) voices. Remove one to save another."
                : "Save up to \(SavedVoices.limit) voices to choose from when you make an audiobook.")
                .font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                .fixedSize(horizontal: false, vertical: true)
            Spacer()
            if store.installed {
                Button("Remove · \(SharedCore.voicePackage?.size ?? "")") { removing = true }
                    .buttonStyle(RavenButton(compact: true)).fixedSize()
                    .disabled(model.conversion.job != nil)
            }
            Button("Done") { dismiss() }
                .buttonStyle(RavenButton(primary: true, compact: true)).keyboardShortcut(.cancelAction)
        }
    }

    private func row(_ voice: LocalVoice) -> some View {
        let isSaved = saved.contains(voice), isPlaying = playing == voice.id
        return HStack(spacing: 12) {
            VoiceAvatar(voice: voice)
            VStack(alignment: .leading, spacing: 2) {
                Text(voice.name).font(RavenFont.font(15, .semibold))
                Text(voice.detail).font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
            }
            Spacer()
            Button { play(voice) } label: {
                Image(systemName: isPlaying ? "stop.circle" : "play.circle").font(.system(size: 21))
                    .foregroundStyle(RavenColor.primary).frame(width: 36, height: 36).contentShape(Rectangle())
            }
            .help(isPlaying ? "Stop the sample" : "Play a sample")
            .accessibilityLabel(isPlaying ? "Stop the sample" : "Play a sample of \(voice.name)")
            Button { saved.toggle(voice) } label: {
                Image(systemName: isSaved ? "bookmark.fill" : "bookmark").font(.system(size: 16))
                    .foregroundStyle(isSaved ? RavenColor.primary : RavenColor.icon)
                    .frame(width: 36, height: 36).contentShape(Rectangle())
            }
            .disabled(!isSaved && saved.isFull)
            .help(isSaved ? "Remove from saved voices" : "Save this voice")
            .accessibilityLabel(isSaved ? "Remove \(voice.name) from saved voices" : "Save \(voice.name)")
        }
        .buttonStyle(.plain).padding(.vertical, 6).padding(.trailing, 8)
    }

    private func stop() {
        end?.cancel()
        sample?.stop()
        sample = nil
        playing = nil
    }

    private func play(_ voice: LocalVoice) {
        let wasPlaying = playing == voice.id
        stop()
        guard !wasPlaying else { return }
        if model.player.playing, let book = model.player.book { model.player.toggle(book) }
        let player = try? AVAudioPlayer(contentsOf: store.runtime.sample(of: voice))
        sampleMissing = player?.play() != true
        guard let player, !sampleMissing else { return }
        sample = player
        playing = voice.id
        end = Task {
            try? await Task.sleep(for: .seconds(player.duration))
            if !Task.isCancelled { stop() }
        }
    }
}

/// Female voices are pink and male voices blue, as on Android.
struct VoiceAvatar: View {
    let voice: LocalVoice
    var size: CGFloat = 38

    var body: some View {
        Text(voice.name.prefix(1)).font(RavenFont.font(size * 0.42, .semibold)).foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(voice.gender == "female" ? RavenColor.femaleVoice : RavenColor.maleVoice, in: Circle())
            .accessibilityHidden(true)
    }
}

/// The one download the voices need. Samples play before it, so the listener can choose first.
private struct VoiceDownload: View {
    let store: VoiceStore

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if store.runtime.available {
                Text("Get all \(SharedCore.voices.count) voices").font(RavenFont.font(16, .semibold))
                Text("One download, and your Mac can read any e-book aloud without the internet.")
                    .font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                if let error = store.error { Text(error).font(RavenFont.font(13)).foregroundStyle(.red) }
                if let job = store.job {
                    HStack(spacing: 12) {
                        ProgressView(value: store.progress).tint(RavenColor.primary)
                        Text(store.progress.formatted(.percent.precision(.fractionLength(0)))).monospacedDigit().font(RavenFont.font(13))
                        Button("Stop") { job.cancel() }.buttonStyle(RavenButton(compact: true))
                    }
                } else {
                    Button(store.error == nil ? "Download · \(SharedCore.voicePackage?.size ?? "")" : "Try again") { store.install() }
                        .buttonStyle(RavenButton(primary: true, compact: true))
                }
            } else {
                Text(VoiceError.unavailable.localizedDescription).foregroundStyle(RavenColor.icon)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(16).frame(maxWidth: .infinity, alignment: .leading)
        .background(RavenColor.bgTertiary, in: RoundedRectangle(cornerRadius: 12))
    }
}

struct MakeAudiobook: View {
    let book: LibraryBook
    let chapters: [Chapter]
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @AppStorage("raven.voice") private var chosen = ""
    @AppStorage("raven.conversionConsent") private var consent = false
    private let saved = SavedVoices()
    @State private var confirmed = false
    @State private var voices = false
    @State private var selected = Set<Int>()

    init(book: LibraryBook, chapters: [Chapter]) {
        self.book = book
        self.chapters = chapters
    }

    private var voice: LocalVoice? { SharedCore.voice(chosen) ?? saved.voices.first ?? SharedCore.voices.first }
    private var choices: [LocalVoice] { saved.voices.isEmpty ? SharedCore.voices : saved.voices }

    private var available: [Int] { chapters.indices.filter { !chapters[$0].text.isEmpty } }
    @State private var missing = Set<Int>()
    private func missingChapters() -> Set<Int> {
        let audio = Narration(book)
        return Set(available.filter { !FileManager.default.fileExists(atPath: audio.file($0).path) })
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Make audiobook").font(RavenFont.font(21, .semibold))
            Text(model.title(book)).foregroundStyle(RavenColor.icon).lineLimit(1)
            if !consent {
                Text("Make audio only from books you own or may copy, for your own listening. Do not share it.")
                    .fixedSize(horizontal: false, vertical: true)
                Toggle("I own this book or have permission", isOn: $confirmed)
            } else if !model.voices.ready {
                VoiceDownload(store: model.voices)
            } else {
                voiceRow
                chapterList
            }
            buttons
        }
        .padding(24).frame(width: 536).panelHost().ravenPresentation()
        .onAppear {
            missing = missingChapters()
            selected = missing
        }
        .sheet(isPresented: $voices) { VoicesPanel() }
    }

    private var voiceRow: some View {
        HStack {
            Text("Voice").font(RavenFont.font(15, .semibold))
            Spacer()
            PanelMenu(name: "Voice") {
                ForEach(choices) { item in
                    PanelRow(title: "\(item.name) · \(item.detail)", selected: item.id == voice?.id) { chosen = item.id }
                }
                Divider().padding(.vertical, 4)
                PanelRow(title: "All voices", symbol: "waveform") { voices = true }
            } label: { _ in
                HStack(spacing: 8) {
                    if let voice {
                        VoiceAvatar(voice: voice, size: 24)
                        Text(voice.name).lineLimit(1)
                    }
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(RavenColor.icon)
                }
                .font(RavenFont.font(14, .medium)).padding(.horizontal, 10).frame(minHeight: 36)
                .background(RavenColor.bgTertiary, in: RoundedRectangle(cornerRadius: 10))
            }
        }
    }

    @ViewBuilder private var chapterList: some View {
        HStack {
            Text("Chapters · \(selected.count)/\(available.count)").font(RavenFont.font(15, .semibold))
            Spacer()
            Button("All") { selected = Set(available) }.buttonStyle(RavenButton(compact: true))
            Button("Without audio") { selected = missing }.buttonStyle(RavenButton(compact: true))
        }
        let ready = Set(available).subtracting(missing)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                ForEach(available, id: \.self) { index in
                    HStack {
                        Toggle(chapters[index].title, isOn: Binding(
                            get: { selected.contains(index) },
                            set: { if $0 { selected.insert(index) } else { selected.remove(index) } }
                        )).lineLimit(1)
                        Spacer()
                        if ready.contains(index) { Image(systemName: "headphones").help("Audio ready") }
                    }
                }
            }
        }
        .padding(12)
        .frame(height: min(166, 26 + 34 * CGFloat(available.count)))
        .background(RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 10))
        if !selected.isDisjoint(with: ready) {
            Text("Selected chapters with audio will be replaced.").foregroundStyle(RavenColor.icon)
        }
    }

    private var buttons: some View {
        HStack {
            Spacer()
            if consent, let audio = model.books.first(where: { $0.source == book.url }) {
                Button("Open audiobook") {
                    dismiss()
                    model.listen(audio)
                }.buttonStyle(RavenButton())
            }
            CancelButton { dismiss() }
            if consent {
                Button("Make audiobook") { start() }
                    .buttonStyle(RavenButton(primary: true))
                    .disabled(selected.isEmpty || model.conversion.job != nil || voice == nil || !model.voices.ready)
                    .keyboardShortcut(.defaultAction)
            } else {
                Button("Continue") { consent = true }.buttonStyle(RavenButton(primary: true)).disabled(!confirmed).keyboardShortcut(.defaultAction)
            }
        }
    }

    private func start() {
        guard let voice else { return }
        if model.player.book?.source == book.url { model.player.close() }
        model.conversion.begin(book, chapters: chapters, selected: selected.sorted(), voice: voice, model: model)
        dismiss()
    }
}

struct ConversionStatus: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        let job = model.conversion
        if let book = job.source {
            Divider()
            HStack {
                VStack(alignment: .leading, spacing: 5) {
                    Text(model.title(book)).font(RavenFont.font(14, .medium)).lineLimit(1)
                    ProgressView(value: job.fraction)
                    Text("Making audiobook · Chapter \(job.chapter) · \(job.fraction.formatted(.percent.precision(.fractionLength(0))))")
                        .foregroundStyle(RavenColor.icon)
                }
                Button("Stop") { job.job?.cancel() }.buttonStyle(RavenButton(compact: true))
            }.padding(.horizontal, 20).padding(.vertical, 10)
        }
    }
}
#endif
