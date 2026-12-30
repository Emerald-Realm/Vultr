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
import kotlinx.coroutines.flow.flowOn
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
    ebookRepository: voice.features.ebook.EbookRepository,
    private val audiobookConverter: voice.features.ebook.AudiobookConverter,
    dispatcherProvider: DispatcherProvider,
) {
    private val mainScope = MainScope(dispatcherProvider)
    private val state =
        combine(
            profileStore.data,
            listeningStatsRepo.stats,
            interfaceStore.data,
            bookRepo.flow(),
            ebookRepository.completed(),
        ) { profile, stats, prefs, books, ebooks ->
            val audiobooks = books.filter { it.isFinished }.map { it.id.value }.toSet()
            // An audiobook made from an e-book is the same book, so it counts once.
            val completed = audiobooks + ebooks.map { audiobookConverter.audiobookId(it)?.value ?: it.id }
            profile.toViewState(stats, completed).copy(interfaceMode = prefs.mode)
        }.flowOn(dispatcherProvider.io)

    @Composable
    fun viewState(): ProfileViewState {
        // The badge and the look are known already, so the page does not start with others.
        val reader = voice.core.ui.LocalReaderBadge.current
        val initial = ProfileViewState(interfaceMode = voice.core.ui.LocalInterfacePreferences.current.mode)
        val value by remember { state }.collectAsState(
            if (reader == null) initial else initial.copy(badge = reader.badge, lifetimeListenedMs = reader.listenedMs),
        )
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

/** Books Read is the books in the Completed tabs, audiobooks and e-books, so the numbers always agree. */
internal fun ReaderProfile.toViewState(
    stats: ListeningStats,
    finishedBookIds: Set<String> = emptySet(),
): ProfileViewState {
    val progress = ListeningProgress(stats.lifetimeListenedMs)
    return ProfileViewState(
        dailyListenedMs = stats.dailyListenedMs,
        name = name,
        completedBooks = finishedBookIds.size,
        level = progress.level,
        nextLevel = progress.nextMilestoneHours,
        barFraction = progress.milestoneFraction,
        listenedHours = stats.lifetimeListenedMs.coerceAtLeast(0L) / LISTENING_HOUR_MS,
        lifetimeListenedMs = stats.lifetimeListenedMs,
        badge = displayBadge(stats.lifetimeListenedMs),
        isMaxLevel = progress.isMaxLevel,
    )
}
