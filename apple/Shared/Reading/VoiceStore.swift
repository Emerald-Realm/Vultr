#if os(macOS)
import CryptoKit
import Foundation
import Observation

struct LocalVoice: Identifiable, Sendable {
    let id, speaker, name, accent, gender: String
}

struct VoiceFile: Sendable {
    let path, url: String
    let bytes: Int64
    let digest: String?

    func verify(_ location: URL) throws {
        let data = try Data(contentsOf: location, options: .mappedIfSafe)
        guard data.count == bytes,
              SHA256.hash(data: data).map({ String(format: "%02x", $0) }).joined() == digest
        else { throw VoiceError.invalid }
    }
}

struct VoicePackage: Identifiable, Sendable {
    let id, name, licence: String
    let files: [VoiceFile]
    let voices: [LocalVoice]
    var size: String {
        ByteCountFormatter.string(fromByteCount: files.reduce(0) { $0 + $1.bytes }, countStyle: .file)
    }
    var onnx: String? { files.first { $0.path.hasSuffix(".onnx") }?.path }

    static func containing(_ key: String) -> VoicePackage? {
        SharedCore.voicePackages.first { $0.voices.contains { $0.id == key } }
    }

    func installed(in root: URL) -> Bool {
        files.allSatisfy { file in
            let url = root.appending(path: id).appending(path: file.path)
            return (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) == Int(file.bytes)
        }
    }

    func install(in root: URL, fetch: @Sendable (VoiceFile) async throws -> URL = { try await VoicePackage.download($0) }) async throws {
        let fm = FileManager.default
        let destination = root.appending(path: id)
        let staging = root.appending(path: ".\(UUID().uuidString)")
        defer { try? fm.removeItem(at: staging) }
        for file in files {
            try Task.checkCancellation()
            let target = staging.appending(path: file.path)
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            let temp = try await fetch(file)
            defer { try? fm.removeItem(at: temp) }
            try file.verify(temp)
            try fm.moveItem(at: temp, to: target)
        }
        try Task.checkCancellation()
        if fm.fileExists(atPath: destination.path) {
            _ = try fm.replaceItemAt(destination, withItemAt: staging)
        } else {
            try fm.moveItem(at: staging, to: destination)
        }
    }

    private static func download(_ file: VoiceFile) async throws -> URL {
        guard let url = URL(string: file.url), url.scheme == "https" else { throw VoiceError.invalid }
        let (temp, response) = try await URLSession.shared.download(from: url)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            try? FileManager.default.removeItem(at: temp)
            throw VoiceError.download
        }
        return temp
    }
}

enum VoiceError: LocalizedError {
    case invalid, download, missing, unavailable
    var errorDescription: String? {
        switch self {
        case .invalid: "The model failed verification. Download it again."
        case .download: "The voice download failed. Check your connection and try again."
        case .missing: "Download the voice in Settings → Voices before making audio."
        case .unavailable: "This build only includes Mac voices. Raven voices require the Apple silicon voice helper."
        }
    }
}

struct VoiceRuntime: Sendable {
    var root = URL.applicationSupportDirectory.appending(path: "Raven/Models")
    var bundle = Bundle.main.bundleURL
    var executable: URL { bundle.appending(path: "Contents/Helpers/RavenVoice") }
    var phonemes: URL { bundle.appending(path: "Contents/Resources/espeak-ng-data") }
    var available: Bool {
        !SharedCore.voicePackages.isEmpty && FileManager.default.isExecutableFile(atPath: executable.path)
    }
}

@MainActor @Observable
final class VoiceStore {
    private(set) var installed = Set<String>()
    private(set) var jobs = [String: Task<Void, Never>]()
    private(set) var errors = [String: String]()
    let runtime = VoiceRuntime()

    init() {
        installed = Set(SharedCore.voicePackages.filter { $0.installed(in: runtime.root) }.map(\.id))
    }

    func install(_ package: VoicePackage) {
        guard jobs[package.id] == nil else { return }
        errors[package.id] = nil
        jobs[package.id] = Task {
            defer { jobs[package.id] = nil }
            do {
                try await package.install(in: runtime.root)
                installed.insert(package.id)
            } catch {
                guard !Task.isCancelled else { return }
                errors[package.id] = (error as? VoiceError ?? .download).localizedDescription
            }
        }
    }
}
#endif
