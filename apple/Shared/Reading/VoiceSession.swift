#if os(macOS)
import AVFoundation
import Darwin

/// One model load per conversion. The helper reads several passages at once and answers in the
/// order they were sent. Closing stdin also lets it exit when Raven quits.
final class VoiceSession: @unchecked Sendable {
    static let sampleRate = 24000.0
    /// Two passages for each of the helper's readers, so none of them waits for the next one.
    static let lookahead = 8
    let voice: String
    private let process = Process()
    private let sending = DispatchQueue(label: "Raven.voice.send", qos: .userInitiated)
    private let receiving = DispatchQueue(label: "Raven.voice.receive", qos: .userInitiated)
    private let input = Pipe()
    private let output = Pipe()

    init(voice: LocalVoice, runtime: VoiceRuntime) throws {
        guard runtime.available, let package = SharedCore.voicePackage else { throw VoiceError.unavailable }
        guard package.installed(in: runtime.root) else { throw VoiceError.missing }
        self.voice = voice.id
        process.executableURL = runtime.executable
        process.arguments = [runtime.root.appending(path: package.id).path, voice.speaker]
        process.standardInput = input
        process.standardOutput = output
        process.standardError = FileHandle.nullDevice
        _ = fcntl(input.fileHandleForWriting.fileDescriptor, F_SETNOSIGPIPE, 1)
        try process.run()
    }

    deinit { try? input.fileHandleForWriting.close() }

    /// A failed write ends the helper, and the next `receive` reports it.
    func send(_ text: String) {
        sending.async { [self] in
            let data = Data(text.utf8)
            var count = UInt32(data.count).littleEndian
            do { try input.fileHandleForWriting.write(contentsOf: withUnsafeBytes(of: &count) { Data($0) } + data) }
            catch { terminate() }
        }
    }

    func receive() async throws -> AVAudioPCMBuffer {
        let bytes = try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Data, Error>) in
                receiving.async { [self] in
                    let timeout = DispatchWorkItem { [weak self] in self?.terminate() }
                    DispatchQueue.global().asyncAfter(deadline: .now() + 120, execute: timeout)
                    defer { timeout.cancel() }
                    do {
                        let frames = try read(4).withUnsafeBytes { $0.loadUnaligned(as: UInt32.self) }
                        guard frames > 0, Double(frames) < Self.sampleRate * 300 else { throw SpeechFailure.noAudio }
                        continuation.resume(returning: try read(Int(frames) * 4))
                    } catch {
                        continuation.resume(throwing: SpeechFailure.noAudio)
                    }
                }
            }
        } onCancel: { [self] in terminate() }
        try Task.checkCancellation()
        let frames = AVAudioFrameCount(bytes.count / 4)
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Self.sampleRate, channels: 1),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames),
              let samples = buffer.floatChannelData?[0] else { throw SpeechFailure.noAudio }
        buffer.frameLength = frames
        _ = bytes.copyBytes(to: UnsafeMutableBufferPointer(start: samples, count: Int(frames)))
        return buffer
    }

    private func terminate() {
        if process.isRunning { process.terminate() }
    }

    private func read(_ count: Int) throws -> Data {
        var data = Data()
        data.reserveCapacity(count)
        while data.count < count {
            guard let chunk = try output.fileHandleForReading.read(upToCount: count - data.count), !chunk.isEmpty
            else { throw SpeechFailure.noAudio }
            data.append(chunk)
        }
        return data
    }

    static func chunks(_ text: String) -> [String] {
        var result = [String]()
        var rest = text[...]
        while !rest.isEmpty {
            let prefix = rest.prefix(400)
            let end = prefix.endIndex == rest.endIndex ? rest.endIndex :
                (prefix.lastIndex(where: \.isWhitespace) ?? prefix.endIndex)
            let part = rest[..<end].trimmingCharacters(in: .whitespacesAndNewlines)
            if !part.isEmpty { result.append(part) }
            rest = rest[end...].drop(while: \.isWhitespace)
        }
        return result
    }
}
#endif
