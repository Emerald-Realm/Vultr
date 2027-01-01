package voice.features.ebook.captions

import android.os.Build
import android.os.Process
import voice.features.ebook.voices.ModelFile
import voice.features.ebook.voices.ModelPackage
import voice.features.ebook.voices.ModelState

/**
 * TinyASR by Telegram (Apache 2.0) turns the narrator's voice into text on the phone. On five
 * minutes of a public domain recording it had 3.8% word errors. Larger models had 2.3% to 2.9%, but
 * they needed two to four times the download and much more memory.
 */
internal object CaptionModel : ModelPackage {

  private const val FILES = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models"

  /** What the model adds to Raven's memory. Raven does not start it with less free memory. */
  const val MEMORY_BYTES = 130_000_000L

  override val id = "captions-tinyasr-en"
  override val name = "Captions"
  override val files = listOf(
    ModelFile("$FILES/en-es-it-pt.tzf.gz", "en.tzf", 32_201_841, "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", unpack = true),
    ModelFile("$FILES/silero_vad.onnx.gz", "vad.onnx", 1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", unpack = true),
  )
  override val installedSizeBytes = 39_127_672L
}

/** The native library exists for 64-bit ARM only, which is almost every phone since 2017. */
val captionsAvailable: Boolean by lazy { Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a" }

fun captionsInstalled(states: Map<String, ModelState>): Boolean = states[CaptionModel.id] == ModelState.Installed
