package voice.features.ebook.voices

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

/** Turns text into mono float PCM in [-1, 1]. Open one per job, use it from one thread, close it. */
interface Synthesizer : AutoCloseable {
  val sampleRate: Int

  /** Longest text the engine takes in one call. */
  val maxChunkLength: Int

  suspend fun speak(text: String): FloatArray

  /** How many pieces of text the engine can read at once, each on its own lane. */
  val lanes: Int get() = 1

  /** Like [speak], on one of the [lanes]. Different lanes may run at the same time. */
  suspend fun speakOn(
    lane: Int,
    text: String,
  ): FloatArray = speak(text)

  /** Switches voice without reloading the model, where the engine allows it. */
  fun useVoice(voiceId: String): Boolean = false
}

class VoiceUnavailableException(message: String) : Exception(message)

@Inject
class SynthesizerFactory(
  private val context: Context,
  private val installer: ModelInstaller,
) {

  fun isInstalled(voice: SavedVoice): Boolean = installer.isInstalled(voice.modelId)

  suspend fun open(voice: SavedVoice): Synthesizer = withContext(Dispatchers.IO) {
    if (!installer.isInstalled(voice.modelId)) {
      throw VoiceUnavailableException("Download ${VoiceCatalog.model(voice.modelId)?.name ?: "this model"} to use ${voice.name}.")
    }
    val dir = installer.modelDir(voice.modelId)
    when (voice.modelId) {
      VoiceCatalog.SYSTEM -> SystemSynthesizer.open(context, voice.voiceId)
      VoiceCatalog.PHONON -> PhononSynthesizer.open(dir, voice.voiceId)
      in PIPER_MODEL_IDS -> PiperSynthesizer.open(context, dir, PIPER_MODELS.first { it.model.id == voice.modelId }, voice.voiceId)
      else -> throw VoiceUnavailableException("Raven does not know this voice.")
    }
  }
}

private class PhononSynthesizer private constructor(private val tts: PhononTTS) : Synthesizer {

  override fun useVoice(voiceId: String): Boolean {
    tts.setVoice(voiceId)
    return true
  }
  override val sampleRate: Int = 24_000
  override val maxChunkLength: Int = 500

  override suspend fun speak(text: String): FloatArray {
    val pieces = mutableListOf<FloatArray>()
    val result = tts.speak(text) { pcm ->
      pieces += pcm
      true
    }
    val audio = concat(pieces)
    // Say exactly what went wrong instead of a generic "no audio" later on.
    check(audio.isNotEmpty()) { "Phonon returned no audio (reported ${result.samples} samples in ${result.frames} frames)." }
    return audio
  }

  override fun close() = tts.close()

  companion object {
    fun open(
      dir: File,
      voiceId: String,
    ): PhononSynthesizer {
      val tts = try {
        android.system.Os.setenv("RAYON_NUM_THREADS", PhononThreads.count(dir).toString(), true)
        PhononTTS(dir.absolutePath, "en")
      } catch (e: LinkageError) {
        // The library is missing from this build, or failed to load on this phone.
        throw VoiceUnavailableException("Phonon's runtime is not included in this build of Raven yet.")
      }
      tts.setVoice(voiceId)
      return PhononSynthesizer(tts)
    }
  }
}

