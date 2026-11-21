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
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

sealed interface ConversionState {
  data object Idle : ConversionState

  data class Running(
    val chapter: Int,
    val totalChapters: Int,
    val chapterTitle: String,
    /** Progress inside the current chapter, 0 to 1. */
    val chapterProgress: Float,
  ) : ConversionState

  data class Done(val audiobookFolderUri: String) : ConversionState

  data class Failed(val message: String) : ConversionState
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
  private val bookRepository: voice.core.data.repo.BookRepository,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val states = mutableMapOf<String, MutableStateFlow<ConversionState>>()
  private val jobs = mutableMapOf<String, Job>()
  private val json = Json { ignoreUnknownKeys = true }

  val libraryRoot: File get() = File(context.filesDir, "generated-audiobooks")

  fun allConversions(): Flow<List<AudiobookConversion>> = dao.allConversions()

  fun state(documentId: String): StateFlow<ConversionState> = synchronized(states) {
    states.getOrPut(documentId) { MutableStateFlow(ConversionState.Idle) }
  }

  private fun mutableState(documentId: String) = state(documentId) as MutableStateFlow<ConversionState>

  suspend fun chapterTitles(document: SourceDocument): List<String> = chapterTexts(document, titlesOnly = true).map { it.first }

  /** Text of one chapter, for a preview with the listener's own book. */
  suspend fun chapterText(
    document: SourceDocument,
    index: Int,
  ): String = chapterTexts(document, titlesOnly = false).getOrNull(index)?.second.orEmpty()

  /** Chapter indexes that already have audio, read from the audiobook folder. */
  fun convertedChapters(document: SourceDocument): Set<Int> = audiobookFolder(document)?.listFiles().orEmpty()
    .mapNotNull { file -> file.name.takeIf { it.endsWith(".m4a") }?.take(3)?.toIntOrNull()?.minus(1) }
    .toSet()

  /** The folder of this book's audiobook, or null before the first chapter is made. */
  fun audiobookFolder(document: SourceDocument): File? = folderFor(document).takeIf { it.isDirectory }

  fun audiobookFolderUri(document: SourceDocument): String? = audiobookFolder(document)?.let { Uri.fromFile(it).toString() }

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

  /** Books with a conversion running now. */
  fun running(): List<String> = synchronized(states) { states.filterValues { it.value is ConversionState.Running }.keys.toList() }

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

  fun cancel(documentId: String) {
    jobs.remove(documentId)?.cancel()
    mutableState(documentId).value = ConversionState.Idle
  }

