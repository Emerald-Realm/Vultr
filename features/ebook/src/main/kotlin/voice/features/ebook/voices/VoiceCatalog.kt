package voice.features.ebook.voices

/**
 * The text-to-speech models Raven offers. Sizes, licences and checksums were checked against
 * the upstream repositories on 2026-11-21 (see docs/tts-model-research.md). A model is a
 * download; a voice is a profile inside a model. Voices of one model share its files.
 */
enum class TtsEngine {
  Kokoro,
  Phonon,
  Piper,
  System,
}

data class ModelFile(
  val url: String,
  /** Path inside the model folder. */
  val path: String,
  val sizeBytes: Long,
  val sha256: String?,
  /** A .tar.bz2 that is unpacked into the model folder after it is verified. */
  val unpack: Boolean = false,
)

data class TtsModel(
  val id: String,
  val engine: TtsEngine,
  val name: String,
  val provider: String,
  val language: String,
  val licence: String,
  val files: List<ModelFile>,
  val installedSizeBytes: Long,
  val runtime: String,
) {
  val downloadBytes: Long get() = files.sumOf { it.sizeBytes }
}

data class CatalogVoice(
  val modelId: String,
  val voiceId: String,
  val name: String,
  val accent: String,
  val gender: String,
  val description: String,
  /** A generic recording from the model's publisher, playable before the model is installed. */
  val sampleUrl: String?,
) {
  val key: String get() = "$modelId/$voiceId"
}

object VoiceCatalog {

  const val KOKORO = "kokoro-82m"
  const val PHONON = "phonon-31m-en"
  const val PIPER_LESSAC_HIGH = "piper-en_US-lessac-high"
  const val SYSTEM = "android-system"

  private const val HF = "https://huggingface.co"

  val models: List<TtsModel> = listOf(
    TtsModel(
      id = KOKORO,
      engine = TtsEngine.Kokoro,
      name = "Kokoro 82M",
      provider = "hexgrad · Google LiteRT community",
      language = "English (US and UK)",
      licence = "Apache 2.0",
      files = listOf(
        ModelFile(
          url = "$HF/litert-community/Kokoro-82M/resolve/main/kokoro_int8_fp16.litertlm",
          path = "kokoro_int8_fp16.litertlm",
          sizeBytes = 294_783_298,
          sha256 = "e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1",
        ),
      ),
      installedSizeBytes = 294_783_298,
      runtime = "LiteRT through MediaPipe",
    ),
    TtsModel(
      id = PHONON,
      engine = TtsEngine.Phonon,
      name = "Phonon 31M",
      provider = "Gradium",
      language = "English",
      licence = "Apache 2.0",
      files = listOf(
        ModelFile("$HF/gradium/phonon-31m-en/resolve/main/config.json", "config.json", 4_634, null),
        ModelFile("$HF/gradium/phonon-31m-en/resolve/main/tokenizer.json", "tokenizer.json", 277_967, null),
        ModelFile(
          "$HF/gradium/phonon-31m-en/resolve/main/model.q8.gguf",
          "model.q8.gguf",
          64_512_352,
          "a7d9aad2cd6dc66473f24a08bc6d2939030ef4d751ef82349361fbef3272dbae",
        ),
        ModelFile(
          "$HF/gradium/phonon-31m-en/resolve/main/default-voice.safetensors",
          "default-voice.safetensors",
          256_136,
          "dc537478eaadc1a5257fcda2e3501ab81e14c111a5d95a5838f350db2afd0f1a",
        ),
      ) + PHONON_ENGLISH_VOICES.map { voice ->
        ModelFile(
          "$HF/gradium/phonon-voices/resolve/main/voices/${voice.id}.safetensors",
          "voices/${voice.id}.safetensors",
          voice.sizeBytes,
          voice.sha256,
        )
      },
      installedSizeBytes = 64_512_352L + 277_967 + 4_634 + 256_136 + PHONON_ENGLISH_VOICES.sumOf { it.sizeBytes },
      runtime = "Phonon C library",
    ),
    TtsModel(
      id = PIPER_LESSAC_HIGH,
      engine = TtsEngine.Piper,
      name = "Piper · Lessac (high)",
      provider = "Rhasspy Piper, packaged by sherpa-onnx",
      language = "English (US)",
      licence = "MIT voice · Apache 2.0 runtime · GPL-3.0 espeak-ng data",
      files = listOf(
        ModelFile(
          url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-high.tar.bz2",
          path = "package.tar.bz2",
          sizeBytes = 115_545_841,
          sha256 = "8619d204c7005866fe4f420181dfa79622af6a6222389f0b0818d2af31e0db0e",
          unpack = true,
        ),
      ),
      installedSizeBytes = 131_893_134,
      runtime = "sherpa-onnx",
    ),
  )

  val voices: List<CatalogVoice> = listOf(
    kokoro("af_heart", "Heart", "American", "female", "$HF/hexgrad/Kokoro-82M/resolve/main/samples/af_heart_0.wav"),
    kokoro("af_bella", "Bella", "American", "female", null),
    kokoro("af_nicole", "Nicole", "American", "female", null),
    kokoro("bf_emma", "Emma", "British", "female", null),
    kokoro("am_michael", "Michael", "American", "male", null),
  ) + PHONON_ENGLISH_VOICES.map { voice ->
    CatalogVoice(
      modelId = PHONON,
      voiceId = voice.id,
      name = voice.name,
      accent = voice.accent,
      gender = voice.gender.orEmpty(),
      description = voice.description,
      sampleUrl = "$HF/gradium/phonon-voices/resolve/main/${voice.samplePath}",
    )
  } + CatalogVoice(
    modelId = PIPER_LESSAC_HIGH,
    voiceId = "0",
    name = "Lessac",
    accent = "American",
    gender = "",
    description = "",
    sampleUrl = "$HF/rhasspy/piper-voices/resolve/main/en/en_US/lessac/high/samples/speaker_0.mp3",
  )

  fun model(id: String): TtsModel? = models.firstOrNull { it.id == id }

  fun voicesOf(modelId: String): List<CatalogVoice> = voices.filter { it.modelId == modelId }

  private fun kokoro(
    id: String,
    name: String,
    accent: String,
    gender: String,
    sample: String?,
  ) = CatalogVoice(KOKORO, id, name, accent, gender, "", sample)
}
