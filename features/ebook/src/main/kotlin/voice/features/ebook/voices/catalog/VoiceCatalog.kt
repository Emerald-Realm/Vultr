package voice.features.ebook.voices

/**
 * The text-to-speech models Raven offers. Sizes, licences and checksums were checked against
 * the upstream repositories on 2026-11-21 (see docs/tts-model-research.md). A model is a
 * download; a voice is a profile inside a model. Voices of one model share its files.
 */
enum class TtsEngine {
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
  /** The download is a gzip file. Raven checks it, unpacks it and deletes it. */
  val unpack: Boolean = false,
)

/** Files that Raven downloads, checks and removes together. */
interface ModelPackage {
  val id: String
  val name: String
  val files: List<ModelFile>
  val installedSizeBytes: Long
  val downloadBytes: Long get() = files.sumOf { it.sizeBytes }
}

data class TtsModel(
  override val id: String,
  val engine: TtsEngine,
  override val name: String,
  val provider: String,
  val language: String,
  val licence: String,
  override val files: List<ModelFile>,
  override val installedSizeBytes: Long,
  val runtime: String,
) : ModelPackage

data class CatalogVoice(
  val modelId: String,
  val voiceId: String,
  val name: String,
  val accent: String,
  val gender: String,
  val description: String,
) {
  val key: String get() = "$modelId/$voiceId"
}

object VoiceCatalog {

  const val PHONON = "phonon-31m-en"
  const val SYSTEM = "android-system"

  private const val HF = "https://huggingface.co"

  val models: List<TtsModel> = listOf(
    TtsModel(
      id = PHONON,
      engine = TtsEngine.Phonon,
      name = "Phonon 31M",
      provider = "Gradium",
      language = "English",
      licence = "Apache 2.0",
      files = listOf(
        ModelFile(
          "$HF/gradium/phonon-31m-en/resolve/main/config.json",
          "config.json",
          4_634,
          "b5d0f88353638370d94035b7d73d7d6577c0554d78f8d7ecfd40490aae39ae85",
        ),
        ModelFile(
          "$HF/gradium/phonon-31m-en/resolve/main/tokenizer.json",
          "tokenizer.json",
          277_967,
          "691a00068fa7b989f2f3e5ae5daa2d1a5bb319f2d5360deafcfb19a8bb6e7936",
        ),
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
      ) + RAVEN_PHONON_VOICES.map { voice ->
        ModelFile(
          "$HF/gradium/phonon-voices/resolve/main/voices/${voice.id}.safetensors",
          "voices/${voice.id}.safetensors",
          voice.sizeBytes,
          voice.sha256,
        )
      },
      installedSizeBytes = 64_512_352L + 277_967 + 4_634 + 256_136 + RAVEN_PHONON_VOICES.sumOf { it.sizeBytes },
      runtime = "Phonon C library",
    ),
  ) + PIPER_MODELS.map { it.model }

  /**
   * Five female and five male voices, all from one model, so the listener downloads once.
   */
  val voices: List<CatalogVoice> = RAVEN_PHONON_VOICES.sortedBy { if (it.gender == "female") 0 else 1 }.map { voice ->
    CatalogVoice(
      modelId = PHONON,
      voiceId = voice.id,
      name = voice.name,
      accent = voice.accent,
      gender = voice.gender.orEmpty(),
      description = voice.description,
    )
  } + PIPER_MODELS.flatMap { it.voices }

  fun model(id: String): TtsModel? = models.firstOrNull { it.id == id }

  /**
   * Typical speed of making audio, in characters of book text a second, measured on 2026-11-22
   * (Android 15 arm64 emulator on an Apple Silicon Mac). Used until this phone's own speed is known.
   */
  fun typicalCharactersPerSecond(modelId: String): Double = when (modelId) {
    PHONON -> 140.0
    in PIPER_MODEL_IDS -> 450.0
    else -> 15.0
  }

  fun voicesOf(modelId: String): List<CatalogVoice> = voices.filter { it.modelId == modelId }

}
