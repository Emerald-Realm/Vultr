package voice.shared

import voice.core.common.formatTime
import voice.core.data.ReaderProfile
import voice.core.data.isAudioFileName
import voice.core.data.listening.ListeningAchievement
import voice.core.data.listening.ListeningProgress
import voice.core.data.listening.displayBadge
import voice.core.data.supportedAudioFormats

/**
 * The Swift-facing entry point to Raven's shared logic. It only exposes plain Kotlin types
 * so SwiftUI code never depends on Room, DataStore or coroutine internals.
 */
object RavenCore {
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
