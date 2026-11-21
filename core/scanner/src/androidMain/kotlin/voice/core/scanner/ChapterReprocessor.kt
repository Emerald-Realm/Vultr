package voice.core.scanner

import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.CHAPTER_PARSER_VERSION
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.MarkData
import voice.core.data.repo.BookRepository
import voice.core.data.repo.ChapterRepo
import voice.core.documentfile.CachedDocumentFileFactory
import voice.core.logging.api.Logger
import voice.core.scanner.silence.LoudnessReader
import voice.core.scanner.silence.SilenceChapterDetector

public enum class ChapterSource {
  BookFile,
  LongPauses,
}

public data class PreviewSection(
  val title: String,
  val startMs: Long,
  val durationMs: Long,
)

public sealed interface ChapterReprocessState {
  public data object Idle : ChapterReprocessState

  public data object ReadingFile : ChapterReprocessState

  public data class FindingPauses(val progress: Float) : ChapterReprocessState

  public data class Preview(
    val source: ChapterSource,
    val sections: List<PreviewSection>,
    internal val marksByChapter: Map<ChapterId, List<MarkData>>,
  ) : ChapterReprocessState

  /** The file has no chapter markers, or none beyond the ones Raven already uses. */
  public data class NoNewMarkers(val chapterCount: Int) : ChapterReprocessState

  /** The long-pause scan found no consistent chapter breaks. */
  public data object NoClearBreaks : ChapterReprocessState

  public data class Failed(val message: String) : ChapterReprocessState
}

/**
 * Re-reads a book's chapters on request, previews the result, and saves it only when the
 * listener accepts. The audio files are never written.
 */
