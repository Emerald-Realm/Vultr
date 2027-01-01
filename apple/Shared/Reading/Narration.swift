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
    var errorDescription: String? { "This voice did not produce audio. Try again or choose another voice." }
}

private final class AudioSink {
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
    private let runtime: VoiceRuntime
    private var session: VoiceSession?

    init(runtime: VoiceRuntime = VoiceRuntime()) { self.runtime = runtime }

    private func session(for voice: LocalVoice) throws -> VoiceSession {
        if let session, session.voice == voice.id { return session }
        let started = try VoiceSession(voice: voice, runtime: runtime)
        session = started
        return started
    }

    func render(_ chapter: Chapter, voice: LocalVoice, to output: URL, progress: (Double) -> Void) async throws {
        let session = try session(for: voice)
        let fm = FileManager.default
        try fm.createDirectory(at: output.deletingLastPathComponent(), withIntermediateDirectories: true)
        let temp = output.deletingLastPathComponent().appendingPathComponent(".\(UUID().uuidString).m4a")
        let sink = AudioSink(temp)
        defer { sink.file = nil; try? fm.removeItem(at: temp) }
        let sentences = chapter.paragraphs.flatMap(SharedCore.sentences)
        let passages = Self.passages(sentences)
        let parts = passages.flatMap(\.parts)
        var cues = [SpokenLine]()
        var sent = 0, received = 0
        for passage in passages {
            let start = sink.seconds
            for _ in passage.parts {
                while sent < min(parts.count, received + VoiceSession.lookahead) {
                    session.send(parts[sent])
                    sent += 1
                }
                try sink.append(try await session.receive())
                received += 1
            }
            let weights = sentences[passage.range].map { max(1, $0.count) }
            let secondsPerCharacter = (sink.seconds - start) / Double(weights.reduce(0, +))
            var offset = 0
            for (sentence, weight) in zip(passage.range, weights) {
                cues.append(SpokenLine(sentence: sentence, start: start + secondsPerCharacter * Double(offset)))
                offset += weight
            }
            progress(Double(passage.range.upperBound) / Double(sentences.count))
        }
        try Task.checkCancellation()
        guard sink.seconds > 0 else { throw SpeechFailure.noAudio }
        sink.file = nil
        try JSONEncoder().encode(cues).write(to: output.appendingPathExtension("json"), options: .atomic)
        if fm.fileExists(atPath: output.path) { _ = try fm.replaceItemAt(output, withItemAt: temp) }
        else { try fm.moveItem(at: temp, to: output) }
    }

    private struct Passage {
        let range: Range<Int>
        let parts: [String]
    }

    /// Whole sentences up to about 400 characters, which the voice reads with a natural flow.
    private static func passages(_ sentences: [String]) -> [Passage] {
        var result = [Passage]()
        var index = 0
        while index < sentences.count {
            let first = index
            var length = 0
            repeat {
                length += max(1, sentences[index].count)
                index += 1
            } while index < sentences.count && length + sentences[index].count < 400
            result.append(Passage(range: first..<index, parts: VoiceSession.chunks(sentences[first..<index].joined(separator: " "))))
        }
        return result
    }
}

@MainActor @Observable
final class Conversion {
    private(set) var source: LibraryBook?
    private(set) var fraction = 0.0
    private(set) var chapter = 0
    private(set) var job: Task<Void, Never>?

    func begin(_ book: LibraryBook, chapters: [Chapter], selected: [Int], voice: LocalVoice, model: AppModel) {
        guard job == nil, !selected.isEmpty else { return }
        source = book
        fraction = 0
        let narration = Narration(book)
        job = Task {
            defer { job = nil; source = nil }
            do {
                let writer = SpeechWriter(runtime: model.voices.runtime)
                for (offset, index) in selected.enumerated() {
                    try Task.checkCancellation()
                    chapter = index + 1
                    try await writer.render(chapters[index], voice: voice, to: narration.file(index)) {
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
