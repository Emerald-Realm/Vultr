#if os(macOS)
import AVFoundation
import SwiftUI

struct VoicesPanel: View {
    private enum Grouping {
        case raven, system, saved
    }
    @Environment(\.dismiss) private var dismiss
    @Environment(AppModel.self) private var model
    @AppStorage("raven.savedVoices") private var saved = ""
    @AppStorage("raven.voice") private var voice = ""
    @AppStorage("raven.rate") private var rate = 0.5
    @State private var search = ""
    @State private var group = Grouping.raven
    @State private var preview: Task<Void, Never>?
    @State private var playing: String?
    @State private var previewError: String?
    @State private var audio: AVAudioPlayer?
    private let systemVoices = AVSpeechSynthesisVoice.speechVoices().sorted { $0.name < $1.name }
    private var favorites: [String] { saved.split(separator: "|").map(String.init) }
    private var store: VoiceStore { model.voices }
    private var fixedRate: Bool { VoicePackage.containing(voice).map { $0.onnx == nil } ?? false }

    private func matches(_ id: String, _ description: String) -> Bool {
        (group != .saved || favorites.contains(id)) &&
        (search.isEmpty || description.localizedStandardContains(search))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("Voices").font(RavenFont.font(22, .semibold))
                Spacer()
                Picker("Voices", selection: $group) {
                    Text("Raven").tag(Grouping.raven)
                    Text("Mac").tag(Grouping.system)
                    Text("Saved · \(favorites.count)/5").tag(Grouping.saved)
                }.labelsHidden().pickerStyle(.segmented).fixedSize()
            }
            TextField("Search by name, language or accent", text: $search).textFieldStyle(.roundedBorder)
            voiceList
            if let previewError { Text(previewError).foregroundStyle(.red).font(RavenFont.font(14)) }
            Divider()
            HStack(spacing: 12) {
                if fixedRate {
                    Text("Phonon uses its natural speaking speed.").font(RavenFont.font(14)).foregroundStyle(RavenColor.icon)
                    Spacer()
                } else {
                    Text("Speed")
                    Slider(value: $rate, in: 0.35...0.65, step: 0.025).accessibilityLabel("Voice speed")
                    Text((rate * 2).formatted(.number.precision(.fractionLength(1...2))) + "×")
                        .monospacedDigit().frame(width: 52)
                }
                Button("Done") { dismiss() }
                    .buttonStyle(RavenButton(primary: true)).keyboardShortcut(.defaultAction)
            }
        }
        .padding(24).frame(width: 550, height: 500).ravenPresentation()
        .onAppear { if !store.runtime.available { group = .system } }
        .onDisappear { stop() }
    }

    private var voiceList: some View {
        let packages = SharedCore.voicePackages.filter { package in
            package.voices.contains { matches($0.id, "\($0.name) \($0.accent) English \(package.name)") }
        }
        let system = group == .raven ? [] : systemVoices.filter {
            matches($0.identifier, "\($0.name) \(language($0))")
        }
        return ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if group != .system && !store.runtime.available {
                    Text(VoiceError.unavailable.localizedDescription).foregroundStyle(RavenColor.icon)
                } else if system.isEmpty && (group == .system || packages.isEmpty) {
                    Text(group == .saved && favorites.isEmpty ? "Use the star beside a voice to save it here." : "No matching voices.")
                        .foregroundStyle(RavenColor.icon).padding(.vertical, 24)
                }
                if group != .system && store.runtime.available {
                    ForEach(packages) { package in
                        packageHeader(package)
                        if store.installed.contains(package.id) {
                            ForEach(package.voices) { item in
                                if matches(item.id, "\(item.name) \(item.accent) English \(package.name)") {
                                    row(item.id, item.name, "\(item.accent) English · \(item.gender.capitalized)")
                                }
                            }
                        }
                    }
                }
                ForEach(system, id: \.identifier) { item in
                    row(item.identifier, item.name, language(item))
                }
            }.padding(.trailing, 8)
        }
    }

    private func language(_ item: AVSpeechSynthesisVoice) -> String {
        Locale.current.localizedString(forIdentifier: item.language) ?? item.language
    }

    private func packageHeader(_ package: VoicePackage) -> some View {
        let installed = store.installed.contains(package.id)
        return VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text(package.name).font(RavenFont.font(16, .semibold))
                Spacer()
                if installed {
                    Label("Installed", systemImage: "checkmark.circle").foregroundStyle(RavenColor.icon)
                } else if let job = store.jobs[package.id] {
                    ProgressView().controlSize(.small)
                    Button("Cancel") { job.cancel() }.buttonStyle(RavenButton(compact: true))
                } else {
                    Button("Download · \(package.size)") { store.install(package) }
                        .buttonStyle(RavenButton(primary: true, compact: true))
                }
            }
            if !installed { Text(package.voices.map(\.name).joined(separator: ", ")) }
            Text(package.licence).font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                .fixedSize(horizontal: false, vertical: true)
            if let error = store.errors[package.id] { Text(error).foregroundStyle(.red) }
        }.padding(.vertical, 12)
    }

    private func row(_ id: String, _ name: String, _ detail: String) -> some View {
        let pinned = favorites.contains(id)
        return HStack(spacing: 12) {
            Button { play(id) } label: {
                Image(systemName: playing == id ? "stop.fill" : "play.fill")
                    .font(.system(size: 15)).foregroundStyle(RavenColor.primary)
                    .frame(width: 36, height: 36).background(RavenColor.primary.opacity(0.12), in: Circle())
            }
            .help(playing == id ? "Stop preview" : "Preview voice").accessibilityLabel("Preview \(name)")
            Button { voice = id } label: {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(name).font(RavenFont.font(15, .semibold))
                        Text(detail).font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                    }
                    Spacer()
                    if id == voice { Image(systemName: "checkmark").foregroundStyle(RavenColor.primary) }
                }.contentShape(Rectangle())
            }.accessibilityAddTraits(id == voice ? .isSelected : [])
            Button {
                saved = (pinned ? favorites.filter { $0 != id } : favorites + [id]).joined(separator: "|")
            } label: {
                Image(systemName: pinned ? "star.fill" : "star").frame(width: 36, height: 36)
                    .foregroundStyle(pinned ? RavenColor.primary : RavenColor.icon)
            }
            .disabled(!pinned && favorites.count >= 5)
            .help(pinned ? "Remove from saved voices" : "Save voice")
            .accessibilityLabel(pinned ? "Unsave \(name)" : "Save \(name)")
        }
        .buttonStyle(.plain).padding(.vertical, 9).padding(.horizontal, 8)
        .background(id == voice ? RavenColor.primary.opacity(0.08) : .clear, in: RoundedRectangle(cornerRadius: 10))
    }

    private func stop() {
        preview?.cancel()
        audio?.stop()
        audio = nil
        playing = nil
    }

    private func play(_ id: String) {
        let wasPlaying = playing == id
        stop()
        guard !wasPlaying else { return }
        if model.player.playing, let book = model.player.book { model.player.toggle(book) }
        previewError = nil
        playing = id
        preview = Task {
            let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
            defer {
                try? FileManager.default.removeItem(at: directory)
                if !Task.isCancelled { playing = nil; audio = nil }
            }
            do {
                let file = directory.appending(path: "preview.m4a")
                let chapter = Chapter(title: "", text: "Welcome to Raven. Listen to a preview of this voice.")
                try await SpeechWriter().render(chapter, voice: id, rate: Float(rate), to: file) { _ in }
                try Task.checkCancellation()
                let player = try AVAudioPlayer(contentsOf: file)
                guard player.play() else { throw SpeechFailure.noAudio }
                audio = player
                try await Task.sleep(for: .seconds(player.duration))
            } catch {
                if !Task.isCancelled { previewError = error.localizedDescription }
            }
        }
    }
}

