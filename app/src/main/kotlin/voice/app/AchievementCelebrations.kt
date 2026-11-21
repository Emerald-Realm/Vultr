package voice.app

import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import voice.core.data.ReaderProfile
import voice.core.data.listening.ListeningStats
import voice.core.data.listening.unannouncedBadges
import voice.core.ui.AchievementUnlockedSheet

@Composable
internal fun AchievementCelebrations(model: DefaultShellModel) {
    val profile by model.readerProfile.data.collectAsState(initial = null)
    val stats by model.listeningStats.stats.collectAsState(initial = null)
    val currentProfile = profile ?: return
    val currentStats = stats ?: return
    val unseen = currentProfile.unannouncedBadges(currentStats.lifetimeListenedMs)
    val scope = rememberCoroutineScope()
    if (unseen.isNotEmpty()) {
        AchievementUnlockedSheet(
            badges = unseen,
            onDismiss = {
                scope.launch {
                    model.readerProfile.updateData { it.copy(celebratedBadgeIds = it.celebratedBadgeIds + unseen.map { badge -> badge.name }) }
                }
            },
            onDisplayBadge = { badge ->
                scope.launch {
                    model.readerProfile.updateData {
                        it.copy(selectedBadgeId = badge.name, celebratedBadgeIds = it.celebratedBadgeIds + unseen.map { earned -> earned.name })
                    }
                }
            },
        )
    }
}
