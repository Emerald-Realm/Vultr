package voice.features.ebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.EbookDao
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.LibraryMembership
import voice.core.data.ebook.SourceDocument
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.core.logging.api.Logger
import voice.core.scanner.MediaScanTrigger
import voice.features.ebook.voices.SavedVoice
import voice.features.ebook.voices.Synthesizer
import voice.features.ebook.voices.SynthesizerFactory
import voice.features.ebook.voices.VoiceCatalog
import voice.features.ebook.voices.VoiceUnavailableException
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** A queued chapter as saved to disk, so making resumes after Android stops the app. */
@Serializable
internal data class SavedTask(
  val documentId: String,
  val index: Int,
  val title: String,
  val voice: SavedVoice,
)

/** One chapter waiting for, or getting, its audio. */
data class ChapterTask(
  val index: Int,
  val title: String,
  val voice: SavedVoice,
)

sealed interface ConversionState {
  data object Idle : ConversionState

  /**
   * A book with chapters queued. [current] is null while the voice loads, or while another
   * book's chapter is being made, because Raven makes one chapter at a time.
   */
  data class Running(
    val current: ChapterTask?,
    /** Progress inside [current], 0 to 1. */
    val chapterProgress: Float,
    val pending: List<ChapterTask>,
    /** Chapters finished since this book's queue started. */
    val finished: Int,
    /** True while another book's chapter is being made. */
    val waiting: Boolean = false,
    val secondsLeft: Long? = null,
  ) : ConversionState {
    val total: Int get() = finished + pending.size + (if (current != null) 1 else 0)

    /** Progress across every chapter in the queue, 0 to 1. */
    val overallProgress: Float
      get() = if (total == 0) 0f else ((finished + if (current != null) chapterProgress else 0f) / total).coerceIn(0f, 1f)
  }

  data class Done(val audiobookFolderUri: String) : ConversionState

  data class Failed(val message: String) : ConversionState
}

val ConversionState.isWorking: Boolean get() = this is ConversionState.Running

/**
 * Changes when a chapter starts or ends, and when the queue changes, but not on every progress
 * tick. Screens key their file reads on it, so progress redraws stay cheap.
 */
val ConversionState.milestone: Any
  get() = when (this) {
    is ConversionState.Running -> "running:$finished:${current?.index}:${pending.size}"
    else -> this
  }

/** Which voice made a chapter's audio, shown in the conversion history. */
@Serializable
data class ChapterVoice(
  val voiceKey: String,
  val voiceName: String,
  val voiceDetail: String,
  val madeAt: Long,
)

/** One spoken piece of a chapter, for read-along. */
@Serializable
data class SpokenSegment(
  val startMs: Long,
  val endMs: Long,
  val text: String,
)

/**
 * Makes one audiobook per book. Each chapter the listener converts is added to that audiobook,
 * in book order; converting a chapter again replaces it. The text never leaves the phone.
 *
 * Chapters wait in one queue and are made one at a time, across all books. Two chapters at once
 * would split the same processor cores and finish no sooner. While the queue has work, a
 * foreground service with a wake lock keeps Android from slowing or freezing the app when the
 * screen is off or the listener leaves Raven.
 */
