package voice.features.ebook.voices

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

/**
 * The one download behind every voice in Raven: Phonon 31M by Gradium (Apache 2.0). See
 * docs/tts-model-research.md for the models it was compared with.
 */
object VoiceModel : ModelPackage {

  private const val HOST = "https://huggingface.co/gradium"

  override val id = "phonon-31m-en"
  override val name = "Voices"
  override val files: List<ModelFile> = listOf(
    ModelFile(
      "$HOST/phonon-31m-en/resolve/main/config.json",
      "config.json",
      4_634,
      "b5d0f88353638370d94035b7d73d7d6577c0554d78f8d7ecfd40490aae39ae85",
    ),
    ModelFile(
      "$HOST/phonon-31m-en/resolve/main/tokenizer.json",
      "tokenizer.json",
      277_967,
      "691a00068fa7b989f2f3e5ae5daa2d1a5bb319f2d5360deafcfb19a8bb6e7936",
    ),
    ModelFile(
      "$HOST/phonon-31m-en/resolve/main/model.q8.gguf",
      "model.q8.gguf",
      64_512_352,
      "a7d9aad2cd6dc66473f24a08bc6d2939030ef4d751ef82349361fbef3272dbae",
    ),
    ModelFile(
      "$HOST/phonon-31m-en/resolve/main/default-voice.safetensors",
      "default-voice.safetensors",
      256_136,
      "dc537478eaadc1a5257fcda2e3501ab81e14c111a5d95a5838f350db2afd0f1a",
    ),
  ) + RAVEN_PHONON_VOICES.map { voice ->
    ModelFile(
      "$HOST/phonon-voices/resolve/main/voices/${voice.id}.safetensors",
      "voices/${voice.id}.safetensors",
      voice.sizeBytes,
      voice.sha256,
    )
  }
  override val installedSizeBytes: Long = files.sumOf { it.sizeBytes }

  /**
   * Typical speed of making audio, in characters of book text a second, measured on 2027-01-01
   * (Android 15 arm64 emulator on an Apple Silicon Mac). Used until this phone's own speed is known.
   */
  const val TYPICAL_CHARACTERS_PER_SECOND = 320.0
}

data class CatalogVoice(
  val voiceId: String,
  val name: String,
  val accent: String,
  val gender: String,
) {
  val modelId: String get() = VoiceModel.id
  val key: String get() = "$modelId/$voiceId"
  val detail: String get() = "$accent · ${gender.replaceFirstChar { it.uppercase() }}"
}

object VoiceCatalog {

  /** Five female voices, then five male voices. */
  val voices: List<CatalogVoice> = RAVEN_PHONON_VOICES.sortedBy { if (it.gender == "female") 0 else 1 }
    .map { CatalogVoice(it.id, it.name, it.accent, it.gender.orEmpty()) }

  fun voice(key: String): CatalogVoice? = voices.firstOrNull { it.key == key }
}
