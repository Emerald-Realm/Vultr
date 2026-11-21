package voice.features.bookOverview.overview

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import voice.core.common.comparator.sortedNaturally
import voice.core.data.Book
import voice.core.data.listening.displayBadge
import voice.core.data.BookId
import voice.core.data.GridMode
import voice.core.data.repo.BookContentRepo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.internals.dao.RecentBookSearchDao
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.GridModeStore
import voice.core.data.store.SelectedBookCategoryStore
import voice.core.featureflag.ExperimentalPlaybackPersistenceQualifier
import voice.core.featureflag.FeatureFlag
import voice.core.featureflag.FolderPickerInSettingsFeatureFlagQualifier
import voice.core.playback.LivePlaybackState
import voice.core.playback.PlayerController
import voice.core.playback.overlay
import voice.core.playback.playstate.PlayStateManager
import voice.core.scanner.DeviceHasStoragePermissionBug
import voice.core.scanner.MediaScanTrigger
import voice.core.search.BookSearch
import voice.core.ui.GridCount
import voice.features.bookOverview.di.BookOverviewScope
import voice.features.bookOverview.search.BookSearchViewState
import voice.navigation.Destination
import voice.navigation.Navigator

@SingleIn(BookOverviewScope::class)
@Inject
class BookOverviewViewModel(
    private val repo: BookRepository,
    @voice.core.data.store.ReaderProfileStore
    private val readerProfileStore: DataStore<voice.core.data.ReaderProfile>,
    private val listeningStatsRepo: voice.core.data.repo.ListeningStatsRepo,
    @voice.core.data.store.InterfacePreferencesStore
    private val interfaceStore: DataStore<voice.core.data.InterfacePreferences>,
    private val mediaScanner: MediaScanTrigger,
    private val playStateManager: PlayStateManager,
    private val playerController: PlayerController,
    @CurrentBookStore
    private val currentBookStoreDataStore: DataStore<BookId?>,
    @GridModeStore
    private val gridModeStore: DataStore<GridMode>,
    @SelectedBookCategoryStore
    private val selectedCategoryStore: DataStore<Int>,
    private val gridCount: GridCount,
    private val navigator: Navigator,
    private val recentBookSearchDao: RecentBookSearchDao,
    private val search: BookSearch,
    private val contentRepo: BookContentRepo,
    private val deviceHasStoragePermissionBug: DeviceHasStoragePermissionBug,
    @FolderPickerInSettingsFeatureFlagQualifier
    private val folderPickerInSettingsFeatureFlag: FeatureFlag<Boolean>,
    @ExperimentalPlaybackPersistenceQualifier
    private val experimentalPlaybackPersistenceFeatureFlag: FeatureFlag<Boolean>,
) {
    private val scope = MainScope()
    private var searchActive by mutableStateOf(false)
    private var query by mutableStateOf("")

    fun attach() {
        mediaScanner.scan()
    }

    @Composable
    internal fun state(): BookOverviewViewState {
        val preferences by remember {
            interfaceStore.data
        }.collectAsState(initial = voice.core.data.InterfacePreferences(mode = voice.core.data.InterfaceMode.MINIMAL))
        val playState =
            remember { playStateManager.flow }
                .collectAsState(initial = PlayStateManager.PlayState.Paused)
                .value
        val hasStoragePermissionBug =
            remember { deviceHasStoragePermissionBug.hasBug }
                .collectAsState()
                .value
        val books =
            remember { repo.flow() }
                .collectAsState(initial = emptyList())
                .value
        val currentBookId =
            remember { currentBookStoreDataStore.data }
                .collectAsState(initial = null)
                .value
        val scannerActive =
            remember { mediaScanner.scannerActive }
                .collectAsState(initial = false)
                .value
        val gridMode =
            remember { gridModeStore.data }
                .collectAsState(initial = null)
                .value
                ?: return BookOverviewViewState.Loading
        val selectedCategoryIndex =
            remember { selectedCategoryStore.data }
                .collectAsState(initial = null)
                .value
                ?: return BookOverviewViewState.Loading

        val listeningStats by remember { listeningStatsRepo.stats }.collectAsState(
            initial =
                voice.core.data.listening
                    .ListeningStats(),
        )
        val readerProfile by remember { readerProfileStore.data }.collectAsState(voice.core.data.ReaderProfile())
        val noBooks = !scannerActive && books.isEmpty()

        // Row = list, 2×2 Grid = 2 columns, 3×3 Grid = 3 columns.
        val (layoutMode, gridColumns) =
            when (gridMode) {
                GridMode.LIST -> BookOverviewLayoutMode.List to 0
                GridMode.GRID -> BookOverviewLayoutMode.Grid to 2
                GridMode.FOLLOW_DEVICE -> BookOverviewLayoutMode.Grid to 3
            }

        val bookSearchViewState = bookSearchViewState(layoutMode)
        val experimentalPlaybackPersistence = experimentalPlaybackPersistenceFeatureFlag.get()
        val livePlaybackState: State<LivePlaybackState?> =
            if (experimentalPlaybackPersistence && currentBookId != null) {
                remember(currentBookId) {
                    playerController.livePlaybackStateFlow(currentBookId)
                }.collectAsState(null)
            } else {
                remember { mutableStateOf(null) }
            }

        return BookOverviewViewState(
            interfacePreferences = preferences,
            readerLevel = voice.core.data.listening.ListeningProgress(listeningStats.lifetimeListenedMs).level,
            readerBadge = readerProfile.displayBadge(listeningStats.lifetimeListenedMs),
            readerBadgeEarned = listeningStats.lifetimeListenedMs >= voice.core.data.listening.LISTENING_HOUR_MS,
            layoutMode = layoutMode,
            gridColumns = gridColumns,
            currentBookId = currentBookId,
            isPlaying = playState == PlayStateManager.PlayState.Playing,
            books =
                books
                    .groupBy {
                        it.category
                    }.mapValues { (category, books) ->
                        books
                            .sortedWith(
                                if (preferences.mode ==
                                    voice.core.data.InterfaceMode.MINIMAL
                                ) {
                                    category.comparator
                                } else {
                                    libraryComparator(preferences)
                                },
                            ).associate { book ->
                                book.id to
                                    book.itemViewState(
                                        currentBookId = currentBookId,
                                        livePlaybackState = { livePlaybackState.value },
                                    )
                            }
                    }.toSortedMap(),
            playButtonState =
                if (playState == PlayStateManager.PlayState.Playing) {
                    BookOverviewViewState.PlayButtonState.Playing
                } else {
                    BookOverviewViewState.PlayButtonState.Paused
                }.takeIf { currentBookId != null },
            showAddBookHint =
                if (hasStoragePermissionBug) {
                    false
                } else {
                    noBooks
                },
            showSearchIcon = books.isNotEmpty(),
            isLoading = scannerActive,
            searchActive = searchActive,
            searchViewState = bookSearchViewState,
            showStoragePermissionBugCard = hasStoragePermissionBug,
            showFolderPickerIcon = !folderPickerInSettingsFeatureFlag.get(),
            miniPlayer =
                currentBookId?.let { id ->
                    val currentBook = books.firstOrNull { it.id == id }
                    currentBook?.let { book ->
                        val overlaidBook = livePlaybackState.value?.let(book::overlay) ?: book
                        overlaidBook.toMiniPlayerViewState(
                            playing = playState == PlayStateManager.PlayState.Playing,
                        )
                    }
                },
            selectedCategoryIndex = selectedCategoryIndex,
        )
    }

    fun onCategorySelected(index: Int) {
        scope.launch {
            selectedCategoryStore.updateData { index }
        }
    }

    @Composable
    private fun bookSearchViewState(layoutMode: BookOverviewLayoutMode): BookSearchViewState =
        if (searchActive) {
            val recentBookSearch =
                remember {
                    recentBookSearchDao.recentBookSearches()
                }.collectAsState(initial = emptyList()).value.reversed()
            var searchBooks by remember {
                mutableStateOf(emptyList<BookOverviewItemViewState>())
            }
            LaunchedEffect(query) {
                searchBooks = search.search(query).map { it.toItemViewState() }
            }
            val suggestedAuthors: List<String> by produceState(initialValue = emptyList()) {
                value =
                    contentRepo
                        .all()
                        .filter { it.isActive }
                        .mapNotNull { it.author }
                        .toSet()
                        .sortedNaturally()
            }

            val bookSearchViewState =
                if (query.isNotBlank()) {
                    BookSearchViewState.SearchResults(
                        query = query,
                        books = searchBooks,
                        layoutMode = layoutMode,
                    )
                } else {
                    BookSearchViewState.EmptySearch(
                        recentQueries = recentBookSearch,
                        suggestedAuthors = suggestedAuthors,
                        query = query,
                    )
                }
            bookSearchViewState
        } else {
            BookSearchViewState.EmptySearch(
                recentQueries = emptyList(),
                suggestedAuthors = emptyList(),
                query = query,
            )
        }

    fun setSort(
        sort: voice.core.data.LibrarySort,
        descending: Boolean,
    ) {
        scope.launch { interfaceStore.updateData { it.copy(sort = sort, descending = descending) } }
    }

    fun onProfileClick() {
        navigator.goTo(Destination.Profile)
    }

    fun onSettingsClick() {
        navigator.goTo(Destination.Settings)
    }

    fun onBookClick(id: BookId) {
        navigator.goTo(Destination.BookDetails(id))
    }

    fun onBookFolderClick() {
        navigator.goTo(Destination.FolderPicker)
    }

    fun onSearchActiveChange(active: Boolean) {
        if (active && !searchActive) {
            query = ""
        }
        this.searchActive = active
    }

    fun onSearchQueryChange(query: String) {
        this.query = query
    }

    fun onSearchBookClick(id: BookId) {
        val query = query.trim()
        if (query.isNotBlank()) {
            scope.launch {
                recentBookSearchDao.add(query)
            }
        }
        searchActive = false
        navigator.goTo(Destination.BookDetails(id))
    }

    fun onMiniPlayerClick(id: BookId) {
        navigator.goTo(Destination.Playback(id))
    }

    fun playPause() {
        playerController.playPause()
    }

    fun onPlayBookClick(id: BookId) {
        scope.launch {
            val current = currentBookStoreDataStore.data.first()
            if (current == id) {
                playerController.playPause()
            } else {
                currentBookStoreDataStore.updateData { id }
                playerController.play()
            }
        }
    }

    fun onPermissionBugCardClick() {
        if (Build.VERSION.SDK_INT >= 30) {
            navigator.goTo(
                Destination.Activity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        .setData("package:com.android.externalstorage".toUri()),
                ),
            )
        }
    }
}

