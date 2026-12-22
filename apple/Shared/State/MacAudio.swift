#if os(macOS)
import AVFoundation
import Accelerate

/// All positions are in source seconds, including when the time pitch unit changes speed.
@MainActor
final class MacAudio {
    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private let pitch = AVAudioUnitTimePitch()
    private let equalizer = AVAudioUnitEQ(numberOfBands: 1)
    private let file: AVAudioFile
    private var offset: AVAudioFramePosition = 0
    private var generation = 0
    private var sampleRate: Double { file.processingFormat.sampleRate }
    var duration: Double { Double(file.length) / sampleRate }
    var finished: (() -> Void)?
    var speed = 1.0 { didSet { pitch.rate = Float(speed) } }
    var boost = 0.0 { didSet { equalizer.globalGain = Float(boost) } }

    init(contentsOf url: URL) throws {
        file = try AVAudioFile(forReading: url)
        guard file.length > 0 else { throw CocoaError(.fileReadCorruptFile) }
        engine.attach(node)
        engine.attach(pitch)
        engine.attach(equalizer)
        let format = file.processingFormat
        engine.connect(node, to: pitch, format: format)
        engine.connect(pitch, to: equalizer, format: format)
        engine.connect(equalizer, to: engine.mainMixerNode, format: format)
        engine.prepare()
        try engine.start()
    }

    var currentTime: Double {
        get {
            let clock = node.lastRenderTime.flatMap { node.playerTime(forNodeTime: $0) }
            return min(duration, Double(offset + max(0, clock?.sampleTime ?? 0)) / sampleRate)
        }
        set {
            let resume = node.isPlaying
            generation += 1
            node.stop()
            offset = min(file.length - 1, max(0, AVAudioFramePosition(newValue * sampleRate)))
            schedule(from: offset)
            if resume { node.play() }
        }
    }

    private func schedule(from frame: AVAudioFramePosition) {
        let token = generation
        let count = AVAudioFrameCount(clamping: file.length - frame)
        let end = frame + AVAudioFramePosition(count)
        node.scheduleSegment(file, startingFrame: frame, frameCount: count, at: nil,
                             completionCallbackType: .dataPlayedBack) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.generation == token else { return }
                if end < self.file.length { self.schedule(from: end) }
                else { self.finished?() }
            }
        }
    }

    func play() -> Bool {
        if !engine.isRunning { do { try engine.start() } catch { return false } }
        node.play()
        return true
    }

    func pause() { node.pause() }

    func stop() {
        generation += 1
        node.stop()
        engine.stop()
    }
}

/// Look ahead in bounded windows so long books do not need a full decode before playback.
enum SilenceScanner {
    static func ranges(in url: URL, from start: Double, length: Double = 60) throws -> [Range<Double>] {
        let file = try AVAudioFile(forReading: url)
        let rate = file.processingFormat.sampleRate
        let frames = AVAudioFrameCount(rate * 0.025)
        guard let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: frames),
              let data = buffer.floatChannelData else { return [] }
        let end = min(file.length, AVAudioFramePosition((start + length) * rate))
        file.framePosition = min(end, AVAudioFramePosition(start * rate))
        var ranges = [Range<Double>]()
        var quiet: Double?
        func finish(_ position: Double) {
            if let quiet, position - quiet >= 0.75 { ranges.append((quiet + 0.18)..<(position - 0.16)) }
            quiet = nil
        }
        while file.framePosition < end {
            try Task.checkCancellation()
            let time = Double(file.framePosition) / rate
            try file.read(into: buffer, frameCount: frames)
            if buffer.frameLength == 0 { break }
            var peak: Float = 0
            for channel in 0..<Int(buffer.format.channelCount) {
                var value: Float = 0
                vDSP_maxmgv(data[channel], 1, &value, vDSP_Length(buffer.frameLength))
                peak = max(value, peak)
            }
            if peak < 0.003 { quiet = quiet ?? time } else { finish(time) }
        }
        finish(Double(file.framePosition) / rate)
        return ranges
    }
}
#endif
