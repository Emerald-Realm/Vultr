package voice.features.ebook.voices

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * Piper voices, run by sherpa-onnx. Only voices whose training data allows any use are offered
 * (see docs/tts-model-research.md). Files come from the sherpa-onnx copies on Hugging Face,
 * because those carry the metadata sherpa-onnx needs. Sizes and SHA-256 values are the
 * repositories' LFS records, read on 2026-11-29.
 */
internal class PiperModel(
  val model: TtsModel,
  val onnxFile: String,
  val voices: List<CatalogVoice>,
)

private const val SHERPA_HF = "https://huggingface.co/csukuangfj"

private fun piper(
  id: String,
  name: String,
  repo: String,
  licence: String,
  onnxSize: Long,
  onnxSha: String,
  tokensSha: String,
  tokensSize: Long,
  voices: List<CatalogVoice>,
): PiperModel {
  val onnx = "$repo.onnx"
  return PiperModel(
    model = TtsModel(
      id = id,
      engine = TtsEngine.Piper,
      name = name,
      provider = "Piper, run by sherpa-onnx",
      language = "English",
      licence = licence,
      files = listOf(
        ModelFile("$SHERPA_HF/vits-piper-$repo/resolve/main/$onnx", onnx, onnxSize, onnxSha),
        ModelFile("$SHERPA_HF/vits-piper-$repo/resolve/main/tokens.txt", "tokens.txt", tokensSize, tokensSha),
      ),
      installedSizeBytes = onnxSize + tokensSize,
      runtime = "sherpa-onnx 1.13.8",
    ),
    onnxFile = onnx,
    voices = voices,
  )
}

private fun voice(
  modelId: String,
  voiceId: String,
  name: String,
  accent: String,
  gender: String,
  description: String,
) = CatalogVoice(modelId, voiceId, name, accent, gender, description)

private const val BRYCE = "piper-bryce-medium"
private const val CORI = "piper-cori-medium"
private const val LIBRITTS = "piper-libritts-r-medium"

private const val TOKENS_SHA = "ef3a7e4a8d1af0c9d4dc45aaae1a6242ebe24a7ed6f3d025a49eb29682784c6d"

internal val PIPER_MODELS: List<PiperModel> = listOf(
  piper(
    id = BRYCE,
    name = "Piper Bryce",
    repo = "en_US-bryce-medium",
    licence = "Public domain voice data, MIT model",
    onnxSize = 63_531_507,
    onnxSha = "f9ad3c773102fc27b13f48e5a743bbc75de6036b07dfb8a5c84ec2cc24153a28",
    tokensSha = TOKENS_SHA,
    tokensSize = 940,
    voices = listOf(voice(BRYCE, "0", "Bryce", "American", "male", "A calm, steady American man. Fast to make.")),
  ),
  piper(
    id = CORI,
    name = "Piper Cori",
    repo = "en_GB-cori-medium",
    licence = "CC BY 4.0. Voice data by Cori Samuel (LibriVox), model by Piper",
    onnxSize = 63_531_507,
    onnxSha = "8b0d3cdd77f2878e0aa2048103eabb4d01b334783f99629f042bcf703aeba487",
    tokensSha = TOKENS_SHA,
    tokensSize = 940,
    voices = listOf(voice(CORI, "0", "Cori", "British", "female", "A clear British woman. Fast to make.")),
  ),
  piper(
    id = LIBRITTS,
    name = "Piper LibriTTS-R",
    repo = "en_US-libritts_r-medium",
    licence = "CC BY 4.0. Voice data from LibriTTS-R (Google, LibriVox readers), model by Piper",
    onnxSize = 78_581_047,
    onnxSha = "acd9425049d887a4d04681010c3b2ed143898b824e5bc1f2ef6ddaee4b11ad0e",
    tokensSha = "620e1aecf1a68fea3ba5850d137b0138fa2037c9b372dad13b95a2a215d0849a",
    tokensSize = 954,
    // Six of the 904 readers, three higher and three lower voices. One download holds all six.
    voices = listOf(
      voice(LIBRITTS, "10", "Ava", "American", "female", "LibriTTS-R reader 3615. Fast to make."),
      voice(LIBRITTS, "20", "Nora", "American", "female", "LibriTTS-R reader 4356. Fast to make."),
      voice(LIBRITTS, "30", "Lena", "American", "female", "LibriTTS-R reader 64. Fast to make."),
      voice(LIBRITTS, "3", "Owen", "American", "male", "LibriTTS-R reader 6701. Fast to make."),
      voice(LIBRITTS, "7", "Ezra", "American", "male", "LibriTTS-R reader 1638. Fast to make."),
      voice(LIBRITTS, "22", "Cole", "American", "male", "LibriTTS-R reader 8498. Fast to make."),
    ),
  ),
)

internal val PIPER_MODEL_IDS: Set<String> = PIPER_MODELS.map { it.model.id }.toSet()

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
