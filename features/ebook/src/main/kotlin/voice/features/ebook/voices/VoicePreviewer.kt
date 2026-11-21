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

  fun speak(
    voice: SavedVoice,
    text: String,
  ) {
    stop()
    _playing.value = voice.key
    job = scope.launch {
      try {
        synthesizerFactory.open(voice).use { synthesizer ->
          val samples = synthesizer.speak(text.take(synthesizer.maxChunkLength))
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
        }
        if (_playing.value == voice.key) stop()
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Preview failed")
        _playing.value = "!" + (e.message ?: "This voice could not play.")
      }
    }
  }

  fun stop() {
    job?.cancel()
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
