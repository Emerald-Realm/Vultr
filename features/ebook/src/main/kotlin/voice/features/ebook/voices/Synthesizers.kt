package voice.features.ebook.voices

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech as KokoroTts

/** Turns text into mono float PCM in [-1, 1]. Open one per job, use it from one thread, close it. */
interface Synthesizer : AutoCloseable {
  val sampleRate: Int

  /** Longest text the engine takes in one call. */
  val maxChunkLength: Int

  suspend fun speak(text: String): FloatArray

  /** Switches voice without reloading the model, where the engine allows it. */
  fun useVoice(voiceId: String): Boolean = false
}

class VoiceUnavailableException(message: String) : Exception(message)

@Inject
class SynthesizerFactory(
  private val context: Context,
  private val installer: ModelInstaller,
) {

  suspend fun open(voice: SavedVoice): Synthesizer = withContext(Dispatchers.IO) {
    if (!installer.isInstalled(voice.modelId)) {
      throw VoiceUnavailableException("Download ${VoiceCatalog.model(voice.modelId)?.name ?: "this model"} to use ${voice.name}.")
    }
    val dir = installer.modelDir(voice.modelId)
    when (voice.modelId) {
      VoiceCatalog.SYSTEM -> SystemSynthesizer.open(context, voice.voiceId)
      VoiceCatalog.KOKORO -> KokoroSynthesizer(context, File(dir, "kokoro_int8_fp16.litertlm"), voice.voiceId)
      VoiceCatalog.PIPER_LESSAC_HIGH -> PiperSynthesizer(dir)
      VoiceCatalog.PHONON -> PhononSynthesizer.open(dir, voice.voiceId)
      else -> throw VoiceUnavailableException("Raven does not know this voice.")
    }
  }
}

private class KokoroSynthesizer(
  context: Context,
  model: File,
  private var voiceId: String,
) : Synthesizer {

  override fun useVoice(voiceId: String): Boolean {
    this.voiceId = voiceId
    return true
  }

  private val engine: KokoroTts = KokoroTts.create(
    TextToSpeechOptions(
      baseOptions = BaseOptions.builder().setModelAssetPath(model.absolutePath).setDelegate(Delegate.CPU).build(),
      defaultVoiceId = voiceId,
      speakingRate = 1f,
      targetBucket = 64,
      cacheDirectory = context.cacheDir.absolutePath,
    ),
  )
  override val sampleRate: Int = 24_000
  override val maxChunkLength: Int = 400

  override suspend fun speak(text: String): FloatArray {
    val result = engine.synthesize(text, SynthesisOptions(voiceId = voiceId))
    check(result.sampleRateHz == sampleRate) { "Kokoro returned ${result.sampleRateHz} Hz audio." }
    return result.samples
  }

  override fun close() = engine.close()
}

private class PiperSynthesizer(dir: File) : Synthesizer {

  private val tts = OfflineTts(
    config = OfflineTtsConfig(
      model = OfflineTtsModelConfig(
        vits = OfflineTtsVitsModelConfig(
          model = File(dir, "en_US-lessac-high.onnx").absolutePath,
          tokens = File(dir, "tokens.txt").absolutePath,
          dataDir = File(dir, "espeak-ng-data").absolutePath,
        ),
        numThreads = 2,
      ),
    ),
  )
  override val sampleRate: Int = tts.sampleRate()
  override val maxChunkLength: Int = 600

  override suspend fun speak(text: String): FloatArray {
    val samples = tts.generate(text, 0, 1f).samples
    check(samples.isNotEmpty()) { "Piper could not turn this text into speech." }
    return samples
  }

  override fun close() = tts.release()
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
        android.system.Os.setenv("RAYON_NUM_THREADS", "2", true)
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

    /** Offline voices of the phone's default engine, read fresh each time. */
    suspend fun offlineVoices(context: Context): List<SavedVoice> {
      var engine: TextToSpeech? = null
      val ready = suspendCancellableCoroutine { continuation ->
        engine = TextToSpeech(context) { status -> continuation.resume(status == TextToSpeech.SUCCESS) }
      }
      val created = engine!!
      try {
        if (!ready) return emptyList()
        return created.voices.orEmpty()
          .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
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