@Composable
private fun Book.itemViewState(
    currentBookId: BookId?,
    livePlaybackState: () -> LivePlaybackState?,
): State<BookOverviewItemViewState> {
    if (id != currentBookId) {
        return rememberUpdatedState(toItemViewState())
    }
    val currentPlaybackState by rememberUpdatedState(livePlaybackState)
    return remember(this, currentBookId) {
        derivedStateOf {
            val livePlayback = currentPlaybackState()
            if (livePlayback != null) {
                overlay(livePlayback)
            } else {
                this
            }.toItemViewState()
        }
    }
}

internal fun libraryComparator(prefs: voice.core.data.InterfacePreferences): Comparator<Book> {
    val primary: Comparator<Book> =
        when (prefs.sort) {
            voice.core.data.LibrarySort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.content.name }
            voice.core.data.LibrarySort.AUTHOR -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.content.author.orEmpty() }
            voice.core.data.LibrarySort.ADDED -> compareBy { it.content.addedAt }
            voice.core.data.LibrarySort.PUBLISHED -> compareBy { it.content.year ?: 0 }
        }
    val directed = if (prefs.descending) primary.reversed() else primary
    val missingLast =
        compareBy<Book> {
            when (prefs.sort) {
                voice.core.data.LibrarySort.AUTHOR -> it.content.author.isNullOrBlank()
                voice.core.data.LibrarySort.PUBLISHED -> it.content.year == null
                else -> false
            }
        }
    return missingLast.then(directed).thenBy { it.content.name }.thenBy { it.id.value }
}