struct MakeAudiobook: View {
    let book: LibraryBook
    let chapters: [Chapter]
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @AppStorage("raven.voice") private var voice = ""
    @AppStorage("raven.rate") private var rate = 0.5
    @AppStorage("raven.conversionConsent") private var consent = false
    @State private var confirmed = false
    @State private var voices = false
    @State private var selected = Set<Int>()

    private var voiceName: String? {
        if let package = VoicePackage.containing(voice) {
            guard model.voices.runtime.available, model.voices.installed.contains(package.id) else { return nil }
            return package.voices.first(where: { $0.id == voice })?.name
        }
        return AVSpeechSynthesisVoice(identifier: voice)?.name
    }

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
            } else {
                HStack {
                    Text("Voice").font(RavenFont.font(15, .semibold))
                    Spacer()
                    Text(voiceName ?? "Choose a voice").lineLimit(1)
                    Button("Manage voices") { voices = true }.buttonStyle(RavenButton(compact: true))
                }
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
            HStack {
                Spacer()
                if consent, let audio = model.books.first(where: { $0.source == book.url }) {
                    Button("Open audiobook") {
                        dismiss()
                        model.listen(audio)
                    }.buttonStyle(RavenButton())
                }
                Button("Cancel") { dismiss() }.buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
                if consent {
                    Button("Make audiobook") {
                        if model.player.book?.source == book.url { model.player.close() }
                        model.conversion.begin(book, chapters: chapters, selected: selected.sorted(), voice: voice, rate: Float(rate), model: model)
                        dismiss()
                    }
                    .buttonStyle(RavenButton(primary: true))
                    .disabled(selected.isEmpty || model.conversion.job != nil || voiceName == nil)
                    .keyboardShortcut(.defaultAction)
                } else {
                    Button("Continue") { consent = true }.buttonStyle(RavenButton(primary: true)).disabled(!confirmed).keyboardShortcut(.defaultAction)
                }
            }
        }
        .padding(24).frame(width: 536).ravenPresentation()
        .onAppear {
            missing = missingChapters()
            selected = missing
            if voice.isEmpty {
                let local = SharedCore.voicePackages.first { model.voices.installed.contains($0.id) }
                voice = (model.voices.runtime.available ? local?.voices.first?.id : nil)
                    ?? AVSpeechSynthesisVoice(language: nil)?.identifier ?? AVSpeechSynthesisVoice(language: "en-US")?.identifier ?? ""
            }
        }
        .sheet(isPresented: $voices) { VoicesPanel() }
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
