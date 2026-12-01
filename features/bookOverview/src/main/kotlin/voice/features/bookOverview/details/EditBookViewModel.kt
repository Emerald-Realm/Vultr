package voice.features.bookOverview.details

import voice.features.ebook.DescriptionLookup
import voice.features.ebook.DescriptionLookupResult
import voice.features.ebook.DescriptionSuggestion
import android.net.Uri
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import voice.core.data.BookId
import voice.core.data.hasGeneratedMarks
import voice.core.scanner.ChapterReprocessState
import voice.core.scanner.ChapterReprocessor
import voice.core.data.repo.BookRepository
import voice.core.ui.ImmutableFile
import voice.navigation.Destination
import voice.navigation.Navigator
import java.io.File

@AssistedInject
class EditBookViewModel(
  private val repo: BookRepository,
  private val navigator: Navigator,
  private val descriptionLookup: DescriptionLookup,
  private val chapterReprocessor: ChapterReprocessor,
  private val coverRefresher: voice.core.scanner.CoverRefresher,
  @Assisted
  private val bookId: BookId,
) {

  private val scope = MainScope()
  private val _form = mutableStateOf<EditBookForm?>(null)
  val form: State<EditBookForm?> get() = _form
  private val _lookup = mutableStateOf<DescriptionLookupState>(DescriptionLookupState.Idle)
  val lookup: State<DescriptionLookupState> get() = _lookup
  private var lookupJob: Job? = null
  private val _chapters = mutableStateOf<ChapterSummary?>(null)
  val chapters: State<ChapterSummary?> get() = _chapters
  private val _reprocess = mutableStateOf<ChapterReprocessState>(ChapterReprocessState.Idle)
  val reprocess: State<ChapterReprocessState> get() = _reprocess

  init {
    scope.launch {
      repo.flow(bookId).filterNotNull().collect { book ->
        _chapters.value = ChapterSummary(
          count = book.chapters.sumOf { it.chapterMarks.size },
          usesLongPauses = book.chapters.any { it.useGeneratedMarks && it.hasGeneratedMarks },
          hasLongPauseChapters = book.chapters.any { it.hasGeneratedMarks },
        )
      }
    }
    scope.launch {
      chapterReprocessor.state(bookId).collect { _reprocess.value = it }
    }
    scope.launch {
      val book = repo.get(bookId) ?: return@launch
      _form.value = EditBookForm(
        title = book.content.name,
        author = book.content.author.orEmpty(),
        date = book.content.year?.toString().orEmpty(),
        description = book.content.description.orEmpty(),
        cover = book.content.cover?.let { ImmutableFile(File(it)) },
      )
    }
  }

  fun onBack() {
    navigator.goBack()
  }

  fun save(
    title: String,
    author: String,
    date: String,
    description: String,
  ) {
    scope.launch {
      repo.updateBook(bookId) { content ->
        content.copy(
          name = title.trim().ifBlank { content.name },
          author = author.trim().ifBlank { null },
          year = date.trim().toIntOrNull(),
          description = description.trim().ifBlank { null },
        )
      }
    }
    navigator.goBack()
  }

  fun findDescription(
    title: String,
    author: String,
  ) {
    lookupJob?.cancel()
    _lookup.value = DescriptionLookupState.Loading
    lookupJob = scope.launch {
      _lookup.value = when (val result = descriptionLookup.find(title, author)) {
        is DescriptionLookupResult.Found -> DescriptionLookupState.Found(result.suggestions)
        DescriptionLookupResult.NotFound -> DescriptionLookupState.NotFound
        DescriptionLookupResult.Offline -> DescriptionLookupState.Offline
      }
    }
  }

  fun showNextSuggestion() {
    val found = _lookup.value as? DescriptionLookupState.Found ?: return
    _lookup.value = found.copy(index = (found.index + 1) % found.suggestions.size)
  }

  fun dismissSuggestion() {
    lookupJob?.cancel()
    _lookup.value = DescriptionLookupState.Idle
  }

  fun saveDescription(description: String) {
    val cleaned = description.trim().ifBlank { null }
    _form.value = _form.value?.copy(description = cleaned.orEmpty())
    _lookup.value = DescriptionLookupState.Idle
    scope.launch {
      repo.updateBook(bookId) { it.copy(description = cleaned) }
    }
  }

  fun onPickCover(uri: Uri) {
    navigator.goTo(Destination.EditCover(bookId, uri))
  }

  fun refreshCover() {
    scope.launch {
      val found = coverRefresher.refresh(bookId)
      val cover = repo.get(bookId)?.content?.cover?.takeIf { found }
      _form.value = _form.value?.copy(cover = cover?.let { ImmutableFile(File(it)) })
    }
  }

  fun onDownloadCover() {
    navigator.goTo(Destination.CoverFromInternet(bookId))
  }

  fun reprocessChapters() {
    chapterReprocessor.readBookFile(bookId)
  }

  fun findChaptersFromLongPauses() {
    chapterReprocessor.findFromLongPauses(bookId)
  }

  fun cancelReprocess() {
    chapterReprocessor.cancel(bookId)
  }

  fun discardReprocess() {
    chapterReprocessor.discard(bookId)
  }

  fun saveReprocess() {
    scope.launch { chapterReprocessor.save(bookId) }
  }

  fun useLongPauseChapters(enabled: Boolean) {
    scope.launch { chapterReprocessor.useLongPauseChapters(bookId, enabled) }
  }

  @AssistedFactory
  interface Factory {
    fun create(bookId: BookId): EditBookViewModel
  }
}

sealed interface DescriptionLookupState {
  data object Idle : DescriptionLookupState
  data object Loading : DescriptionLookupState
  data class Found(
    val suggestions: List<DescriptionSuggestion>,
    val index: Int = 0,
  ) : DescriptionLookupState {
    val current: DescriptionSuggestion get() = suggestions[index]
  }
  data object NotFound : DescriptionLookupState
  data object Offline : DescriptionLookupState
}

data class ChapterSummary(
  val count: Int,
  val usesLongPauses: Boolean,
  val hasLongPauseChapters: Boolean,
)
