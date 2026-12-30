package voice.features.ebook.captions

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Words that help a model spell the names in a book. */
internal data class CaptionHints(
  val title: String,
  val author: String?,
  val description: String?,
)

/**
 * The loaded speech model: Telegram's own library, called through JNA. libtinyasr.so was built from
 * its source, commit c2e03f2. Every call blocks and must come from one thread at a time.
 */
internal class TinyAsrEngine(
  dir: File,
  threads: Int,
) : AutoCloseable {

  private val error = ByteArray(300)
  private var models: Pointer? = lib.tinyasr_load_file(File(dir, "en.tzf").path, File(dir, "vad.onnx").path, error, error.size.toLong())
    ?: throw IllegalStateException("TinyASR did not start: ${Native.toString(error)}")

  init {
    lib.tinyasr_set_threads(models, threads)
  }

  /** Turns 16 kHz mono [samples] into words. The times count from the first sample. */
  fun transcribe(
    samples: FloatArray,
    hints: CaptionHints,
  ): List<CaptionWord> {
    val file = checkNotNull(lib.tinyasr_file_new(models, "en", BEAM, error, error.size.toLong())) { Native.toString(error) }
    try {
      lib.tinyasr_file_set_context(file, hints.title, hints.description, hints.author, 0f)
      lib.tinyasr_file_push(file, samples, samples.size.toLong())
      lib.tinyasr_file_finish(file)
      val words = mutableListOf<CaptionWord>()
      while (true) {
        val piece = lib.tinyasr_file_next(file) ?: break
        json.decodeFromString<List<TinyWord>>(piece).mapTo(words) { CaptionWord((it.start * 1000).toLong(), it.text.trim()) }
      }
      return words.filter { it.text.isNotEmpty() }
    } finally {
      lib.tinyasr_file_free(file)
    }
  }

  override fun close() {
    models?.let(lib::tinyasr_free)
    models = null
  }

  @Serializable
  private data class TinyWord(
    val text: String,
    val start: Double,
  )

  @Suppress("FunctionName")
  private interface Lib : Library {
    fun tinyasr_load_file(asr: String, vad: String, error: ByteArray, errorSize: Long): Pointer?
    fun tinyasr_free(models: Pointer)
    fun tinyasr_set_threads(models: Pointer?, threads: Int)
    fun tinyasr_file_new(models: Pointer?, language: String, beam: Int, error: ByteArray, errorSize: Long): Pointer?
    fun tinyasr_file_set_context(file: Pointer, title: String?, description: String?, caption: String?, score: Float)
    fun tinyasr_file_push(file: Pointer, pcm: FloatArray, count: Long)
    fun tinyasr_file_finish(file: Pointer)
    fun tinyasr_file_next(file: Pointer): String?
    fun tinyasr_file_free(file: Pointer)
  }

  companion object {
    const val SAMPLE_RATE = 16_000
    private const val BEAM = 4
    private val json = Json { ignoreUnknownKeys = true }
    private val lib: Lib = Native.load("tinyasr", Lib::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
  }
}