@SingleIn(AppScope::class)
@Inject
public class ChapterReprocessor internal constructor(
  private val bookRepository: BookRepository,
  private val chapterRepo: ChapterRepo,
  private val mediaAnalyzer: MediaAnalyzer,
  private val fileFactory: CachedDocumentFileFactory,
  private val loudnessReader: LoudnessReader,
) {

  // Not tied to a screen, so a long scan survives leaving the edit screen.
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val states = mutableMapOf<BookId, MutableStateFlow<ChapterReprocessState>>()
  private val jobs = mutableMapOf<BookId, Job>()

  public fun state(bookId: BookId): StateFlow<ChapterReprocessState> = synchronized(states) {
    states.getOrPut(bookId) { MutableStateFlow(ChapterReprocessState.Idle) }
  }

  private fun mutableState(bookId: BookId) = state(bookId) as MutableStateFlow<ChapterReprocessState>

  public fun readBookFile(bookId: BookId) {
    run(bookId) { book ->
      mutableState(bookId).value = ChapterReprocessState.ReadingFile
      val marksByChapter = book.chapters.associate { chapter ->
        val file = fileFactory.create(chapter.id.value)
        val marks = mediaAnalyzer.analyze(file)?.chapters ?: chapter.markData
        chapter.id to marks
      }
      val current = book.chapters.sumOf { it.originalChapterMarks.size }
      val updated = book.chapters.map { it.copy(markData = marksByChapter.getValue(it.id), useGeneratedMarks = false) }
      val found = updated.sumOf { it.chapterMarks.size }
      val unchanged = book.chapters.all { it.markData == marksByChapter[it.id] }
      mutableState(bookId).value = if (unchanged || found <= book.chapters.size && found <= current) {
        ChapterReprocessState.NoNewMarkers(found)
      } else {
        ChapterReprocessState.Preview(ChapterSource.BookFile, previewSections(updated), marksByChapter)
      }
    }
  }

  public fun findFromLongPauses(bookId: BookId) {
    run(bookId) { book ->
      mutableState(bookId).value = ChapterReprocessState.FindingPauses(0f)
      val totalMs = book.duration.coerceAtLeast(1)
      var doneMs = 0L
      var sectionNumber = 0
      var anyBreaks = false
      val marksByChapter = book.chapters.associate { chapter ->
        val file = fileFactory.create(chapter.id.value)
        val loudness = loudnessReader.read(chapter.id.value.toUri(), file.lastModified) { fileProgress ->
          val progress = (doneMs + chapter.duration * fileProgress) / totalMs
          mutableState(bookId).value = ChapterReprocessState.FindingPauses(progress.coerceIn(0f, 1f))
        }
        doneMs += chapter.duration
        val result = SilenceChapterDetector.detect(loudness, LoudnessReader.FRAME_MS)
        val starts = listOf(0L) + when (result) {
          is SilenceChapterDetector.Result.Found -> {
            anyBreaks = true
            Logger.d("Pauses for ${chapter.id}: ${result.pauseLengthsMs}, threshold ${result.silenceThresholdDb} dB")
            result.boundariesMs.filter { it < chapter.duration }
          }
          SilenceChapterDetector.Result.NoStructure -> emptyList()
        }
        chapter.id to starts.map { MarkData(startMs = it, name = "Section ${++sectionNumber}") }
      }
      mutableState(bookId).value = if (anyBreaks) {
        val updated = book.chapters.map { it.copy(generatedMarkData = marksByChapter.getValue(it.id), useGeneratedMarks = true) }
        ChapterReprocessState.Preview(ChapterSource.LongPauses, previewSections(updated), marksByChapter)
      } else {
        ChapterReprocessState.NoClearBreaks
      }
    }
  }

  public fun cancel(bookId: BookId) {
    jobs.remove(bookId)?.cancel()
    mutableState(bookId).value = ChapterReprocessState.Idle
  }

  public fun discard(bookId: BookId) {
    mutableState(bookId).value = ChapterReprocessState.Idle
  }

  public suspend fun save(bookId: BookId) {
    val preview = state(bookId).value as? ChapterReprocessState.Preview ?: return
    val book = bookRepository.get(bookId) ?: return
    book.chapters.forEach { chapter ->
      val marks = preview.marksByChapter[chapter.id] ?: return@forEach
      val updated = when (preview.source) {
        ChapterSource.BookFile -> chapter.copy(markData = marks, parserVersion = CHAPTER_PARSER_VERSION, useGeneratedMarks = false)
        ChapterSource.LongPauses -> chapter.copy(
          generatedMarkData = marks,
          generatedMethod = "${SilenceChapterDetector.ALGORITHM}-v${SilenceChapterDetector.VERSION}",
          useGeneratedMarks = true,
        )
      }
      chapterRepo.put(updated)
    }
    mutableState(bookId).value = ChapterReprocessState.Idle
  }

  /** Switches between the book's own chapters and the ones found from long pauses. */
  public suspend fun useLongPauseChapters(
    bookId: BookId,
    enabled: Boolean,
  ) {
    val book = bookRepository.get(bookId) ?: return
    book.chapters
      .filter { !it.generatedMarkData.isNullOrEmpty() }
      .forEach { chapterRepo.put(it.copy(useGeneratedMarks = enabled)) }
  }

  private fun run(
    bookId: BookId,
    block: suspend (Book) -> Unit,
  ) {
    jobs[bookId]?.cancel()
    jobs[bookId] = scope.launch {
      try {
        val book = bookRepository.get(bookId) ?: error("Book not found")
        block(book)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Chapter reprocessing failed for $bookId")
        mutableState(bookId).value = ChapterReprocessState.Failed(e.message ?: e::class.simpleName.orEmpty())
      }
    }
  }

  private fun previewSections(chapters: List<Chapter>): List<PreviewSection> {
    var offset = 0L
    return chapters.flatMap { chapter ->
      chapter.chapterMarks.map { mark ->
        PreviewSection(
          title = mark.name ?: chapter.name.orEmpty(),
          startMs = offset + mark.startMs,
          durationMs = mark.endMs - mark.startMs + 1,
        )
      }.also { offset += chapter.duration }
    }
  }
}
