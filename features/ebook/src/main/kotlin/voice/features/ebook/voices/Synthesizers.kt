package voice.features.ebook.voices

import android.content.Context
import android.system.Os
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Turns text into mono float PCM in [-1, 1]. Open one per job and close it. */
interface Synthesizer : AutoCloseable {
  val sampleRate: Int

  /** Longest text the engine takes in one call. */
  val maxChunkLength: Int

  /** How many pieces of text the engine can read at once, each on its own lane. */
  val lanes: Int

  /** Reads [text] on one of the [lanes]. Different lanes may run at the same time. */
  suspend fun speakOn(
    lane: Int,
    text: String,
  ): FloatArray

  /** Switches voice without reloading the model. */
  fun useVoice(voiceId: String)
}

class VoiceUnavailableException(message: String) : Exception(message)

@Inject
class SynthesizerFactory(
  private val context: Context,
  private val installer: ModelInstaller,
) {

  fun isInstalled(voice: SavedVoice): Boolean = installer.isInstalled(voice.modelId)

  suspend fun open(voice: SavedVoice): Synthesizer = withContext(Dispatchers.IO) {
    if (VoiceCatalog.voice(voice.key) == null) {
      throw VoiceUnavailableException("${voice.name} is no longer in Raven. Choose another voice.")
    }
    if (!isInstalled(voice)) throw VoiceUnavailableException("Download the voices to use ${voice.name}.")
    PhononSynthesizer.open(installer.modelDir(voice.modelId), voice.voiceId)
  }
}

private class PhononSynthesizer(private val speakers: List<PhononTTS>) : Synthesizer {

  override val sampleRate: Int = 24_000
  override val maxChunkLength: Int = 500
  override val lanes: Int = speakers.size

  override fun useVoice(voiceId: String) = speakers.forEach { it.setVoice(voiceId) }

  override suspend fun speakOn(
    lane: Int,
    text: String,
  ): FloatArray {
    val pieces = mutableListOf<FloatArray>()
    val result = speakers[lane].speak(text) { pcm ->
      pieces += pcm
      true
    }
    val audio = concat(pieces)
    // Say exactly what went wrong instead of a generic "no audio" later on.
    check(audio.isNotEmpty()) { "Phonon returned no audio (reported ${result.samples} samples in ${result.frames} frames)." }
    return audio
  }

  override fun close() = speakers.forEach { it.close() }

  companion object {
    /**
     * The lanes share one loaded model, so each extra one adds only about 50 MB, and each does all
     * its work on its own thread. On a 4-core emulator, four lanes make a chapter at 326 characters
     * a second. One speaker with Phonon's own threads is slower, because those threads wait for
     * each other.
     */
    fun open(
      dir: File,
      voiceId: String,
    ): PhononSynthesizer {
      val first = try {
        Os.setenv("RAYON_NUM_THREADS", "1", true)
        Os.setenv("PTTS_INLINE", "1", true)
        PhononTTS(dir.absolutePath, "en")
      } catch (e: LinkageError) {
        // The library is missing from this build, or failed to load on this phone.
        throw VoiceUnavailableException("This build of Raven cannot make audio.")
      }
      first.setVoice(voiceId)
      val lanes = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
      return PhononSynthesizer(listOf(first) + List(lanes - 1) { first.fork() })
    }
  }
}

internal fun concat(pieces: List<FloatArray>): FloatArray {
  val result = FloatArray(pieces.sumOf { it.size })
  var offset = 0
  pieces.forEach { piece ->
    piece.copyInto(result, offset)
    offset += piece.size
  }
  return result
}
