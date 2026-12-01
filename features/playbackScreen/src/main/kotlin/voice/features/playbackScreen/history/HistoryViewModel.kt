package voice.features.playbackScreen.history

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.data.BookId
import voice.core.data.ListeningHistoryAction
import voice.core.data.ListeningSession
import voice.core.data.positionInfo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.ListeningSessionRepo
import voice.core.ui.formatTime
import voice.navigation.Navigator
import java.time.LocalDate
import java.time.ZoneId

@AssistedInject
class HistoryViewModel(
  private val listeningSessionRepo: ListeningSessionRepo,
  private val bookRepository: BookRepository,
  private val navigator: Navigator,
  private val playerController: voice.core.playback.PlayerController,
  dispatcherProvider: DispatcherProvider,
  @Assisted
  private val bookId: BookId,
) {

  private val scope = MainScope(dispatcherProvider)
  private val _state = mutableStateOf(HistoryViewState(title = "", days = emptyList()))
  val state: State<HistoryViewState> get() = _state

  init {
    refresh()
  }

  private fun refresh() {
    scope.launch {
      val book = bookRepository.get(bookId)
      val chapters = book?.chapters.orEmpty()
      val chaptersById = chapters.associateBy { it.id }
      val zone = ZoneId.systemDefault()
      val days = listeningSessionRepo.forBook(bookId)
        .sortedByDescending { it.createdAt }
        .groupBy { java.time.Instant.ofEpochMilli(it.createdAt.toEpochMilliseconds()).atZone(zone).toLocalDate() }
        .map { (date, sessions) ->
          val totalListenedMs = sessions.sumOf { it.listenedMs }
          val totalMinutes = totalListenedMs / 60_000L
          val hours = totalMinutes / 60L
          val minutes = totalMinutes % 60L
          val summary = when {
            hours > 0 -> "$hours ${if (hours == 1L) "hour" else "hours"} listened"
            minutes > 0 -> "$minutes ${if (minutes == 1L) "minute" else "minutes"} listened"
            else -> "Under a minute listened"
          }
          HistoryDayViewState(
            date = date,
            summary = summary,
            entries = sessions.map { session ->
              val info = chaptersById[session.chapterId]?.positionInfo(session.positionInChapter)
              val positionText = if (info != null) {
                "${formatTime(info.positionInMarkMs, info.markDurationMs)}/${formatTime(info.markDurationMs, info.markDurationMs)}"
              } else {
                formatTime(session.positionInChapter)
              }
              // Where in the book, as a chapter number, is easier to use than a total time.
              val chapterNumber = chapters.indexOfFirst { it.id == session.chapterId } + 1
              val placement = if (chapterNumber > 0) "Ch $chapterNumber of ${chapters.size}" else null
              val time = java.time.Instant.ofEpochMilli(session.createdAt.toEpochMilliseconds()).atZone(zone)
              HistoryEntryViewState(
                id = session.id,
                action = runCatching { ListeningHistoryAction.valueOf(session.action) }.getOrNull(),
                chapterName = listOfNotNull(placement, info?.name).joinToString(" · ").ifBlank { null },
                positionText = positionText,
                // For example "Mon 23 Nov, 05:10".
                globalPositionText = time.format(TIMESTAMP),
              )
            },
          )
        }
      _state.value = HistoryViewState(
        title = book?.content?.name.orEmpty(),
        days = days,
      )
    }
  }

  @Composable
  fun viewState(): HistoryViewState = state.value

  fun onCloseClick() {
    navigator.goBack()
  }

  fun onDelete(id: ListeningSession.Id) {
    scope.launch {
      listeningSessionRepo.delete(id)
      refresh()
    }
  }

  fun onEntryClick(id: ListeningSession.Id) {
    scope.launch {
      val session = listeningSessionRepo.forBook(bookId).find { it.id == id } ?: return@launch
      playerController.setPosition(session.positionInChapter, session.chapterId)
    }
  }

  @AssistedFactory
  interface Factory {
    fun create(bookId: BookId): HistoryViewModel
  }
}

data class HistoryViewState(
  val title: String,
  val days: List<HistoryDayViewState>,
)

data class HistoryDayViewState(
  val date: LocalDate,
  val summary: String,
  val entries: List<HistoryEntryViewState>,
)

data class HistoryEntryViewState(
  val id: ListeningSession.Id,
  val action: ListeningHistoryAction?,
  val chapterName: String?,
  val positionText: String,
  val globalPositionText: String,
)

private val TIMESTAMP: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", java.util.Locale.getDefault())
