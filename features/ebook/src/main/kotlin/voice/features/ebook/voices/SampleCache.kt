package voice.features.ebook.voices

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import voice.core.logging.api.Logger
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * One short sentence per voice, made once and kept, so tapping a voice's play button starts
 * at once. After a model is downloaded its voices are made one at a time in the background,
 * with a pause between them, so the phone stays cool and memory stays low.
 */
@SingleIn(AppScope::class)
@Inject
class SampleCache(
  private val context: Context,
  private val synthesizerFactory: SynthesizerFactory,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val lock = Mutex()

  class Sample(val sampleRate: Int, val samples: FloatArray)

  fun cached(voice: SavedVoice): Sample? = read(file(voice))

  /** Returns the saved sample, making it first if needed. */
  suspend fun get(voice: SavedVoice): Sample = lock.withLock {
    cached(voice) ?: synthesizerFactory.open(voice).use { synthesizer -> make(voice, synthesizer) }
  }

  /** Makes samples for every voice of a model that has none yet, one after another. */
  fun prepareModel(modelId: String) {
    scope.launch {
      val voices = VoiceCatalog.voicesOf(modelId).map { voice ->
        SavedVoice(voice.modelId, voice.voiceId, voice.name, voice.accent)
      }.filter { cached(it) == null }
      if (voices.isEmpty()) return@launch
      lock.withLock {
        // Kokoro and Phonon switch voice without reloading, so one engine serves all voices.
        var engine: Pair<String, Synthesizer>? = null
        try {
          for (voice in voices) {
            if (cached(voice) != null) continue
            val reusable = engine?.second?.takeIf { it.useVoice(voice.voiceId) }
            val synthesizer = reusable ?: run {
              engine?.second?.close()
              synthesizerFactory.open(voice).also { engine = voice.key to it }
            }
            check(make(voice, synthesizer).samples.isNotEmpty()) { "No audio for ${voice.name}." }
            delay(800)
          }
        } catch (e: Exception) {
          Logger.w(e, "Making voice samples for $modelId stopped")
        } finally {
          engine?.second?.close()
        }
      }
    }
  }

  private suspend fun make(
    voice: SavedVoice,
    synthesizer: Synthesizer,
  ): Sample {
    val sample = Sample(synthesizer.sampleRate, synthesizer.speak(SAMPLE_SENTENCE))
    write(file(voice), sample)
    return sample
  }

  private fun file(voice: SavedVoice) = File(context.filesDir, "voice-samples/${voice.modelId}/${voice.voiceId.hashCode().toUInt()}.pcm")

  private fun write(
    file: File,
    sample: Sample,
  ) {
    file.parentFile?.mkdirs()
    val temp = File(file.path + ".tmp")
    DataOutputStream(temp.outputStream().buffered()).use { out ->
      out.writeInt(sample.sampleRate)
      out.writeInt(sample.samples.size)
      sample.samples.forEach { out.writeFloat(it) }
    }
    temp.renameTo(file)
  }

  private fun read(file: File): Sample? {
    if (!file.exists()) return null
    return runCatching {
      DataInputStream(file.inputStream().buffered()).use { input ->
        val rate = input.readInt()
        val count = input.readInt()
        Sample(rate, FloatArray(count) { input.readFloat() })
      }
    }.getOrNull()
  }

  companion object {
    const val SAMPLE_SENTENCE = "The quick brown fox jumped over the garden wall, and the story began."
  }
}
