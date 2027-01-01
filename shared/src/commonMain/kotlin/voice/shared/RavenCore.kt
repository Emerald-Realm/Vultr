package voice.shared

import voice.core.common.formatTime
import voice.core.data.ReaderProfile
import voice.core.data.ebook.EpubChapters
import voice.core.data.ebook.ReadingSentences
import voice.core.data.isAudioFileName
import voice.core.data.listening.ListeningAchievement
import voice.core.data.listening.ListeningProgress
import voice.core.data.listening.displayBadge
import voice.core.data.supportedAudioFormats
import voice.features.ebook.voices.VoiceCatalog
import voice.features.ebook.voices.VoiceModel

/**
 * The Swift-facing entry point to Raven's shared logic. It only exposes plain Kotlin types
 * so SwiftUI code never depends on Room, DataStore or coroutine internals.
 */
object RavenCore {
    val voiceModel get() = VoiceModel
    val voiceProfiles get() = VoiceCatalog.voices

    fun sentences(text: String): List<String> = ReadingSentences.split(text)

    fun epubChapters(
        spine: List<String>,
        files: Map<String, String>,
        tocPaths: List<String>,
    ): List<ReaderChapter> {
        val joined = mutableMapOf<String, String>()
        val targets = spine.toSet()
        val toc = tocPaths.firstNotNullOfOrNull { path ->
            EpubChapters.tocEntries(files[path].orEmpty(), path).takeIf { entries -> entries.any { it.path in targets } }
        }.orEmpty()
        val chapters = EpubChapters.build(
            spine,
            toc,
            { files[it].orEmpty() },
            { path, html -> joined[path] = html },
        )
        return chapters.map { ReaderChapter(it.title, joined[it.file] ?: files[it.file].orEmpty()) }
    }

    val audioFileExtensions: List<String> = supportedAudioFormats.sorted()

    fun isAudioFile(name: String): Boolean = isAudioFileName(name)

    fun formatPlaybackTime(
        positionMs: Long,
        durationMs: Long,
    ): String = formatTime(positionMs, durationMs)

    fun listeningProgress(
        listenedMs: Long,
        selectedBadgeId: String?,
    ): ListeningSnapshot {
        val progress = ListeningProgress(listenedMs)
        val display = ReaderProfile(selectedBadgeId = selectedBadgeId).displayBadge(listenedMs)
        return ListeningSnapshot(
            level = progress.level,
            isMaxLevel = progress.isMaxLevel,
            nextMilestoneHours = progress.nextMilestoneHours,
            milestoneFraction = progress.milestoneFraction,
            displayBadge = display.toBadge(listenedMs),
            badges = ListeningAchievement.entries.map { it.toBadge(listenedMs) },
        )
    }

    private fun ListeningAchievement.toBadge(listenedMs: Long): Badge =
        Badge(
            id = name,
            index = ordinal,
            title = title,
            hours = hours,
            earned = isEarned(listenedMs),
        )
}

data class ListeningSnapshot(
    val level: Int,
    val isMaxLevel: Boolean,
    val nextMilestoneHours: Int,
    val milestoneFraction: Float,
    val displayBadge: Badge,
    val badges: List<Badge>,
)

data class Badge(
    val id: String,
    val index: Int,
    val title: String,
    val hours: Int,
    val earned: Boolean,
)

data class ReaderChapter(val title: String, val html: String)
