#if os(macOS)
import CryptoKit
import Foundation
import Observation

struct LocalVoice: Identifiable, Sendable {
    let id, speaker, name, accent, gender: String
    var detail: String { "\(accent) · \(gender.capitalized)" }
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

/// Files that Raven downloads, checks and removes together.
struct VoicePackage: Identifiable, Sendable {
    typealias Fetch = @Sendable (VoiceFile, @escaping @Sendable (Int64) -> Void) async throws -> URL

    let id: String
    let files: [VoiceFile]
    let voices: [LocalVoice]
    var bytes: Int64 { files.reduce(0) { $0 + $1.bytes } }
    var size: String { ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file) }

    func installed(in root: URL) -> Bool {
        files.allSatisfy { file in
            let url = root.appending(path: id).appending(path: file.path)
            return (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) == Int(file.bytes)
        }
    }

    func install(
        in root: URL, fetch: Fetch = { try await VoicePackage.download($0, progress: $1) },
        progress: @escaping @Sendable (Double) -> Void = { _ in }
    ) async throws {
        let fm = FileManager.default
        let destination = root.appending(path: id)
        let staging = root.appending(path: ".\(UUID().uuidString)")
        defer { try? fm.removeItem(at: staging) }
        var done: Int64 = 0
        for file in files {
            try Task.checkCancellation()
            let target = staging.appending(path: file.path)
            try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            let before = done
            let temp = try await fetch(file) { progress(Double(before + $0) / Double(bytes)) }
            defer { try? fm.removeItem(at: temp) }
            try file.verify(temp)
            try fm.moveItem(at: temp, to: target)
            done += file.bytes
        }
        try Task.checkCancellation()
        if fm.fileExists(atPath: destination.path) {
            _ = try fm.replaceItemAt(destination, withItemAt: staging)
        } else {
            try fm.moveItem(at: staging, to: destination)
        }
    }

    private static func download(_ file: VoiceFile, progress: @escaping @Sendable (Int64) -> Void) async throws -> URL {
        guard let url = URL(string: file.url), url.scheme == "https" else { throw VoiceError.invalid }
        let (temp, response) = try await URLSession.shared.download(from: url, delegate: DownloadProgress(report: progress))
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            try? FileManager.default.removeItem(at: temp)
            throw VoiceError.download
        }
        return temp
    }
}

private final class DownloadProgress: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    private let report: @Sendable (Int64) -> Void
    private var observation: NSKeyValueObservation?
    init(report: @escaping @Sendable (Int64) -> Void) { self.report = report }

    func urlSession(_ session: URLSession, didCreateTask task: URLSessionTask) {
        observation = task.observe(\.countOfBytesReceived) { [report] task, _ in report(task.countOfBytesReceived) }
    }
}

enum VoiceError: LocalizedError {
    case invalid, download, missing, unavailable
    var errorDescription: String? {
        switch self {
        case .invalid: "The download is damaged. Download the voices again."
        case .download: "The download stopped. Check your connection and try again."
        case .missing: "Download the voices in Settings → Voices first."
        case .unavailable: "The voices need a Mac with Apple silicon."
        }
    }
}

struct VoiceRuntime: Sendable {
    var root = URL.applicationSupportDirectory.appending(path: "Raven/Models")
    var bundle = Bundle.main.bundleURL
    var executable: URL { bundle.appending(path: "Contents/Helpers/RavenVoice") }
    var available: Bool {
        SharedCore.voicePackage != nil && FileManager.default.isExecutableFile(atPath: executable.path)
    }

    func sample(of voice: LocalVoice) -> URL {
        bundle.appending(path: "Contents/Resources/VoiceSamples/\(voice.speaker).m4a")
    }
}

@MainActor @Observable
final class VoiceStore {
    private(set) var installed = false
    private(set) var job: Task<Void, Never>?
    private(set) var progress = 0.0
    private(set) var error: String?
    let runtime: VoiceRuntime

    init(runtime: VoiceRuntime = VoiceRuntime()) {
        self.runtime = runtime
        guard let package = SharedCore.voicePackage else { return }
        installed = package.installed(in: runtime.root)
        removeOldVoices(except: package)
    }

    var ready: Bool { runtime.available && installed }

    func install() {
        guard job == nil, let package = SharedCore.voicePackage else { return }
        error = nil
        progress = 0
        job = Task {
            defer { job = nil }
            do {
                try await package.install(in: runtime.root, progress: { done in
                    Task { @MainActor in self.progress = max(self.progress, done) }
                })
                installed = true
            } catch {
                guard !Task.isCancelled else { return }
                self.error = (error as? VoiceError ?? .download).localizedDescription
            }
        }
    }

    func remove() {
        guard let package = SharedCore.voicePackage else { return }
        try? FileManager.default.removeItem(at: runtime.root.appending(path: package.id))
        installed = package.installed(in: runtime.root)
    }

    /// Earlier versions offered more downloads. Nothing in Raven reads them now.
    private func removeOldVoices(except package: VoicePackage) {
        let fm = FileManager.default
        let folders = (try? fm.contentsOfDirectory(at: runtime.root, includingPropertiesForKeys: nil, options: .skipsHiddenFiles)) ?? []
        for folder in folders where folder.lastPathComponent != package.id { try? fm.removeItem(at: folder) }
    }
}
#endif