/** Android's own text-to-speech. Raven offers only voices that work without a network. */
internal class SystemSynthesizer private constructor(
  private val context: Context,
  private val engine: TextToSpeech,
) : Synthesizer {
  override var sampleRate: Int = 0
    private set
  override val maxChunkLength: Int = TextToSpeech.getMaxSpeechInputLength() - 100

  override suspend fun speak(text: String): FloatArray {
    val file = File(context.cacheDir, "tts/system-chunk.wav").apply { parentFile?.mkdirs() }
    val done = CompletableDeferred<Boolean>()
    val id = "raven-${System.nanoTime()}"
    engine.setOnUtteranceProgressListener(
      object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
          if (utteranceId == id) done.complete(true)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
          if (utteranceId == id) done.complete(false)
        }

        override fun onError(
          utteranceId: String?,
          errorCode: Int,
        ) {
          if (utteranceId == id) done.complete(false)
        }
      },
    )
    check(engine.synthesizeToFile(text, Bundle(), file, id) == TextToSpeech.SUCCESS) { "The voice could not start." }
    check(done.await()) { "The voice stopped with an error." }
    val wav = WavPcm.read(file) ?: error("The voice produced no audio.")
    sampleRate = wav.sampleRate
    return wav.samples
  }

  override fun close() = engine.shutdown()

  companion object {
    suspend fun open(
      context: Context,
      voiceName: String,
    ): SystemSynthesizer {
      var engine: TextToSpeech? = null
      val ready = suspendCancellableCoroutine { continuation ->
        engine = TextToSpeech(context) { status -> continuation.resume(status == TextToSpeech.SUCCESS) }
      }
      val created = engine!!
      if (!ready) {
        created.shutdown()
        throw VoiceUnavailableException("No text-to-speech engine is available on this phone.")
      }
      created.voices?.firstOrNull { it.name == voiceName }?.let { created.voice = it }
        ?: run {
          created.shutdown()
          throw VoiceUnavailableException("This phone voice is no longer installed.")
        }
      return SystemSynthesizer(context, created)
    }

    // Starting the phone's engine takes a moment, so the list is read once per app session.
    @Volatile private var offlineCache: List<SavedVoice>? = null

    /** Offline English voices of the phone's default engine. Raven's voices are English only too. */
    suspend fun offlineVoices(context: Context): List<SavedVoice> = offlineCache ?: readOfflineVoices(context).also { offlineCache = it }

    private suspend fun readOfflineVoices(context: Context): List<SavedVoice> {
      var engine: TextToSpeech? = null
      val ready = suspendCancellableCoroutine { continuation ->
        engine = TextToSpeech(context) { status -> continuation.resume(status == TextToSpeech.SUCCESS) }
      }
      val created = engine!!
      try {
        if (!ready) return emptyList()
        return created.voices.orEmpty()
          .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
          .filter { it.locale.language == "en" }
          .sortedBy { it.locale.displayName }
          .map { voice ->
            SavedVoice(
              modelId = VoiceCatalog.SYSTEM,
              voiceId = voice.name,
              name = voice.locale.displayName,
              detail = "${created.defaultEngine ?: "Phone"} · ${voice.name.substringAfterLast('-')}",
            )
          }
      } finally {
        created.shutdown()
      }
    }
  }
}

internal class WavPcm(
  val sampleRate: Int,
  val samples: FloatArray,
) {
  companion object {
    fun read(file: File): WavPcm? {
      val bytes = file.readBytes()
      if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF") return null
      val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
      var position = 12
      var sampleRate = 0
      var channels = 1
      while (position + 8 <= bytes.size) {
        val id = String(bytes, position, 4)
        val size = buffer.getInt(position + 4)
        val body = position + 8
        when (id) {
          "fmt " -> {
            channels = buffer.getShort(body + 2).toInt().coerceAtLeast(1)
            sampleRate = buffer.getInt(body + 4)
          }
          "data" -> {
            val end = minOf(body + size.coerceAtLeast(0), bytes.size)
            val frames = (end - body) / 2 / channels
            val samples = FloatArray(frames) { frame ->
              var sum = 0f
              repeat(channels) { channel -> sum += buffer.getShort(body + (frame * channels + channel) * 2) / 32768f }
              sum / channels
            }
            return WavPcm(sampleRate, samples)
          }
        }
        position = body + size + (size and 1)
      }
      return null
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


/**
 * Threads for Phonon's math pool. Phonon also starts two threads of its own for each piece of
 * text, and those do most of the work. Pool threads spin while they wait, so extra ones take
 * time from Phonon's own threads. Chapter 2 of a test book (23.4 min of audio) on a 4-core
 * emulator took 238 s with 1 thread, 199 s with 2 and 328 s with 4.
 */
internal object PhononThreads {
  private const val BEST = 2

  @Volatile private var chosen: Int? = null

  // A file named phonon_threads next to the models overrides the choice, for speed tests.
  fun count(modelDir: File): Int = chosen ?: (
    runCatching { File(modelDir.parentFile, "phonon_threads").readText().trim().toInt() }.getOrNull()?.coerceIn(1, 8)
      ?: BEST
    ).also {
    chosen = it
    voice.features.ebook.Timing.mark("phonon.threads $it of ${Runtime.getRuntime().availableProcessors()} cores")
  }
}