  fun convert(
    document: SourceDocument,
    chapterIndices: List<Int>,
    voice: SavedVoice,
  ) {
    jobs[document.id]?.cancel()
    jobs[document.id] = scope.launch {
      try {
        val all = chapterTexts(document, titlesOnly = false)
        val chapters = chapterIndices.sorted().mapNotNull { index -> all.getOrNull(index)?.let { index to it } }
          .filter { (_, chapter) -> chapter.second.isNotBlank() }
        require(chapters.isNotEmpty()) { "The chosen chapters have no text to read." }
        val folder = folderFor(document).apply { mkdirs() }
        writeSquareCover(document, File(folder, "cover.jpg"))
        val existing = dao.conversion(document.id)
        var record = AudiobookConversion(
          id = document.id,
          documentId = document.id,
          audiobookFolderUri = Uri.fromFile(folder).toString(),
          chapterIndices = ((existing?.chapterIndices?.split(',')?.mapNotNull { it.toIntOrNull() } ?: emptyList()) + chapterIndices)
            .distinct().sorted().joinToString(","),
          voiceName = voice.key,
          status = "running",
          completedChapters = 0,
          totalChapters = chapters.size,
          createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )
        dao.putConversion(record)
        synthesizerFactory.open(voice).use { synthesizer ->
          chapters.forEachIndexed { position, (index, chapter) ->
            coroutineContext.ensureActive()
            val (title, text) = chapter
            mutableState(document.id).value = ConversionState.Running(position + 1, chapters.size, title, 0f)
            folder.listFiles()?.filter { it.name.startsWith("%03d ".format(index + 1)) }?.forEach { it.delete() }
            val output = File(folder, "%03d %s.m4a".format(index + 1, safeName(title)))
            val segments = recordChapter(synthesizer, text, output) { progress ->
              mutableState(document.id).value = ConversionState.Running(position + 1, chapters.size, title, progress)
            }
            segmentsFile(document, index).apply { parentFile?.mkdirs() }
              .writeText(json.encodeToString(ListSerializer(SpokenSegment.serializer()), segments))
            recordVoice(document.id, index, voice)
            // Each finished chapter is usable at once, even if the job stops later.
            record = record.copy(completedChapters = position + 1, status = "done")
            dao.putConversion(record)
            dao.putMembership(LibraryMembership(document.id, Libraries.AUDIOBOOK, System.currentTimeMillis()))
            registerLibraryRoot()
            mediaScanTrigger.scan(restartIfScanning = true)
            tagAudiobook(document, Uri.fromFile(folder).toString())
          }
        }
        mutableState(document.id).value = ConversionState.Done(Uri.fromFile(folder).toString())
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Audiobook conversion failed")
        mutableState(document.id).value = ConversionState.Failed(e.message ?: "Making the audiobook failed.")
      }
    }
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
    onProgress: (Float) -> Unit,
  ): List<SpokenSegment> {
    val pcm = File(context.cacheDir, "tts/chapter.pcm").apply { parentFile?.mkdirs() }
    val segments = mutableListOf<SpokenSegment>()
    val chunks = speechChunks(text, synthesizer.maxChunkLength)
    var writtenSamples = 0L
    RandomAccessFile(pcm, "rw").use { out ->
      out.setLength(0)
      chunks.forEachIndexed { index, chunk ->
        coroutineContext.ensureActive()
        val samples = synthesizer.speak(chunk)
        val startMs = writtenSamples * 1000 / synthesizer.sampleRate
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putShort((it.coerceIn(-1f, 1f) * 32767).roundToInt().toShort()) }
        out.write(bytes.array())
        writtenSamples += samples.size
        segments += SpokenSegment(startMs, writtenSamples * 1000 / synthesizer.sampleRate, chunk)
        onProgress((index + 1f) / chunks.size)
      }
    }
    require(writtenSamples > 0) { "The voice produced no audio." }
    AacEncoder.encode(pcm, synthesizer.sampleRate, 1, output)
    pcm.delete()
    return segments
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

  /** Chapter titles and plain text, in reading order. PDF pages are grouped ten to a section. */
  private suspend fun chapterTexts(
    document: SourceDocument,
    titlesOnly: Boolean,
  ): List<Pair<String, String>> = withContext(Dispatchers.IO) {
    if (document.format == DocumentFormat.PDF.name) {
      val pages = document.chapterCount
      val sections = (0 until pages step PDF_PAGES_PER_SECTION).map { start ->
        val end = minOf(start + PDF_PAGES_PER_SECTION, pages)
        "Pages ${start + 1}–$end" to (start until end)
      }
      if (titlesOnly) return@withContext sections.map { it.first to "" }
      repository.openPdf(document)?.use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
          sections.map { (title, range) -> title to range.joinToString("\n\n") { pdfPageText(renderer, it) } }
        }
      } ?: emptyList()
    } else {
      val manifest = repository.manifest(document) ?: return@withContext emptyList()
      manifest.chapters.map { chapter ->
        val text = if (titlesOnly) "" else htmlToSpeechText(File(repository.workDir(document.id), chapter.file).readText())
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

  internal companion object {
    private val VOICES_SERIALIZER = kotlinx.serialization.builtins.MapSerializer(
      Int.serializer(),
      ChapterVoice.serializer(),
    )

    const val PDF_PAGES_PER_SECTION = 10

    fun htmlToSpeechText(html: String): String = html
      .replace(Regex("<(script|style)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
      .replace(Regex("</(p|h[1-6]|li|div|br)>|<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("<[^>]+>"), " ")
      .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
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
