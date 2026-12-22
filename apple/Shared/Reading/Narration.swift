#if os(macOS)
import AVFoundation
import Observation

struct SpokenLine: Codable, Sendable {
    let sentence: Int
    let start: Double
}

struct Narration {
    let directory: URL
    init(_ book: LibraryBook) {
        directory = URL.applicationSupportDirectory.appending(path: "Raven/Narrations/\(book.storageID)", directoryHint: .isDirectory)
    }

    func file(_ chapter: Int) -> URL {
        directory.appendingPathComponent(String(format: "%06d.m4a", chapter))
    }

    func lines(_ chapter: Int) -> [SpokenLine] {
        guard let data = try? Data(contentsOf: file(chapter).appendingPathExtension("json")) else { return [] }
        return (try? JSONDecoder().decode([SpokenLine].self, from: data)) ?? []
    }

    func audiobook(for source: LibraryBook) -> LibraryBook? {
        let files = ((try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil, options: .skipsHiddenFiles)) ?? [])
            .filter { $0.pathExtension == "m4a" && Int($0.deletingPathExtension().lastPathComponent) != nil }
            .sorted { $0.path < $1.path }
        guard !files.isEmpty else { return nil }
        let added = try? directory.resourceValues(forKeys: [.creationDateKey]).creationDate
        return LibraryBook(url: directory, root: source.root, files: files, isAudio: true, source: source.url, added: added ?? .distantPast)
    }
}

enum SpeechFailure: LocalizedError {
    case noAudio
    var errorDescription: String? { "This voice did not produce audio. Choose another installed voice." }
}

// AVSpeechSynthesizer delivers PCM buffers serially, ending each utterance with a zero- or one-frame sentinel.
private final class AudioSink: @unchecked Sendable {
    let url: URL
    var file: AVAudioFile?
    var seconds: Double { guard let file else { return 0 }; return Double(file.length) / file.processingFormat.sampleRate }
    init(_ url: URL) { self.url = url }

    func append(_ buffer: AVAudioPCMBuffer) throws {
        if file == nil {
            file = try AVAudioFile(forWriting: url, settings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: buffer.format.sampleRate,
                AVNumberOfChannelsKey: buffer.format.channelCount,
                AVEncoderBitRateKey: 64000
            ], commonFormat: buffer.format.commonFormat, interleaved: buffer.format.isInterleaved)
        }
        try file?.write(from: buffer)
    }
}

@MainActor
final class SpeechWriter {
    private let synth = AVSpeechSynthesizer()
    private let runtime: VoiceRuntime
    private var session: VoiceSession?

    init(runtime: VoiceRuntime = VoiceRuntime()) { self.runtime = runtime }

    func render(_ chapter: Chapter, voice: String, rate: Float, to output: URL, progress: (Double) -> Void) async throws {
        if session?.id != voice || session?.rate != rate {
            session = nil
            if let package = VoicePackage.containing(voice), let profile = package.voices.first(where: { $0.id == voice }) {
                session = try VoiceSession(voice: profile, package: package, rate: rate, runtime: runtime)
            } else if voice.contains("/") {
                throw VoiceError.unavailable
            }
        }
        let fm = FileManager.default
        try fm.createDirectory(at: output.deletingLastPathComponent(), withIntermediateDirectories: true)
        let temp = output.deletingLastPathComponent().appendingPathComponent(".\(UUID().uuidString).m4a")
        let sink = AudioSink(temp)
        defer { sink.file = nil; try? fm.removeItem(at: temp) }
        let sentences = chapter.paragraphs.flatMap(SharedCore.sentences)
        var cues = [SpokenLine]()
        var index = 0
        while index < sentences.count {
            try Task.checkCancellation()
            let first = index
            var weight = 0
            repeat {
                weight += max(1, sentences[index].count)
                index += 1
            } while index < sentences.count && weight + sentences[index].count < (session == nil ? 450 : 400)
            let start = sink.seconds
            let text = sentences[first..<index].joined(separator: " ")
            if let session {
                for part in VoiceSession.chunks(text) {
                    try Task.checkCancellation()
                    let buffer = try await session.speak(part)
                    try sink.append(buffer)
                }
            } else {
                let utterance = AVSpeechUtterance(string: text)
                utterance.voice = AVSpeechSynthesisVoice(identifier: voice) ?? AVSpeechSynthesisVoice(language: nil)
                utterance.rate = rate
                try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                    let completion = Completion(continuation)
                    DispatchQueue.global().asyncAfter(deadline: .now() + 90) { [weak completion] in
                        completion?.finish(.failure(SpeechFailure.noAudio))
                    }
                    synth.write(utterance) { @Sendable buffer in
                        guard let pcm = buffer as? AVAudioPCMBuffer, pcm.frameLength > 1 else {
                            completion.finish(.success(()))
                            return
                        }
                        completion.write(pcm, to: sink)
                    }
                }
            }
            let duration = sink.seconds - start
            var offset = 0
            for n in first..<index {
                cues.append(SpokenLine(sentence: n, start: start + duration * Double(offset) / Double(weight)))
                offset += max(1, sentences[n].count)
            }
            progress(Double(index) / Double(sentences.count))
        }
        try Task.checkCancellation()
        guard sink.seconds > 0 else { throw SpeechFailure.noAudio }
        sink.file = nil
        try JSONEncoder().encode(cues).write(to: output.appendingPathExtension("json"), options: .atomic)
        if fm.fileExists(atPath: output.path) { _ = try fm.replaceItemAt(output, withItemAt: temp) }
        else { try fm.moveItem(at: temp, to: output) }
    }

    private final class Completion: @unchecked Sendable {
        private let lock = NSLock()
        private var continuation: CheckedContinuation<Void, Error>?
        init(_ continuation: CheckedContinuation<Void, Error>) { self.continuation = continuation }
        func write(_ pcm: AVAudioPCMBuffer, to sink: AudioSink) {
            lock.withLock {
                guard continuation != nil else { return }
                do { try sink.append(pcm) }
                catch {
                    continuation?.resume(throwing: error)
                    continuation = nil
                }
            }
        }
        func finish(_ result: Result<Void, Error>) {
            lock.withLock {
                continuation?.resume(with: result)
                continuation = nil
            }
        }
    }
}

@MainActor @Observable
final class Conversion {
    private(set) var source: LibraryBook?
    private(set) var fraction = 0.0
    private(set) var chapter = 0
    private(set) var job: Task<Void, Never>?

    func begin(_ book: LibraryBook, chapters: [Chapter], selected: [Int], voice: String, rate: Float, model: AppModel) {
        guard job == nil, !selected.isEmpty else { return }
        source = book
        fraction = 0
        let narration = Narration(book)
        job = Task {
            defer { job = nil; source = nil }
            do {
                let writer = SpeechWriter()
                for (offset, index) in selected.enumerated() {
                    try Task.checkCancellation()
                    chapter = index + 1
                    try await writer.render(chapters[index], voice: voice, rate: rate, to: narration.file(index)) {
                        self.fraction = (Double(offset) + $0) / Double(selected.count)
                    }
                    model.updateNarration(for: book)
                }
            } catch is CancellationError {
            } catch { if !Task.isCancelled { model.errorMessage = error.localizedDescription } }
        }
    }
}
#endif