@SingleIn(AppScope::class)
@Inject
class AudiobookConverter(
  private val context: Context,
  private val repository: EbookRepository,
  private val dao: EbookDao,
  private val audiobookFolders: AudiobookFolders,
  private val mediaScanTrigger: MediaScanTrigger,
  private val synthesizerFactory: SynthesizerFactory,
  private val engines: voice.features.ebook.voices.EnginePool,
  private val bookRepository: voice.core.data.repo.BookRepository,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val states = mutableMapOf<String, MutableStateFlow<ConversionState>>()
  private val json = Json { ignoreUnknownKeys = true }

  /** A book's place in the queue. Guarded by [lock]. */
  private class BookQueue(val document: SourceDocument) {
    val pending = ArrayDeque<ChapterTask>()
    var current: ChapterTask? = null
    var progress = 0f
    var finished = 0
    var currentCharactersLeft = 0L
  }

  private val lock = Any()
  private val queues = LinkedHashMap<String, BookQueue>()
  private var worker: Job? = null
  private var chapterJob: Job? = null
  private var activeBookId: String? = null
  private val speeds = mutableMapOf<String, SpeedMeter>()
  private var lastNotified = 0L

  val libraryRoot: File get() = File(context.filesDir, "generated-audiobooks")

  private val queueFile: File get() = File(context.filesDir, "conversion-queue.json")
  private val savedQueueSerializer = ListSerializer(SavedTask.serializer())

  init {
    scope.launch { resumeSaved() }
  }

  /** Writes the chapter being made and the waiting chapters. Call with [lock] held. */
  private fun saveQueue() {
    val tasks = queues.values.flatMap { queue ->
      (listOfNotNull(queue.current) + queue.pending).map { SavedTask(queue.document.id, it.index, it.title, it.voice) }
    }
    runCatching {
      if (tasks.isEmpty()) queueFile.delete() else queueFile.writeText(json.encodeToString(savedQueueSerializer, tasks))
    }.onFailure { Logger.w(it, "Could not save the chapter queue") }
  }

  /**
   * Queues again the chapters that were waiting when Android stopped the app. A chapter that
   * was half made starts again from its beginning.
   */
  suspend fun resumeSaved() {
    val saved = withContext(Dispatchers.IO) {
      runCatching { json.decodeFromString(savedQueueSerializer, queueFile.readText()) }.getOrNull()
    }.orEmpty()
    if (saved.isEmpty()) return
    Timing.mark("convert.resume chapters=${saved.size}")
    saved.groupBy { it.documentId to it.voice }.forEach { (key, tasks) ->
      val document = dao.document(key.first) ?: return@forEach
      convert(document, tasks.map { it.index }, key.second)
    }
  }

  fun allConversions(): Flow<List<AudiobookConversion>> = dao.allConversions()

  fun state(documentId: String): StateFlow<ConversionState> = synchronized(states) {
    states.getOrPut(documentId) { MutableStateFlow(ConversionState.Idle) }
  }

  private fun mutableState(documentId: String) = state(documentId) as MutableStateFlow<ConversionState>

  // Titles are read by several screens and by every progress redraw; the book's file does not change.
  private val titleCache = mutableMapOf<String, List<String>>()

  suspend fun chapterTitles(document: SourceDocument): List<String> {
    val key = "${document.id}:${document.chapterCount}"
    synchronized(titleCache) { titleCache[key] }?.let { return it }
    return chapterTexts(document, textFor = emptySet()).map { it.first }
      .also { titles -> if (titles.isNotEmpty()) synchronized(titleCache) { titleCache[key] = titles } }
  }

  private fun cachedTitles(document: SourceDocument): List<String>? =
    synchronized(titleCache) { titleCache["${document.id}:${document.chapterCount}"] }

  private val lengthCache = mutableMapOf<String, Long>()

  /**
   * Seconds that making [chapterIndices] with [voice] will take, before the listener commits.
   * Only the chosen chapters are read, and each length is read once.
   */
  suspend fun estimateSeconds(
    document: SourceDocument,
    chapterIndices: Set<Int>,
    voice: SavedVoice,
  ): Long {
    val missing = chapterIndices.filter { synchronized(lengthCache) { "${document.id}:$it" !in lengthCache } }.toSet()
    if (missing.isNotEmpty()) {
      chapterTexts(document, textFor = missing).forEachIndexed { index, (_, text) ->
        if (index in missing) synchronized(lengthCache) { lengthCache["${document.id}:$index"] = text.length.toLong() }
      }
    }
    val characters = chapterIndices.sumOf { synchronized(lengthCache) { lengthCache["${document.id}:$it"] } ?: 0L }
    return speedOf(voice.modelId).secondsFor(characters)
  }

  private fun speedOf(modelId: String): SpeedMeter = synchronized(speeds) {
    speeds.getOrPut(modelId) { SpeedMeter(VoiceCatalog.typicalCharactersPerSecond(modelId)) }
  }

  /** Text of one chapter, for a preview with the listener's own book. */
  suspend fun chapterText(
    document: SourceDocument,
    index: Int,
  ): String = chapterTexts(document, textFor = setOf(index)).getOrNull(index)?.second.orEmpty()

  /** Chapter indexes that already have audio, read from the audiobook folder. */
  fun convertedChapters(document: SourceDocument): Set<Int> = audiobookFolder(document)?.listFiles().orEmpty()
    .mapNotNull { file -> file.name.takeIf { it.endsWith(".m4a") }?.take(3)?.toIntOrNull()?.minus(1) }
    .toSet()

  /** The folder of this book's audiobook, or null before the first chapter is made. */
  fun audiobookFolder(document: SourceDocument): File? = folderFor(document).takeIf { it.isDirectory }

  fun audiobookFolderUri(document: SourceDocument): String? = audiobookFolder(document)?.let { Uri.fromFile(it).toString() }

  /** The e-book an audiobook was made from, or null for an ordinary audiobook. */
  suspend fun documentForAudiobook(id: voice.core.data.BookId): SourceDocument? {
    if (!id.value.startsWith(Uri.fromFile(libraryRoot).toString())) return null
    return withContext(Dispatchers.IO) { dao.allDocuments().firstOrNull { audiobookFolderUri(it) == id.value } }
  }

  /**
   * The audiobook made from this book, if at least one chapter has audio. It is found by its
   * folder, not by the conversion history, so clearing the history never splits a book in two.
   */
  fun audiobookId(document: SourceDocument): voice.core.data.BookId? =
    audiobookFolder(document)?.takeIf { folder -> folder.listFiles()?.any { it.name.endsWith(".m4a") } == true }
      ?.let { voice.core.data.BookId(Uri.fromFile(it).toString()) }

  fun chapterAudio(
    document: SourceDocument,
    index: Int,
  ): File? = audiobookFolder(document)?.listFiles()?.firstOrNull { it.name.startsWith("%03d ".format(index + 1)) && it.name.endsWith(".m4a") }

  fun segments(
    document: SourceDocument,
    index: Int,
  ): List<SpokenSegment> = segmentsFile(document, index).takeIf { it.exists() }
    ?.let { runCatching { json.decodeFromString(ListSerializer(SpokenSegment.serializer()), it.readText()) }.getOrNull() }
    .orEmpty()

  /** The voice each chapter was made with, by chapter index. */
  fun chapterVoices(documentId: String): Map<Int, ChapterVoice> = voicesFile(documentId).takeIf { it.exists() }
    ?.let { runCatching { json.decodeFromString(VOICES_SERIALIZER, it.readText()) }.getOrNull() }
    .orEmpty()

  private val queuedIds = MutableStateFlow<List<String>>(emptyList())

  /** Books with chapters queued or being made now, in queue order. */
  val queuedBooks: StateFlow<List<String>> get() = queuedIds

  fun running(): List<String> = queuedIds.value

  private fun voicesFile(documentId: String) = File(context.filesDir, "read-along/$documentId/voices.json")

  private fun recordVoice(
    documentId: String,
    index: Int,
    voice: SavedVoice,
  ) {
    val updated = chapterVoices(documentId) + (index to ChapterVoice(voice.key, voice.name, voice.detail, System.currentTimeMillis()))
    voicesFile(documentId).apply { parentFile?.mkdirs() }.writeText(json.encodeToString(VOICES_SERIALIZER, updated))
  }

  /**
   * The scanner reads no author or narrator from generated audio, so Raven sets them: the
   * book's author, and the voice (or voices) that read it as the narrator.
   */
  private fun tagAudiobook(
    document: SourceDocument,
    folderUri: String,
  ) {
    scope.launch {
      val bookId = voice.core.data.BookId(folderUri)
      repeat(60) {
        if (bookRepository.get(bookId) != null) {
          val narrators = chapterVoices(document.id).values.map { it.voiceName }.distinct().joinToString(", ")
          bookRepository.updateBook(bookId) { content ->
            content.copy(
              name = document.title,
              author = document.author ?: content.author,
              narrator = narrators.ifBlank { content.narrator },
            )
          }
          return@launch
        }
        delay(500)
      }
    }
  }

  /** Queues [chapterIndices] of [document]. Chapters already queued for this book stay where they are. */
  fun convert(
    document: SourceDocument,
    chapterIndices: List<Int>,
    voice: SavedVoice,
  ) {
    Timing.mark("convert.tap chapters=${chapterIndices.size} voice=${voice.key}")
    val titles = cachedTitles(document)
    synchronized(lock) {
      val queue = queues.getOrPut(document.id) { BookQueue(document) }
      val alreadyQueued = queue.pending.map { it.index }.toSet() + listOfNotNull(queue.current?.index)
      chapterIndices.distinct().sorted().filter { it !in alreadyQueued }.forEach { index ->
        queue.pending += ChapterTask(index, titles?.getOrNull(index) ?: "Chapter ${index + 1}", voice)
      }
      queuedIds.value = queues.keys.toList()
      publish(queue)
      saveQueue()
      if (worker?.isActive != true) {
        worker = scope.launch { runQueue() }
        ConversionService.start(context)
      }
    }
    if (titles == null) {
      scope.launch {
        val loaded = runCatching { chapterTitles(document) }.getOrNull() ?: return@launch
        synchronized(lock) {
          val queue = queues[document.id] ?: return@launch
          val renamed = queue.pending.map { it.copy(title = loaded.getOrNull(it.index) ?: it.title) }
          queue.pending.clear()
          queue.pending.addAll(renamed)
          queue.current = queue.current?.let { it.copy(title = loaded.getOrNull(it.index) ?: it.title) }
          publish(queue)
        }
      }
    }
  }

  /** Stops one chapter. If it is being made, the next chapter in the queue starts. */
  fun cancelChapter(
    documentId: String,
    index: Int,
  ) {
    synchronized(lock) {
      val queue = queues[documentId] ?: return
      if (queue.current?.index == index) {
        chapterJob?.cancel()
      } else {
        queue.pending.removeAll { it.index == index }
        saveQueue()
        if (queue.pending.isEmpty() && queue.current == null) {
          queues.remove(documentId)
          mutableState(documentId).value = ConversionState.Idle
          publishAll()
        } else {
          publish(queue)
        }
      }
    }
  }

  /** Stops every queued chapter of a book. Chapters already made stay in the library. */
  fun cancel(documentId: String) {
    synchronized(lock) {
      val queue = queues.remove(documentId) ?: return
      queue.pending.clear()
      if (queue.current != null) chapterJob?.cancel()
      mutableState(documentId).value = ConversionState.Idle
      publishAll()
      saveQueue()
    }
    // Chapters finished before the stop may have missed a scan that was already running.
    mediaScanTrigger.scan(restartIfScanning = true)
  }

  /** Stops a conversion and takes it off the list. Chapters already made stay in the library. */
  fun remove(documentId: String) {
    cancel(documentId)
    scope.launch { dao.deleteConversions(documentId) }
  }

  private suspend fun runQueue() {
    while (true) {
      val next = synchronized(lock) {
        val queue = queues.values.firstOrNull { it.pending.isNotEmpty() }
        if (queue == null) {
          worker = null
          activeBookId = null
          queuedIds.value = emptyList()
          saveQueue()
          ConversionService.stop(context)
          return
        }
        val task = queue.pending.removeFirst()
        queue.current = task
        queue.progress = 0f
        queue.currentCharactersLeft = synchronized(lengthCache) { lengthCache["${queue.document.id}:${task.index}"] } ?: 0L
        activeBookId = queue.document.id
        publishAll()
        saveQueue()
        queue to task
      }
      val (queue, task) = next
      val job = scope.launch { makeChapter(queue, task) }
      synchronized(lock) { chapterJob = job }
      job.join()
      synchronized(lock) {
        chapterJob = null
        queue.current = null
        val failed = mutableState(queue.document.id).value is ConversionState.Failed
        when {
          failed -> queues.remove(queue.document.id)
          queues[queue.document.id] !== queue -> Unit
          queue.pending.isEmpty() -> {
            queues.remove(queue.document.id)
            mutableState(queue.document.id).value = audiobookFolderUri(queue.document)
              ?.takeIf { queue.finished > 0 }
              ?.let { ConversionState.Done(it) }
              ?: ConversionState.Idle
          }
        }
        publishAll()
        saveQueue()
      }
    }
  }

  private suspend fun makeChapter(
    queue: BookQueue,
    task: ChapterTask,
  ) {
    val document = queue.document
    val voice = task.voice
    try {
      if (!synthesizerFactory.isInstalled(voice)) {
        throw VoiceUnavailableException(
          "The model for ${voice.name} is not downloaded. Download it in Voices, then try again.",
        )
      }
      val text = chapterTexts(document, textFor = setOf(task.index)).getOrNull(task.index)?.second.orEmpty()
      if (text.isBlank()) {
        Logger.w("Chapter ${task.index + 1} has no text to read")
        return
      }
      synchronized(lengthCache) { lengthCache["${document.id}:${task.index}"] = text.length.toLong() }
      synchronized(lock) { queue.currentCharactersLeft = text.length.toLong() }
      val folder = folderFor(document).apply { mkdirs() }
      val cover = File(folder, "cover.jpg")
      if (!cover.exists()) writeSquareCover(document, cover)
      val speed = speedOf(voice.modelId)
      val segments = engines.use(voice) { synthesizer ->
        coroutineContext.ensureActive()
        // The new audio goes to a hidden file first. The old chapter stays playable until the
        // new one is complete, so stopping a re-conversion never loses the chapter.
        val partial = File(folder, ".%03d.partial".format(task.index + 1))
        val segments = recordChapter(
          synthesizer,
          text,
          partial,
          onChunk = { characters, millis ->
            speed.record(characters, millis)
            synchronized(lock) { queue.currentCharactersLeft = (queue.currentCharactersLeft - characters).coerceAtLeast(0) }
          },
        ) { progress ->
          synchronized(lock) {
            queue.progress = progress
            publish(queue)
          }
        }
        // The library shows a chapter's tagged title; without one it shows "005 Chapter 5".
        if (!runCatching { Mp4Title.write(partial, task.title) }.getOrDefault(false)) Logger.w("Chapter ${task.index + 1} has no title tag")
        folder.listFiles()?.filter { it.name.startsWith("%03d ".format(task.index + 1)) }?.forEach { it.delete() }
        check(partial.renameTo(File(folder, "%03d %s.m4a".format(task.index + 1, safeName(task.title))))) { "Could not save the chapter." }
        segments
      }
      segmentsFile(document, task.index).apply { parentFile?.mkdirs() }
        .writeText(json.encodeToString(ListSerializer(SpokenSegment.serializer()), segments))
      recordVoice(document.id, task.index, voice)
      val firstOfRun = synchronized(lock) {
        queue.finished++
        queue.finished == 1
      }
      Timing.mark("convert.chapter_done characters=${text.length} speed=${speed.charactersPerSecond.roundToInt()}cps")
      val existing = dao.conversion(document.id)
      dao.putConversion(
        AudiobookConversion(
          id = document.id,
          documentId = document.id,
          audiobookFolderUri = Uri.fromFile(folder).toString(),
          chapterIndices = ((existing?.chapterIndices?.split(',')?.mapNotNull { it.toIntOrNull() } ?: emptyList()) + task.index)
            .distinct().sorted().joinToString(","),
          voiceName = voice.key,
          status = "done",
          completedChapters = (existing?.completedChapters ?: 0) + 1,
          totalChapters = document.chapterCount,
          createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        ),
      )
      dao.putMembership(LibraryMembership(document.id, Libraries.AUDIOBOOK, System.currentTimeMillis()))
      registerLibraryRoot()
      // A restarted scan competes with the voice for the CPU. The first chapter must show at once
      // and the last must be complete; chapters between join a scan already running.
      val lastOfRun = synchronized(lock) { queue.pending.isEmpty() }
      mediaScanTrigger.scan(restartIfScanning = firstOfRun || lastOfRun)
      tagAudiobook(document, Uri.fromFile(folder).toString())
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.w(e, "Audiobook conversion failed")
      synchronized(lock) { queue.pending.clear() }
      mutableState(document.id).value = ConversionState.Failed(e.message ?: "Making the audiobook failed.")
    }
  }

  /** Publishes the state of every queued book. Call with [lock] held. */
  private fun publishAll() {
    queuedIds.value = queues.keys.toList()
    queues.values.forEach { publish(it) }
  }

  /** Call with [lock] held. */
  private fun publish(queue: BookQueue) {
    val waiting = queue.current == null && activeBookId != null && activeBookId != queue.document.id
    val state = ConversionState.Running(
      current = queue.current,
      chapterProgress = queue.progress,
      pending = queue.pending.toList(),
      finished = queue.finished,
      waiting = waiting,
      secondsLeft = secondsLeft(queue),
    )
    mutableState(queue.document.id).value = state
    notifyProgress(queue, state)
  }

  private fun secondsLeft(queue: BookQueue): Long? {
    val voice = (queue.current ?: queue.pending.firstOrNull())?.voice ?: return null
    val pendingCharacters = queue.pending.sumOf { synchronized(lengthCache) { lengthCache["${queue.document.id}:${it.index}"] } ?: return null }
    val ahead = queues.values.takeWhile { it !== queue }.sumOf { other ->
      other.currentCharactersLeft + other.pending.sumOf { synchronized(lengthCache) { lengthCache["${other.document.id}:${it.index}"] } ?: 0L }
    }
    return speedOf(voice.modelId).secondsFor(queue.currentCharactersLeft + pendingCharacters + ahead)
  }

  /** The notification follows the chapter being made, at most once a second. */
  private fun notifyProgress(
    queue: BookQueue,
    state: ConversionState.Running,
  ) {
    val current = state.current ?: return
    val now = SystemClock.elapsedRealtime()
    if (now - lastNotified < 1_000 && state.chapterProgress > 0f) return
    lastNotified = now
    val queued = queues.values.sumOf { it.pending.size }
    ConversionService.update(
      context,
      title = queue.document.title,
      text = current.title + if (queued > 0) " · $queued more queued" else "",
      progress = state.chapterProgress,
    )
  }

  /**
   * Generated audiobooks live in one app folder, added to the library once as a root, so every
   * new book appears with the next scan. Waits until the folder list includes it, because
   * saving the folder finishes in the background.
   */
  private suspend fun registerLibraryRoot() {
    val root = Uri.fromFile(libraryRoot.apply { mkdirs() })
    fun registered(map: Map<FolderType, List<voice.core.data.folders.DocumentFileWithUri>>) = map[FolderType.Root].orEmpty().any { it.uri == root }
    if (registered(audiobookFolders.all().first())) return
    audiobookFolders.add(root, FolderType.Root)
    repeat(50) {
      if (registered(audiobookFolders.all().first())) return
      delay(100)
    }
  }

  private suspend fun recordChapter(
    synthesizer: Synthesizer,
    text: String,
    output: File,
    onChunk: (characters: Int, millis: Long) -> Unit,
    onProgress: (Float) -> Unit,
  ): List<SpokenSegment> {
    val segments = mutableListOf<SpokenSegment>()
    val chunks = speechChunks(text, synthesizer.maxChunkLength)
    var writtenSamples = 0L
    var saved = false
    try {
      AacEncoder(synthesizer.sampleRate, output).use { encoder ->
        spokenInOrder(synthesizer, chunks) { index, samples, spokeMs ->
          val chunk = chunks[index]
          if (index == 0) Timing.mark("convert.first_audio took=${spokeMs}ms lanes=${synthesizer.lanes}")
          val startMs = writtenSamples * 1000 / synthesizer.sampleRate
          val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
          samples.forEach { bytes.putShort((it.coerceIn(-1f, 1f) * 32767).roundToInt().toShort()) }
          encoder.write(bytes.array())
          writtenSamples += samples.size
          segments += SpokenSegment(startMs, writtenSamples * 1000 / synthesizer.sampleRate, chunk)
          onChunk(chunk.length, spokeMs)
          onProgress((index + 1f) / chunks.size)
        }
        require(writtenSamples > 0) { "The voice produced no audio." }
        Timing.measure("convert.finish audio=${writtenSamples * 1000 / synthesizer.sampleRate}ms") { encoder.finish() }
        saved = true
      }
    } finally {
      // A stopped or failed chapter must not leave a half-written file that looks like audio.
      if (!saved) output.delete()
    }
    return segments
  }

  /**
   * Speaks [chunks] on every lane of [synthesizer] at once and hands the audio over in order.
   * Lane n reads chunks n, n + lanes, and so on, so the next chunk is always on its way. The
   * time passed to [onSpoken] is the wait since the previous chunk, so speed estimates count
   * the lanes working together.
   */
  private suspend fun spokenInOrder(
    synthesizer: Synthesizer,
    chunks: List<String>,
    onSpoken: suspend (index: Int, samples: FloatArray, millis: Long) -> Unit,
  ) = kotlinx.coroutines.coroutineScope {
    val lanes = synthesizer.lanes.coerceIn(1, chunks.size.coerceAtLeast(1))
    val results = List(lanes) { kotlinx.coroutines.channels.Channel<FloatArray>(capacity = 1) }
    results.forEachIndexed { lane, channel ->
      launch(Dispatchers.Default) {
        for (index in lane until chunks.size step lanes) channel.send(synthesizer.speakOn(lane, chunks[index]))
        channel.close()
      }
    }
    var last = SystemClock.elapsedRealtime()
    for (index in chunks.indices) {
      val samples = results[index % lanes].receive()
      val now = SystemClock.elapsedRealtime()
      onSpoken(index, samples, now - last)
      last = now
    }
  }

  /** Audiobook art is square. The book's portrait cover sits on a blurred copy of itself. */
  private fun writeSquareCover(
    document: SourceDocument,
    target: File,
  ) {
    val size = 1000
    val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(square)
    val cover = document.coverPath?.let { BitmapFactory.decodeFile(it) }
    if (cover != null) {
      val small = Bitmap.createScaledBitmap(cover, 24, 24, true)
      canvas.drawBitmap(small, null, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
      canvas.drawColor(Color.argb(70, 0, 0, 0))
      val scale = minOf(size * 0.86f / cover.height, size * 0.86f / cover.width)
      val width = cover.width * scale
      val height = cover.height * scale
      val left = (size - width) / 2
      val top = (size - height) / 2
      canvas.drawBitmap(cover, null, RectF(left, top, left + width, top + height), Paint(Paint.FILTER_BITMAP_FLAG))
    } else {
      val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, size.toFloat(), Color.rgb(61, 90, 128), Color.rgb(41, 50, 65), Shader.TileMode.CLAMP)
      }
      canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
      val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 72f
        isFakeBoldText = true
      }
      val layout = StaticLayout.Builder.obtain(document.title, 0, document.title.length, textPaint, size - 160)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setMaxLines(6)
        .build()
      canvas.translate(80f, (size - layout.height) / 2f)
      layout.draw(canvas)
    }
    target.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    square.recycle()
  }

  private fun folderFor(document: SourceDocument): File =
    File(libraryRoot, "%s [%s]".format(safeName(document.title), document.id.take(6)))

  private fun segmentsFile(
    document: SourceDocument,
    index: Int,
  ): File = File(context.filesDir, "read-along/${document.id}/$index.json")

  /**
   * Chapter titles in reading order, with plain text for the chapters in [textFor] and empty
   * text for the rest. PDF pages are grouped ten to a section.
   */
  private suspend fun chapterTexts(
    document: SourceDocument,
    textFor: Set<Int>,
  ): List<Pair<String, String>> = withContext(Dispatchers.IO) {
    if (document.format == DocumentFormat.PDF.name) {
      val pages = document.chapterCount
      val sections = (0 until pages step PDF_PAGES_PER_SECTION).map { start ->
        val end = minOf(start + PDF_PAGES_PER_SECTION, pages)
        "Pages ${start + 1}–$end" to (start until end)
      }
      if (textFor.isEmpty()) return@withContext sections.map { it.first to "" }
      repository.openPdf(document)?.use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
          sections.mapIndexed { index, (title, range) ->
            title to if (index in textFor) range.joinToString("\n\n") { pdfPageText(renderer, it) } else ""
          }
        }
      } ?: emptyList()
    } else {
      val manifest = repository.manifest(document) ?: return@withContext emptyList()
      val book = if (textFor.isEmpty()) null else repository.openBook(document)
      manifest.chapters.mapIndexed { index, chapter ->
        val text = if (book != null && index in textFor) htmlToSpeechText(book.chapterHtml(chapter.file)) else ""
        chapter.title to text
      }
    }
  }

  private fun pdfPageText(
    renderer: PdfRenderer,
    index: Int,
  ): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      throw IllegalStateException("Reading text from PDF files needs Android 15 or newer.")
    }
    return renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
  }

  private fun safeName(text: String): String = text.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifBlank { "Book" }


  /**
   * This phone's speed with one voice model, in characters a second. It starts from a typical
   * speed and follows the time each piece of text takes to speak, so loading the model and
   * saving the audio do not count.
   */
  internal class SpeedMeter(private val typicalCharactersPerSecond: Double) {
    // Older pieces count less. Each piece counts by its length, so a short title, which costs
    // the same fixed time as a sentence, does not drag the speed down.
    private var characters = 0.0
    private var millis = 0.0

    @Synchronized
    fun record(
      characters: Int,
      millis: Long,
    ) {
      if (characters <= 0 || millis <= 0) return
      this.characters = this.characters * DECAY + characters
      this.millis = this.millis * DECAY + millis
    }

    val charactersPerSecond: Double
      @Synchronized get() = if (characters < MIN_CHARACTERS) typicalCharactersPerSecond else characters * 1000 / millis

    private companion object {
      const val DECAY = 0.9
      const val MIN_CHARACTERS = 300.0
    }

    fun secondsFor(characters: Long): Long = (characters / charactersPerSecond).toLong()
  }

  internal companion object {
    private val VOICES_SERIALIZER = kotlinx.serialization.builtins.MapSerializer(
      Int.serializer(),
      ChapterVoice.serializer(),
    )

    const val PDF_PAGES_PER_SECTION = 10

    // The head holds the file's <title>, which is not on the page and must not be read aloud.
    fun htmlToSpeechText(html: String): String = html
      .replace(Regex("<head\\b.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
      .replace(Regex("<(script|style|title)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
      .replace(Regex("</(p|h[1-6]|li|div|br)>|<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("<[^>]+>"), " ")
      .let(EpubChapters::decodeEntities)
      .lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
      .joinToString("\n")

    /** Splits text at sentence ends so each piece fits the engine's input limit. */
    fun speechChunks(
      text: String,
      maxLength: Int,
    ): List<String> {
      val chunks = mutableListOf<String>()
      val current = StringBuilder()
      Regex("[^.!?\n]+[.!?]*\\s*|\n").findAll(text).map { it.value }.forEach { sentence ->
        if (current.length + sentence.length > maxLength && current.isNotEmpty()) {
          chunks += current.toString().trim()
          current.clear()
        }
        if (sentence.length > maxLength) {
          sentence.chunked(maxLength).forEach { chunks += it }
        } else {
          current.append(sentence)
        }
      }
      if (current.isNotBlank()) chunks += current.toString().trim()
      return chunks.filter { it.isNotBlank() }
    }
  }
}
