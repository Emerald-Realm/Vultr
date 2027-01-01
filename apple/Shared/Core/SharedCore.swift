import Foundation
import UniformTypeIdentifiers

#if canImport(RavenShared)
import RavenShared
#endif

/// The one place Swift calls into Raven's shared Kotlin logic (the `RavenShared` framework,
/// built from the `:shared` Gradle module). Views use this type, never Kotlin types directly.
enum SharedCore {
    static func isAudioFile(_ url: URL) -> Bool {
        #if canImport(RavenShared)
        RavenCore.shared.isAudioFile(name: url.lastPathComponent)
        #else
        PreviewCore.isAudioFile(url)
        #endif
    }

    static func formatPlaybackTime(positionMs: Int64, durationMs: Int64) -> String {
        #if canImport(RavenShared)
        RavenCore.shared.formatPlaybackTime(positionMs: positionMs, durationMs: durationMs)
        #else
        PreviewCore.formatPlaybackTime(positionMs: positionMs)
        #endif
    }

    static func listeningProgress(listenedMs: Int64, selectedBadgeId: String?) -> ListeningSummary {
        #if canImport(RavenShared)
        let s = RavenCore.shared.listeningProgress(listenedMs: listenedMs, selectedBadgeId: selectedBadgeId)
        let badge = { (b: RavenShared.Badge) in
            ListeningSummary.Badge(id: b.id, index: Int(b.index), title: b.title, hours: Int(b.hours), earned: b.earned)
        }
        return ListeningSummary(
            level: Int(s.level),
            isMaxLevel: s.isMaxLevel,
            nextMilestoneHours: Int(s.nextMilestoneHours),
            milestoneFraction: Double(s.milestoneFraction),
            displayBadge: badge(s.displayBadge),
            badges: s.badges.map(badge)
        )
        #else
        PreviewCore.listeningProgress(listenedMs: listenedMs, selectedBadgeId: selectedBadgeId)
        #endif
    }

    static var isUsingKotlin: Bool {
        #if canImport(RavenShared)
        true
        #else
        false
        #endif
    }
}

/// Listening level and badges, computed by the shared Kotlin rules in `ListeningAchievement.kt`.
struct ListeningSummary {
    struct Badge: Identifiable, Hashable {
        let id: String
        let index: Int
        let title: String
        let hours: Int
        let earned: Bool
    }

    let level: Int
    let isMaxLevel: Bool
    let nextMilestoneHours: Int
    let milestoneFraction: Double
    let displayBadge: Badge
    let badges: [Badge]
}

#if !canImport(RavenShared)
/// Stand-in used only by the Command Line Tools build (`swift build`), because Kotlin/Native
/// needs Xcode to link the framework. Xcode builds always use the shared Kotlin rules instead.
private enum PreviewCore {
    static func isAudioFile(_ url: URL) -> Bool {
        if ["mp4", "3gp"].contains(url.pathExtension.lowercased()) { return true }
        return UTType(filenameExtension: url.pathExtension)?.conforms(to: .audio) ?? false
    }

    static func formatPlaybackTime(positionMs: Int64) -> String {
        Duration.milliseconds(positionMs).formatted(.time(pattern: positionMs >= 3_600_000 ? .hourMinuteSecond : .minuteSecond))
    }

    // Mirrors ListeningAchievement.kt for the preview build only. Xcode builds use Kotlin.
    private static let milestones: [(String, Int, String)] = [
        ("FIRST_LISTEN", 1, "First Listen"), ("GETTING_STARTED", 3, "Getting Started"),
        ("FINDING_RHYTHM", 5, "Finding Rhythm"), ("CURIOUS_MIND", 10, "Curious Mind"),
        ("WANDERER", 20, "Wanderer"), ("PATHFINDER", 35, "Pathfinder"), ("REGULAR", 50, "Regular"),
        ("DEVOTED", 75, "Devoted"), ("AVID_LISTENER", 100, "Avid Listener"), ("SEASONED", 150, "Seasoned"),
        ("CONNOISSEUR", 250, "Connoisseur"), ("VIRTUOSO", 400, "Virtuoso"), ("LUMINARY", 500, "Luminary"),
        ("MASTERMIND", 750, "Mastermind"), ("IMMORTAL", 1000, "Immortal"),
    ]

    static func listeningProgress(listenedMs: Int64, selectedBadgeId: String?) -> ListeningSummary {
        let hourMs: Int64 = 3_600_000
        let level = Int(min(max(listenedMs, 0) / hourMs, 1000))
        let badges = milestones.enumerated().map { index, m in
            ListeningSummary.Badge(id: m.0, index: index, title: m.2, hours: m.1, earned: listenedMs >= Int64(m.1) * hourMs)
        }
        let next = milestones.first { $0.1 > level }?.1 ?? 1000
        let display = badges.first { $0.id == selectedBadgeId && $0.earned } ?? badges.last { $0.earned } ?? badges[0]
        return ListeningSummary(
            level: level,
            isMaxLevel: level == 1000,
            nextMilestoneHours: next,
            milestoneFraction: min(Double(max(listenedMs, 0)) / Double(Int64(next) * hourMs), 1),
            displayBadge: display,
            badges: badges
        )
    }
}
#endif

#if os(macOS)
extension SharedCore {
    static func chapters(spine: [String], files: [String: String], tocPaths: [String], css: String = "") throws -> [Chapter] {
        #if canImport(RavenShared)
        let sheet = BookCSS(css)
        return try RavenCore.shared.epubChapters(spine: spine, files: files, tocPaths: tocPaths).map {
            try Task.checkCancellation()
            let own = DocumentReader.styleSheets(in: $0.html)
            return Chapter(title: $0.title, styled: try DocumentReader.body($0.html, css: own.isEmpty ? sheet : BookCSS(css + "\n" + own)))
        }
        #else
        throw DocumentError.missingCore
        #endif
    }

    static func sentences(_ text: String) -> [String] {
        #if canImport(RavenShared)
        RavenCore.shared.sentences(text: text)
        #else
        [text]
        #endif
    }
}
#endif

#if os(macOS)
extension SharedCore {
    /// The one download behind every voice. Nil without the shared library.
    static let voicePackage: VoicePackage? = {
        #if canImport(RavenShared)
        let model = RavenCore.shared.voiceModel
        return VoicePackage(
            id: model.id,
            files: model.files.map { VoiceFile(path: $0.path, url: $0.url, bytes: $0.sizeBytes, digest: $0.sha256) },
            voices: RavenCore.shared.voiceProfiles.map {
                LocalVoice(id: $0.key, speaker: $0.voiceId, name: $0.name, accent: $0.accent, gender: $0.gender)
            })
        #else
        return nil
        #endif
    }()

    static var voices: [LocalVoice] { voicePackage?.voices ?? [] }

    static func voice(_ id: String) -> LocalVoice? { voices.first { $0.id == id } }
}
#endif
