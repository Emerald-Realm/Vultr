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
        let package = VoicePackage(id: "test", name: "", licence: "", files: [file], voices: [])
        do {
            try await package.install(in: root) { _ in
                let url = root.appending(path: "download")
                try Data([2]).write(to: url)
                return url
            }
            XCTFail("An incorrect digest should fail verification")
        } catch VoiceError.invalid {}
        XCTAssertEqual(try Data(contentsOf: destination), Data([1]))
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: root.path), ["test"])
    }

    @MainActor func testPackagedVoicesProduceAudioAndCues() async throws {
        guard let path = ProcessInfo.processInfo.environment["RAVEN_VOICE_TEST_APP"] else {
            throw XCTSkip("Set RAVEN_VOICE_TEST_APP to the packaged application and install the model files")
        }
        let runtime = VoiceRuntime(bundle: URL(filePath: path))
        XCTAssertTrue(runtime.available)
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let packages = SharedCore.voicePackages
        XCTAssertEqual(packages.count, 4)
        XCTAssertEqual(Set(packages.flatMap(\.voices).map(\.id)).count, 18)
        let writer = SpeechWriter(runtime: runtime)
        for package in packages {
            XCTAssertTrue(package.installed(in: runtime.root))
            for file in package.files {
                try file.verify(runtime.root.appending(path: package.id).appending(path: file.path))
            }
            for voice in package.voices {
                let destination = folder.appending(path: UUID().uuidString + ".m4a")
                let chapter = Chapter(title: "Test", text: "Welcome to Raven. Here is a sample.")
                try await writer.render(chapter, voice: voice.id, rate: 0.5, to: destination) { _ in }
                let file = try AVAudioFile(forReading: destination)
                XCTAssertEqual(file.fileFormat.sampleRate, package.onnx == nil ? 24000 : 22050)
                XCTAssertGreaterThan(file.length, 5000)
                let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)))
                try file.read(into: buffer)
                let samples = UnsafeBufferPointer(start: buffer.floatChannelData![0], count: Int(buffer.frameLength))
                XCTAssertTrue(samples.contains { abs($0) > 0.01 })
                let data = try Data(contentsOf: destination.appendingPathExtension("json"))
                let cues = try JSONDecoder().decode([SpokenLine].self, from: data)
                XCTAssertEqual(cues.count, 2)
                XCTAssertGreaterThan(cues.last?.start ?? 0, 0)
            }
        }
    }
}
#endif
