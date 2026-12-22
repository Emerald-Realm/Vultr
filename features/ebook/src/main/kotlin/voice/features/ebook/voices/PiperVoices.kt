package voice.features.ebook.voices

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * One engine reads several pieces of text at once, one per processor core, up to four, each on
 * one thread. ONNX Runtime allows calls from many threads, and sherpa-onnx guards its
 * pronunciation step with a lock. Measured on the 4-core test emulator on 2026-11-29, Chapter 2
 * (25,042 characters, 20.4 minutes of audio, LibriTTS-R): 57 to 60 s with one engine on 4
 * lanes (550 MB), 56 s with 4 engines (1.36 GB), 66 to 73 s with 2 engines of 2 threads, and
 * 85 s with 2 lanes of 1 thread.
 */
internal class PiperSynthesizer private constructor(
  private val engines: List<OfflineTts>,
  override val lanes: Int,
  private var speaker: Int,
) : Synthesizer {

  override val sampleRate: Int = engines.first().sampleRate()
  override val maxChunkLength: Int = 400

  override fun useVoice(voiceId: String): Boolean {
    speaker = voiceId.toIntOrNull() ?: return false
    return true
  }

  override suspend fun speak(text: String): FloatArray = speakOn(0, text)

  override suspend fun speakOn(
    lane: Int,
    text: String,
  ): FloatArray {
    val audio = engines[lane % engines.size].generate(text, speaker, 1f).samples
    check(audio.isNotEmpty()) { "Piper returned no audio." }
    return audio
  }

  override fun close() = engines.forEach { it.release() }

  companion object {
    private const val THREADS_PER_LANE = 1
    private const val MAX_LANES = 4

    fun open(
      context: Context,
      dir: File,
      model: PiperModel,
      voiceId: String,
    ): PiperSynthesizer {
      val dataDir = EspeakData.install(context)
      val config = OfflineTtsConfig(
        model = OfflineTtsModelConfig(
          vits = OfflineTtsVitsModelConfig(
            model = File(dir, model.onnxFile).absolutePath,
            tokens = File(dir, "tokens.txt").absolutePath,
            dataDir = dataDir.absolutePath,
          ),
          numThreads = THREADS_PER_LANE,
          debug = false,
          provider = "cpu",
        ),
      )
      // A file named piper_lanes next to the models ("engines threads lanes") overrides this, for speed tests.
      val override = runCatching { File(dir.parentFile, "piper_lanes").readText().trim().split(" ").map { it.toInt() } }.getOrNull()
      val threads = override?.getOrNull(1)?.coerceIn(1, 8) ?: THREADS_PER_LANE
      val count = override?.getOrNull(0)?.coerceIn(1, 4) ?: 1
      val lanes = override?.getOrNull(2)?.coerceIn(1, 8) ?: Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_LANES)
      config.model.numThreads = threads
      voice.features.ebook.Timing.mark("piper.lanes engines=$count threads=$threads lanes=$lanes")
      val engines = mutableListOf<OfflineTts>()
      try {
        repeat(count) { engines += OfflineTts(assetManager = null, config = config) }
      } catch (e: Throwable) {
        engines.forEach { it.release() }
        if (e is LinkageError) throw VoiceUnavailableException("Piper's runtime is not included in this build of Raven.")
        throw VoiceUnavailableException("This Piper voice could not load. Remove it and download it again.")
      }
      return PiperSynthesizer(engines, lanes, voiceId.toIntOrNull() ?: 0)
    }
  }
}

/**
 * The pronunciation rules Piper needs, English only (0.8 MB instead of 19 MB). sherpa-onnx reads
 * them from a folder, so they are copied out of the app once per app version.
 */
private object EspeakData {
  private const val ASSET_DIR = "piper/espeak-ng-data"

  @Synchronized
  fun install(context: Context): File {
    val target = File(context.noBackupFilesDir, "espeak-ng-data")
    val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
    val marker = File(target, ".version")
    if (marker.exists() && marker.readText() == version) return target
    target.deleteRecursively()
    copy(context, ASSET_DIR, target)
    marker.writeText(version)
    return target
  }

  private fun copy(
    context: Context,
    asset: String,
    target: File,
  ) {
    val children = context.assets.list(asset).orEmpty()
    if (children.isEmpty()) {
      target.parentFile?.mkdirs()
      context.assets.open(asset).use { input -> target.outputStream().use { input.copyTo(it) } }
      return
    }
    target.mkdirs()
    children.forEach { copy(context, "$asset/$it", File(target, it)) }
  }
}
