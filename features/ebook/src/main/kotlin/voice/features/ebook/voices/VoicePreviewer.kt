package voice.features.ebook.voices

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger

/**
 * Plays a voice preview: the publisher's generic recording before a model is installed, or the
 * listener's own text once it is.
 */
@SingleIn(AppScope::class)
@Inject
class VoicePreviewer(private val synthesizerFactory: SynthesizerFactory) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var job: Job? = null
  private var player: MediaPlayer? = null
  private var track: AudioTrack? = null
  private val _playing = MutableStateFlow<String?>(null)

  /** The key of the voice being previewed, or a failure message prefixed with "!". */
  val playing: StateFlow<String?> = _playing

  fun playSample(
    key: String,
    url: String,
  ) {
    stop()
    _playing.value = key
    player = MediaPlayer().apply {
      setAudioAttributes(AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
      setDataSource(url)
      setOnPreparedListener { start() }
      setOnCompletionListener { stop() }
      setOnErrorListener { _, _, _ ->
        _playing.value = "!The sample needs an internet connection."
        true
      }
      prepareAsync()
    }
  }

  private val _loading = MutableStateFlow<String?>(null)

  /** The key of the voice whose preview is being prepared, for an immediate spinner. */
  val loading: StateFlow<String?> = _loading

  // The last voice stays loaded for a while: loading a model (Kokoro is 295 MB) is the slow part.
  private var warm: Pair<String, Synthesizer>? = null
  private var closeJob: Job? = null

  fun speak(
    voice: SavedVoice,
    text: String,
  ) {
    stop()
    _loading.value = voice.key
    job = scope.launch {
      try {
        val synthesizer = warm?.takeIf { it.first == voice.key }?.second ?: run {
          warm?.second?.close()
          warm = null
          synthesizerFactory.open(voice).also { warm = voice.key to it }
        }
        val samples = synthesizer.speak(shortSample(text))
        _loading.value = null
        _playing.value = voice.key
        val audio = AudioTrack.Builder()
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
              .setSampleRate(synthesizer.sampleRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build(),
          )
          .setBufferSizeInBytes(samples.size * 4)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
        track = audio
        audio.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        audio.play()
        kotlinx.coroutines.delay(samples.size * 1000L / synthesizer.sampleRate + 200)
        if (_playing.value == voice.key) stop()
        scheduleRelease()
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Preview failed")
        _loading.value = null
        _playing.value = "!" + (e.message ?: "This voice could not play.")
      }
    }
  }

  private fun scheduleRelease() {
    closeJob?.cancel()
    closeJob = scope.launch {
      kotlinx.coroutines.delay(120_000)
      warm?.second?.close()
      warm = null
    }
  }

  /** One or two sentences: enough to judge a voice, quick to make. */
  private fun shortSample(text: String): String {
    val sentences = Regex("[^.!?]+[.!?]+").findAll(text.replace(Regex("\\s+"), " ")).map { it.value.trim() }.toList()
    val picked = StringBuilder()
    for (sentence in sentences) {
      if (picked.isNotEmpty() && picked.length + sentence.length > 160) break
      if (picked.isNotEmpty()) picked.append(' ')
      picked.append(sentence)
      if (picked.length >= 80) break
    }
    return picked.toString().ifBlank { text.take(160) }
  }

  fun stop() {
    job?.cancel()
    _loading.value = null
    player?.release()
    player = null
    track?.let {
      try {
        it.stop()
      } catch (_: IllegalStateException) {
        // Never started.
      }
      it.release()
    }
    track = null
    _playing.value = null
  }
}
