package voice.features.folderPicker.selectType

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.datastore.core.DataStore
import androidx.documentfile.provider.DocumentFile
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.common.DispatcherProvider
import voice.core.data.audioFileCount
import voice.core.data.bookRoots
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.core.data.isAudioFile
import voice.core.data.store.OnboardingCompletedStore
import voice.core.documentfile.CachedDocumentFile
import voice.core.documentfile.CachedDocumentFileFactory
import voice.core.documentfile.nameWithoutExtension
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

@AssistedInject
class SelectFolderTypeViewModel(
    private val dispatcherProvider: DispatcherProvider,
    private val audiobookFolders: AudiobookFolders,
    private val navigator: Navigator,
    private val documentFileFactory: CachedDocumentFileFactory,
    @OnboardingCompletedStore
    private val onboardingCompletedStore: DataStore<Boolean>,
    @Assisted
    private val uri: Uri,
    @Assisted
    private val documentFile: DocumentFile,
    @Assisted
    private val origin: Origin,
) {
    private val scope = MainScope()

    private var selectedFolderMode: MutableState<FolderMode?> = mutableStateOf(null)

    internal fun setFolderMode(folderMode: FolderMode) {
        selectedFolderMode.value = folderMode
    }

    internal fun onCloseClick() {
        navigator.goBack()
    }

    internal fun add() {
        audiobookFolders.add(
            uri = uri,
            type =
                when (selectedFolderMode.value) {
                    FolderMode.Audiobooks -> FolderType.Root
                    FolderMode.SingleBook -> FolderType.SingleFolder
                    FolderMode.Authors -> FolderType.Author
                    null -> error("Add should not be clickable at this point")
                },
        )
        if (origin == Origin.Onboarding) {
            scope.launch { onboardingCompletedStore.updateData { true } }
        }
        navigator.setRoot(Destination.BookOverview)
    }

    @Composable
    internal fun viewState(): SelectFolderTypeViewState {
        val documentFile: CachedDocumentFile =
            remember {
                documentFileFactory.create(documentFile.uri.toString())
            }
        val selectedFolderMode = selectedFolderMode.value
        var books: List<SelectFolderTypeViewState.Book> by remember {
            mutableStateOf(emptyList())
        }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(selectedFolderMode) {
            if (selectedFolderMode == null) {
                val inferred = withContext(dispatcherProvider.io) { documentFile.defaultFolderMode() }
                this@SelectFolderTypeViewModel.selectedFolderMode.value = inferred
                return@LaunchedEffect
            }
            loading = true
            withContext(dispatcherProvider.io) {
                books =
                    when (selectedFolderMode) {
                        FolderMode.Audiobooks -> {
                            documentFile.children.flatMap { it.bookRoots() }.mapNotNull { child ->
                                child.toDetectedBook()
                            }
                        }

                        FolderMode.SingleBook -> {
                            listOfNotNull(
                                SelectFolderTypeViewState
                                    .Book(
                                        name = documentFile.nameWithoutExtension(),
                                        fileCount = documentFile.audioFileCount(),
                                    ).takeIf { it.fileCount > 0 },
                            )
                        }

                        FolderMode.Authors -> {
                            documentFile.children.flatMap { author ->
                                val authorName = author.nameWithoutExtension()
                                if (author.isAudioFile()) {
                                    listOfNotNull(author.toDetectedBook())
                                } else {
                                    author.children.mapNotNull { child ->
                                        child.toDetectedBook(name = "${child.nameWithoutExtension()} ($authorName)")
                                    }
                                }
                            }
                        }
                    }
                loading = false
            }
        }
        return SelectFolderTypeViewState(
            folderName = documentFile.nameWithoutExtension(),
            books = books,
            selectedFolderMode = selectedFolderMode ?: FolderMode.SingleBook,
            loading = loading,
            noBooksDetected = !loading && books.isEmpty(),
            addButtonVisible = books.isNotEmpty(),
        )
    }

    private fun CachedDocumentFile.toDetectedBook(name: String = nameWithoutExtension()): SelectFolderTypeViewState.Book? {
        val fileCount = audioFileCount()
        return if (fileCount > 0) {
            SelectFolderTypeViewState.Book(name = name, fileCount = fileCount)
        } else {
            null
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(
            uri: Uri,
            documentFile: DocumentFile,
            origin: Origin,
        ): SelectFolderTypeViewModel
    }
}

internal fun CachedDocumentFile.defaultFolderMode(): FolderMode =
    when {
        name?.lowercase() in listOf("audiobooks", "hörbücher") -> FolderMode.Audiobooks

        children.any { it.isAudioFile() } -> FolderMode.SingleBook

        children.filter { it.isDirectory && it.audioFileCount() > 0 }.let { folders ->
            folders.isNotEmpty() && bookRoots().size > 1
        } -> FolderMode.Audiobooks

        else -> FolderMode.SingleBook
    }
