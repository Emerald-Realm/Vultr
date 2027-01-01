#if os(macOS)
import AVFoundation
import XCTest
@testable import Raven

final class VoiceTests: XCTestCase {
    func testLongPassagesSplitWithoutLosingWords() {
        let words = String(repeating: "Synthetic sample ", count: 160) + String(repeating: "a", count: 1000)
        let chunks = VoiceSession.chunks(words)
        XCTAssertTrue(chunks.allSatisfy { $0.count <= 400 && !$0.isEmpty })
        XCTAssertEqual(chunks.joined().filter { !$0.isWhitespace }, words.filter { !$0.isWhitespace })
    }

    func testInvalidDownloadDoesNotReplaceInstalledFiles() async throws {
        let fm = FileManager.default
        let root = fm.temporaryDirectory.appending(path: UUID().uuidString)
        let destination = root.appending(path: "test/model")
        try fm.createDirectory(at: root.appending(path: "test"), withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: root) }
        try Data([1]).write(to: destination)
        let file = VoiceFile(path: "model", url: "", bytes: 1, digest: "incorrect")
        let package = VoicePackage(id: "test", files: [file], voices: [])
        do {
            try await package.install(in: root, fetch: { _, _ in
                let url = root.appending(path: "download")
                try Data([2]).write(to: url)
                return url
            })
            XCTFail("An incorrect digest should fail verification")
        } catch VoiceError.invalid {}
        XCTAssertEqual(try Data(contentsOf: destination), Data([1]))
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: root.path), ["test"])
    }

    func testTenVoicesAndTheirFilters() throws {
        try XCTSkipUnless(SharedCore.isUsingKotlin, "Build RavenShared to read the voices")
        let voices = SharedCore.voices
        XCTAssertEqual(voices.count, 10)
        XCTAssertEqual(voices.filter(VoiceFilter().matches).count, 10)
        XCTAssertEqual(voices.filter(VoiceFilter(gender: "female").matches).count, 5)
        XCTAssertEqual(voices.filter(VoiceFilter(gender: "male").matches).count, 5)
        XCTAssertFalse(voices.filter(VoiceFilter(accent: "American").matches).isEmpty)
        XCTAssertFalse(voices.filter(VoiceFilter(accent: "British").matches).isEmpty)
        XCTAssertNil(SharedCore.voice("com.apple.voice.compact.en-US.Samantha"))
    }

    @MainActor func testOldVoiceDownloadsAreRemoved() throws {
        let package = try XCTUnwrap(SharedCore.voicePackage)
        let fm = FileManager.default
        let root = fm.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? fm.removeItem(at: root) }
        for name in [package.id, "an-older-voice"] {
            try fm.createDirectory(at: root.appending(path: name), withIntermediateDirectories: true)
        }
        XCTAssertFalse(VoiceStore(runtime: VoiceRuntime(root: root)).installed)
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: root.path), [package.id])
    }

    @MainActor func testPackagedVoicesProduceAudioAndCues() async throws {
        guard let path = ProcessInfo.processInfo.environment["RAVEN_VOICE_TEST_APP"] else {
            throw XCTSkip("Set RAVEN_VOICE_TEST_APP to the packaged application and install the model files")
        }
        let runtime = VoiceRuntime(bundle: URL(filePath: path))
        XCTAssertTrue(runtime.available)
        let package = try XCTUnwrap(SharedCore.voicePackage)
        for file in package.files {
            try file.verify(runtime.root.appending(path: package.id).appending(path: file.path))
        }
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let writer = SpeechWriter(runtime: runtime)
        for (index, voice) in SharedCore.voices.enumerated() {
            XCTAssertNoThrow(try AVAudioPlayer(contentsOf: runtime.sample(of: voice)))
            let count = index == 0 ? 120 : 2
            let text = (1...count).map { "Here is sentence number \($0)." }.joined(separator: " ")
            let destination = folder.appending(path: UUID().uuidString + ".m4a")
            try await writer.render(Chapter(title: "Test", text: text), voice: voice, to: destination) { _ in }
            let file = try AVAudioFile(forReading: destination)
            XCTAssertEqual(file.fileFormat.sampleRate, VoiceSession.sampleRate)
            let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)))
            try file.read(into: buffer)
            let samples = UnsafeBufferPointer(start: buffer.floatChannelData![0], count: Int(buffer.frameLength))
            XCTAssertTrue(samples.contains { abs($0) > 0.01 })
            let data = try Data(contentsOf: destination.appendingPathExtension("json"))
            let cues = try JSONDecoder().decode([SpokenLine].self, from: data)
            XCTAssertEqual(cues.map(\.sentence), Array(0..<count))
            XCTAssertEqual(cues.map(\.start), cues.map(\.start).sorted())
            XCTAssertLessThan(cues.last?.start ?? .infinity, Double(file.length) / VoiceSession.sampleRate)
        }
    }
}
#endif
