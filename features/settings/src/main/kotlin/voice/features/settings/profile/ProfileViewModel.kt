package voice.features.settings.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.data.ReaderProfile
import voice.core.data.isFinished
import voice.core.data.listening.*
import kotlinx.coroutines.flow.first
import voice.core.data.listening.ListeningStats
import voice.core.data.repo.ListeningStatsRepo
import voice.core.data.store.ReaderProfileStore
import voice.navigation.Navigator

@Inject
class ProfileViewModel(
    @ReaderProfileStore private val profileStore: DataStore<ReaderProfile>,
    private val listeningStatsRepo: ListeningStatsRepo,
    private val bookRepo: voice.core.data.repo.BookRepository,
    @voice.core.data.store.InterfacePreferencesStore private val interfaceStore: DataStore<voice.core.data.InterfacePreferences>,
    private val navigator: Navigator,
    dispatcherProvider: DispatcherProvider,
) {
    private val mainScope = MainScope(dispatcherProvider)
    private val state =
        combine(profileStore.data, listeningStatsRepo.stats, interfaceStore.data, bookRepo.flow()) { profile, stats, prefs, books ->
            val finished = books.filter { it.isFinished }.map { it.id.value }.toSet()
            profile.toViewState(stats, finished).copy(interfaceMode = prefs.mode)
        }

    @Composable
    fun viewState(): ProfileViewState {
        val value by remember { state }.collectAsState(ProfileViewState())
        return value
    }

    fun close() = navigator.goBack()

    fun openProfile() = navigator.goTo(voice.navigation.Destination.Profile)

    fun updateName(name: String) {
        val cleaned = name.trim().take(40)
        if (cleaned.isEmpty()) return
        mainScope.launch {
            profileStore.updateData { it.copy(name = cleaned) }
        }
    }

    fun selectBadge(badge: ListeningAchievement) {
        mainScope.launch {
            if (badge.isEarned(listeningStatsRepo.stats.first().lifetimeListenedMs)) {
                profileStore.updateData { it.copy(selectedBadgeId = badge.name) }
            }
        }
    }

}

data class ProfileViewState(
    val interfaceMode: voice.core.data.InterfaceMode = voice.core.data.InterfaceMode.MINIMAL,
    val dailyListenedMs: Map<String, Long> = emptyMap(),
    val name: String = ReaderProfile.DEFAULT_NAME,
    val imageUri: String? = null,
    val completedBooks: Int = 0,
    val level: Int = 0,
    val nextLevel: Int = 1,
    val barFraction: Float = 0f,
    val listenedHours: Long = 0,
    val lifetimeListenedMs: Long = 0L,
    val badge: ListeningAchievement = ListeningAchievement.FIRST_LISTEN,
    val isMaxLevel: Boolean = false,
)

/** Books Read is every book in the Completed tab plus books earned by listening, so resets or deletions never lower it. */
internal fun ReaderProfile.toViewState(
    stats: ListeningStats,
    finishedBookIds: Set<String> = emptySet(),
): ProfileViewState {
    val progress = ListeningProgress(stats.lifetimeListenedMs)
    return ProfileViewState(
        dailyListenedMs = stats.dailyListenedMs,
        name = name,
        completedBooks = (stats.awardedBookIds + finishedBookIds).size,
        level = progress.level,
        nextLevel = progress.nextMilestoneHours,
        barFraction = progress.milestoneFraction,
        listenedHours = stats.lifetimeListenedMs.coerceAtLeast(0L) / LISTENING_HOUR_MS,
        lifetimeListenedMs = stats.lifetimeListenedMs,
        badge = displayBadge(stats.lifetimeListenedMs),
        isMaxLevel = progress.isMaxLevel,
    )
}
