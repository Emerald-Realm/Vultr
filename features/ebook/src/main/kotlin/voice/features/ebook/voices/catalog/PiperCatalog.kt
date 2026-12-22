package voice.features.ebook.voices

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
