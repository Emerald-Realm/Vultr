package voice.features.ebook.captions

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import voice.core.data.Book
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.logging.api.Logger
import voice.features.ebook.voices.ModelInstaller
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

enum class CaptionStatus {
  /** Nothing to do: enough text is ready, or the session is not running. */
  Resting,
  Starting,
  Writing,
  TooHot,
  TooSlow,
  LowMemory,
  Failed,
}

/** The place where the listener is. */
data class CaptionPlace(
  val chapter: Chapter,
  val positionMs: Long,
  val playing: Boolean,
  val speed: Float,
)

data class CaptionState(
  val chapterId: ChapterId? = null,
  val chunks: List<CaptionChunk> = emptyList(),
  val status: CaptionStatus = CaptionStatus.Resting,
)

/**
 * Turns the narrator's voice into text just before the listener hears it.
 *
 * It works in short bursts. When less than [START_BELOW_MS] of text is ready, it writes until
 * [FILL_TO_MS] is ready, and then it sleeps. It never writes a whole chapter. [run] works only
 * while its caller runs: the captions view cancels it when the view closes, when another app opens
 * and when the screen goes off. The model then leaves the memory.
 */
@SingleIn(AppScope::class)
@Inject
class CaptionSession(
  private val context: Context,
  private val installer: ModelInstaller,
  private val store: CaptionStore,
) {

  private val _state = MutableStateFlow(CaptionState())
  val state: StateFlow<CaptionState> = _state.asStateFlow()

  /** One session at a time: a new one waits until the model of the old one is closed. */
  private val running = Mutex()

  private val dispatcher = Executors.newSingleThreadExecutor { task ->
    Thread(
      {
        // Playback and the screen go first when the phone is busy.
        Process.setThreadPriority(BACKGROUND)
        task.run()
      },
      "captions",
    )
  }.asCoroutineDispatcher()

  suspend fun run(
    book: Book,
    place: () -> CaptionPlace?,
  ) = running.withLock {
    withContext(dispatcher) {
      try {
        var failures = 0
        while (failures <= RETRIES) {
          val writer = Writer(book, place)
          try {
            writer.run()
            return@withContext
          } catch (e: CancellationException) {
            throw e
          } catch (e: Throwable) {
            // A missing native library is an Error, not an Exception.
            if (e !is Exception && e !is LinkageError) throw e
            // Android can take the audio decoder away for a moment, for example when another app
            // starts to play. A new start repairs that, so the listener sees only a short wait.
            failures = if (writer.pieces > 0) 1 else failures + 1
            Logger.w(e, "Captions stopped, failure $failures")
          } finally {
            writer.close()
          }
          delay(RETRY_AFTER_MS * failures)
        }
        status(CaptionStatus.Failed)
      } finally {
        _state.update { if (it.status == CaptionStatus.Starting || it.status == CaptionStatus.Writing) it.copy(status = CaptionStatus.Resting) else it }
      }
    }
  }

  suspend fun clear() {
    store.clear()
    _state.update { it.copy(chunks = emptyList()) }
  }

  private fun status(status: CaptionStatus) = _state.update { it.copy(status = status) }

  private inner class Writer(
    private val book: Book,
    private val place: () -> CaptionPlace?,
  ) {
    private val hints = CaptionHints(book.content.name, book.content.author, book.content.description?.take(600))
    private var engine: TinyAsrEngine? = null
    private var audio: SpeechAudio? = null
    private var audioOf: ChapterId? = null
    private var chapter: Chapter? = null
    private var filling = true
    private var restingSince = 0L
    private var heardMs = 0L
    private var workedMs = 0L
    private var prepared: ChapterId? = null
    var pieces = 0
      private set

    suspend fun run() {
      while (true) {
        coroutineContext.ensureActive()
        val now = place()
        if (now == null) {
          delay(REST_MS)
          continue
        }
        if (now.chapter.id != chapter?.id) open(now.chapter)
        val ahead = (FILL_TO_MS * now.speed.coerceAtLeast(1f)).toLong()
        // In a pause, the sentence at this place gets its first words. During playback they are
        // over before the text shows, so the text starts here and is ahead of the voice sooner.
        val lead = if (now.playing) PLAYING_LEAD_MS else PAUSED_LEAD_MS
        val plan = CaptionText.plan(_state.value.chunks, now.positionMs, now.chapter.duration, lead)
        if (plan != null && plan.aheadMs < ahead * START_BELOW_MS / FILL_TO_MS) filling = true
        if (plan == null || plan.aheadMs >= ahead) filling = false
        if (plan == null || !filling) {
          if (plan != null || !prepareNext(now)) rest()
          continue
        }
        if (isHot()) {
          closeEngine()
          status(CaptionStatus.TooHot)
          delay(HOT_WAIT_MS)
          continue
        }
        val engine = engine ?: start() ?: return
        status(CaptionStatus.Writing)
        // Full speed while the listener waits for the first words, and then playback goes first.
        Process.setThreadPriority(if (plan.fresh || plan.aheadMs < FIRST_MIN_MS) Process.THREAD_PRIORITY_DEFAULT else BACKGROUND)
        write(engine, now.chapter, plan)
        if (pieces >= TRY_PIECES && heardMs < workedMs * now.speed * 1.15f) {
          status(CaptionStatus.TooSlow)
          return
        }
      }
    }

    private suspend fun open(next: Chapter) {
      if (audioOf != next.id) closeAudio()
      chapter = next
      filling = true
      _state.value = CaptionState(next.id, store.load(book.id, next), _state.value.status)
    }

    /** Writes the first words of the next audio file early, so a new chapter starts in sync. */
    private suspend fun prepareNext(now: CaptionPlace): Boolean {
      if (!now.playing || now.chapter.duration - now.positionMs > NEXT_BELOW_MS * now.speed || isHot()) return false
      val next = book.chapters.getOrNull(book.chapters.indexOfFirst { it.id == now.chapter.id } + 1) ?: return false
      if (next.id == prepared) return false
      prepared = next.id
      val plan = CaptionText.plan(store.load(book.id, next), 0, next.duration) ?: return false
      if (plan.aheadMs >= FIRST_MIN_MS) return false
      val engine = engine ?: start() ?: return false
      try {
        write(engine, next, plan)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // The open chapter is still fine. The next one gets its own try when the listener is there.
        Logger.w(e, "The next chapter was not prepared")
        closeAudio()
        return false
      }
      return true
    }

    private suspend fun rest() {
      status(CaptionStatus.Resting)
      val time = SystemClock.elapsedRealtime()
      if (restingSince == 0L) restingSince = time
      // While paused there is nothing to write, so the memory goes back to the phone.
      if (time - restingSince > UNLOAD_AFTER_MS) {
        closeEngine()
        closeAudio()
      }
      delay(REST_MS)
    }

    private fun start(): TinyAsrEngine? {
      status(CaptionStatus.Starting)
      val memory = ActivityManager.MemoryInfo().also { context.getSystemService<ActivityManager>()?.getMemoryInfo(it) }
      if (memory.availMem - memory.threshold < CaptionModel.MEMORY_BYTES) {
        status(CaptionStatus.LowMemory)
        return null
      }
      val cores = Runtime.getRuntime().availableProcessors()
      return TinyAsrEngine(installer.modelDir(CaptionModel.id), threads = if (cores >= 4) 2 else 1).also { engine = it }
    }

    private suspend fun write(
      engine: TinyAsrEngine,
      chapter: Chapter,
      plan: CaptionPlan,
    ) {
      restingSince = 0
      val started = SystemClock.elapsedRealtime()
      if (audioOf != chapter.id) closeAudio()
      val source = audio ?: SpeechAudio(context, chapter.id.value.toUri()).also {
        audio = it
        audioOf = chapter.id
      }
      val shortest = if (plan.fresh) FIRST_MIN_MS else PIECE_MIN_MS
      val end = minOf(plan.limitMs, plan.startMs + PIECE_MAX_MS)
      val samples = source.read(plan.startMs, end)
      val decodedMs = SystemClock.elapsedRealtime() - started
      val perMs = TinyAsrEngine.SAMPLE_RATE / 1000
      val cut = when {
        end == plan.limitMs || samples.size < (end - plan.startMs) * perMs * 9 / 10 -> samples.size
        else -> SpeechAudio.quietest(samples, (shortest * perMs).toInt(), samples.size)
      }
      // Under a tenth of a second there is no word. The file has ended, so the rest counts as done.
      val words = if (cut < perMs * 100) emptyList() else engine.transcribe(samples.copyOf(cut), hints)
      coroutineContext.ensureActive()
      val reachedEnd = cut == samples.size
      val chunk = CaptionChunk(
        startMs = plan.startMs,
        endMs = if (reachedEnd) end else plan.startMs + cut / perMs,
        words = words.map { it.copy(startMs = it.startMs + plan.startMs) },
      )
      if (chunk.endMs <= chunk.startMs) return
      store.append(book.id, chapter, chunk)
      _state.update { if (it.chapterId == chapter.id) it.copy(chunks = it.chunks + chunk) else it }

      pieces++
      heardMs += chunk.endMs - chunk.startMs
      workedMs += SystemClock.elapsedRealtime() - started
      Logger.d(
        "Captions: ${chunk.endMs - chunk.startMs} ms of speech in ${SystemClock.elapsedRealtime() - started} ms, " +
          "$decodedMs ms of it for the audio file",
      )
    }

    fun close() {
      closeEngine()
      closeAudio()
    }

    private fun closeEngine() {
      engine?.close()
      engine = null
    }

    private fun closeAudio() {
      audio?.close()
      audio = null
      audioOf = null
    }

    private fun isHot(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
      (context.getSystemService<PowerManager>()?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
  }

  private companion object {
    const val BACKGROUND = Process.THREAD_PRIORITY_DEFAULT + 4 * Process.THREAD_PRIORITY_LESS_FAVORABLE
    const val PLAYING_LEAD_MS = 500L
    const val PAUSED_LEAD_MS = 4_000L
    const val START_BELOW_MS = 15_000L
    const val FILL_TO_MS = 40_000L

    /** The first piece is long, because the text shows only when it is ahead of the voice. */
    const val FIRST_MIN_MS = 9_000L
    const val PIECE_MIN_MS = 6_000L
    const val PIECE_MAX_MS = 14_000L
    const val REST_MS = 500L
    const val HOT_WAIT_MS = 10_000L
    const val UNLOAD_AFTER_MS = 60_000L
    const val NEXT_BELOW_MS = 25_000L
    const val TRY_PIECES = 4
    const val RETRIES = 3
    const val RETRY_AFTER_MS = 400L
  }
}
