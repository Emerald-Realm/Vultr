#if os(macOS)
import AVFoundation
import Darwin

/// One model load per conversion. Only the serial queue touches the pipes.
/// Closing stdin also lets the helper exit when Raven quits.
final class VoiceSession: @unchecked Sendable {
    let id: String
    let rate: Float
    private let process = Process()
    private let queue = DispatchQueue(label: "Raven.voice", qos: .userInitiated)
    private let input = Pipe()
    private let output = Pipe()

    init(voice: LocalVoice, package: VoicePackage, rate: Float, runtime: VoiceRuntime) throws {
        guard runtime.available else { throw VoiceError.unavailable }
        guard package.installed(in: runtime.root) else { throw VoiceError.missing }
        self.id = voice.id
        self.rate = rate
        let directory = runtime.root.appending(path: package.id)
        let model = package.onnx.map { directory.appending(path: $0).path } ?? ""
        process.executableURL = runtime.executable
        process.arguments = [directory.path, model, voice.speaker, runtime.phonemes.path, String(rate * 2)]
        process.standardInput = input
        process.standardOutput = output
        process.standardError = FileHandle.nullDevice
        _ = fcntl(input.fileHandleForWriting.fileDescriptor, F_SETNOSIGPIPE, 1)
        try process.run()
    }

    deinit { try? input.fileHandleForWriting.close() }

    func speak(_ text: String) async throws -> AVAudioPCMBuffer {
        let (rate, bytes) = try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<(UInt32, Data), Error>) in
                queue.async { [self] in
                    let timeout = DispatchWorkItem { [weak self] in self?.terminate() }
                    DispatchQueue.global().asyncAfter(deadline: .now() + 120, execute: timeout)
                    defer { timeout.cancel() }
                    do {
                        let data = Data(text.utf8)
                        guard data.count <= 16384 else { throw SpeechFailure.noAudio }
                        var count = UInt32(data.count).littleEndian
                        try input.fileHandleForWriting.write(contentsOf: withUnsafeBytes(of: &count) { Data($0) } + data)
                        let header = try read(8)
                        let (rate, frames) = header.withUnsafeBytes {
                            ($0.loadUnaligned(as: UInt32.self), $0.loadUnaligned(fromByteOffset: 4, as: UInt32.self))
                        }
                        guard [22050, 24000].contains(rate), frames > 0, frames < rate * 300 else { throw SpeechFailure.noAudio }
                        continuation.resume(returning: (rate, try read(Int(frames) * 4)))
                    } catch {
                        continuation.resume(throwing: SpeechFailure.noAudio)
                    }
                }
            }
        } onCancel: { [self] in terminate() }
        try Task.checkCancellation()
        let frames = AVAudioFrameCount(bytes.count / 4)
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(rate), channels: 1),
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
