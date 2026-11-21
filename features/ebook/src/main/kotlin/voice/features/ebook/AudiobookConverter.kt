package voice.features.ebook

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.EbookDao
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.LibraryMembership
import voice.core.data.ebook.SourceDocument
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.core.logging.api.Logger
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

data class ReaderVoice(
  val name: String,
  val label: String,
)

sealed interface ConversionState {
  data object Idle : ConversionState

  data class Running(
    val chapter: Int,
    val totalChapters: Int,
    val chapterTitle: String,
  ) : ConversionState

  data class Done(val audiobookFolderUri: String) : ConversionState

  data class Failed(val message: String) : ConversionState
}

/**
 * Makes an audiobook from a document with the device's own text-to-speech voices. Voices that
 * need a network connection are left out, so the text stays on the device.
 */
@SingleIn(AppScope::class)
@Inject
class AudiobookConverter(
  private val context: Context,
  private val repository: EbookRepository,
  private val dao: EbookDao,
  private val audiobookFolders: AudiobookFolders,
  private val mediaScanTrigger: MediaScanTrigger,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val states = mutableMapOf<String, MutableStateFlow<ConversionState>>()
  private val jobs = mutableMapOf<String, Job>()
  private var sampleEngine: TextToSpeech? = null

  fun allConversions(): kotlinx.coroutines.flow.Flow<List<AudiobookConversion>> = dao.allConversions()

  fun state(documentId: String): StateFlow<ConversionState> = synchronized(states) {
    states.getOrPut(documentId) { MutableStateFlow(ConversionState.Idle) }
  }

  private fun mutableState(documentId: String) = state(documentId) as MutableStateFlow<ConversionState>

  suspend fun voices(): List<ReaderVoice> = withEngine { engine ->
    engine.voices.orEmpty()
      .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
      .sortedWith(compareBy({ it.locale.displayName }, { it.quality * -1 }))
      .map { ReaderVoice(it.name, "${it.locale.displayName} · ${qualityLabel(it)}") }
  }

  suspend fun chapterTitles(document: SourceDocument): List<String> = chapterTexts(document, titlesOnly = true).map { it.first }

  fun playSample(voiceName: String?) {
    sampleEngine?.shutdown()
    sampleEngine = TextToSpeech(context) { status ->
      val engine = sampleEngine ?: return@TextToSpeech
      if (status == TextToSpeech.SUCCESS) {
        engine.voices?.firstOrNull { it.name == voiceName }?.let { engine.voice = it }
        engine.speak("This is how your audiobook will sound with this voice.", TextToSpeech.QUEUE_FLUSH, null, "sample")
      }
    }
  }

  fun stopSample() {
    sampleEngine?.stop()
  }

  fun cancel(documentId: String) {
    jobs.remove(documentId)?.cancel()
    mutableState(documentId).value = ConversionState.Idle
  }

  fun convert(
    document: SourceDocument,
    chapterIndices: List<Int>?,
    voiceName: String?,
  ) {
    jobs[document.id]?.cancel()
    jobs[document.id] = scope.launch {
      val conversionId = UUID.randomUUID().toString()
      val folder = File(context.filesDir, "generated-audiobooks/${safeName(document.title)}-${conversionId.take(8)}").apply { mkdirs() }
      val folderUri = Uri.fromFile(folder).toString()
      try {
        val chapters = chapterTexts(document, titlesOnly = false)
          .withIndex()
          .filter { chapterIndices == null || it.index in chapterIndices }
          .map { it.value }
          .filter { it.second.isNotBlank() }
        require(chapters.isNotEmpty()) { "The selected chapters have no text to read." }
        var conversion = AudiobookConversion(
          id = conversionId,
          documentId = document.id,
          audiobookFolderUri = folderUri,
          chapterIndices = chapterIndices?.joinToString(",") ?: "all",
          voiceName = voiceName,
          status = "running",
          completedChapters = 0,
          totalChapters = chapters.size,
          createdAt = System.currentTimeMillis(),
        )
        dao.putConversion(conversion)
        document.coverPath?.let { File(it) }?.takeIf { it.exists() }?.copyTo(File(folder, "cover.jpg"), overwrite = true)
        withEngine { engine ->
          engine.voices?.firstOrNull { it.name == voiceName }?.let { engine.voice = it }
          chapters.forEachIndexed { index, (title, text) ->
            coroutineContext.ensureActive()
            mutableState(document.id).value = ConversionState.Running(index + 1, chapters.size, title)
            val output = File(folder, "%03d - %s.m4a".format(index + 1, safeName(title)))
            synthesizeChapter(engine, text, output)
            conversion = conversion.copy(completedChapters = index + 1)
            dao.putConversion(conversion)
          }
        }
        dao.putConversion(conversion.copy(status = "done"))
        dao.putMembership(LibraryMembership(document.id, Libraries.AUDIOBOOK, System.currentTimeMillis()))
        audiobookFolders.add(Uri.fromFile(folder), FolderType.SingleFolder)
        mediaScanTrigger.scan()
        mutableState(document.id).value = ConversionState.Done(folderUri)
      } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) {
          folder.deleteRecursively()
          throw e
        }
        Logger.w(e, "Audiobook conversion failed")
        mutableState(document.id).value = ConversionState.Failed(e.message ?: "Conversion failed")
      }
    }
  }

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

  private suspend fun synthesizeChapter(
    engine: TextToSpeech,
    text: String,
    output: File,
  ) {
    val temp = File(context.cacheDir, "tts").apply { mkdirs() }
    val pcm = File(temp, "chapter.pcm")
    var sampleRate = 0
    var channels = 1
    RandomAccessFile(pcm, "rw").use { pcmOut ->
      pcmOut.setLength(0)
      speechChunks(text, TextToSpeech.getMaxSpeechInputLength() - 100).forEachIndexed { index, chunk ->
        coroutineContext.ensureActive()
        val wav = File(temp, "chunk.wav")
        synthesize(engine, chunk, wav, "chunk-$index")
        val audio = Wav.read(wav) ?: return@forEachIndexed
        sampleRate = audio.sampleRate
        channels = audio.channels
        pcmOut.write(audio.data)
      }
    }
    require(sampleRate > 0) { "The voice produced no audio." }
    AacEncoder.encode(pcm, sampleRate, channels, output)
    pcm.delete()
  }

  private suspend fun synthesize(
    engine: TextToSpeech,
    text: String,
    file: File,
    utteranceId: String,
  ) {
    val done = CompletableDeferred<Boolean>()
    engine.setOnUtteranceProgressListener(
      object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(id: String?) {
          if (id == utteranceId) done.complete(true)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) {
          if (id == utteranceId) done.complete(false)
        }

        override fun onError(
          id: String?,
          errorCode: Int,
        ) {
          if (id == utteranceId) done.complete(false)
        }
      },
    )
    val result = engine.synthesizeToFile(text, Bundle(), file, utteranceId)
    require(result == TextToSpeech.SUCCESS) { "The voice could not start." }
    require(done.await()) { "The voice stopped with an error." }
  }

  private suspend fun <T> withEngine(block: suspend (TextToSpeech) -> T): T {
    var engine: TextToSpeech? = null
    val ready = suspendCancellableCoroutine { continuation ->
      engine = TextToSpeech(context) { status -> continuation.resume(status == TextToSpeech.SUCCESS) }
    }
    val created = engine!!
    try {
      require(ready) { "No text-to-speech engine is available on this device." }
      return block(created)
    } finally {
      created.shutdown()
    }
  }

  private fun qualityLabel(voice: Voice): String = when {
    voice.quality >= Voice.QUALITY_VERY_HIGH -> "Very high quality"
    voice.quality >= Voice.QUALITY_HIGH -> "High quality"
    else -> "Standard"
  }

  private fun safeName(text: String): String = text.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().take(60).ifBlank { "Book" }

  internal companion object {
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

internal class Wav(
  val sampleRate: Int,
  val channels: Int,
  val data: ByteArray,
) {
  companion object {
    fun read(file: File): Wav? {
      val bytes = file.readBytes()
      if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF") return null
      val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
      var position = 12
      var sampleRate = 0
      var channels = 1
      while (position + 8 <= bytes.size) {
        val id = String(bytes, position, 4)
        val size = buffer.getInt(position + 4)
        val body = position + 8
        when (id) {
          "fmt " -> {
            channels = buffer.getShort(body + 2).toInt()
            sampleRate = buffer.getInt(body + 4)
          }
          "data" -> {
            val end = minOf(body + size.coerceAtLeast(0), bytes.size)
            return Wav(sampleRate, channels, bytes.copyOfRange(body, end))
          }
        }
        position = body + size + (size and 1)
      }
      return null
    }
  }
}

internal object AacEncoder {
  fun encode(
    pcm: File,
    sampleRate: Int,
    channels: Int,
    output: File,
  ) {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
    val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var track = -1
    val info = MediaCodec.BufferInfo()
    val bytesPerSecond = sampleRate * channels * 2L
    try {
      pcm.inputStream().buffered().use { input ->
        var inputDone = false
        var outputDone = false
        var consumed = 0L
        val chunk = ByteArray(8 * 1024)
        while (!outputDone) {
          if (!inputDone) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
              val buffer = codec.getInputBuffer(index)!!
              buffer.clear()
              val read = input.read(chunk, 0, minOf(chunk.size, buffer.remaining()))
              val timeUs = consumed * 1_000_000 / bytesPerSecond
              if (read <= 0) {
                codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              } else {
                buffer.put(chunk, 0, read)
                codec.queueInputBuffer(index, 0, read, timeUs, 0)
                consumed += read
              }
            }
          }
          val outIndex = codec.dequeueOutputBuffer(info, 10_000)
          when {
            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              track = muxer.addTrack(codec.outputFormat)
              muxer.start()
            }
            outIndex >= 0 -> {
              val encoded = codec.getOutputBuffer(outIndex)!!
              if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
              if (info.size > 0 && track >= 0) muxer.writeSampleData(track, encoded, info)
              codec.releaseOutputBuffer(outIndex, false)
              if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
          }
        }
      }
    } finally {
      codec.stop()
      codec.release()
      if (track >= 0) muxer.stop()
      muxer.release()
    }
  }
}
