package voice.features.ebook.voices

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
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
class VoicePreviewer(
  private val sampleCache: SampleCache,
  context: android.content.Context,
) {

  private val audioManager = context.getSystemService(AudioManager::class.java)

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
      setAudioAttributes(attributes)
      setDataSource(url)
      setOnPreparedListener { if (requestFocus()) start() else this@VoicePreviewer.stop() }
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

  /**
   * Plays a voice's saved sample sentence. The first time it is made, which can take a moment
   * (the spinner shows); after that it starts at once. A playing book pauses.
   */
  fun speak(
    voice: SavedVoice,
    @Suppress("UNUSED_PARAMETER") text: String = "",
  ) {
    stop()
    val cachedSample = sampleCache.cached(voice)
    if (cachedSample == null) _loading.value = voice.key
    job = scope.launch {
      try {
        val sample = cachedSample ?: sampleCache.get(voice)
        _loading.value = null
        if (!requestFocus()) return@launch
        _playing.value = voice.key
        val audio = AudioTrack.Builder()
          .setAudioAttributes(attributes)
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
              .setSampleRate(sample.sampleRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build(),
          )
          .setBufferSizeInBytes(sample.samples.size * 4)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
        track = audio
        audio.write(sample.samples, 0, sample.samples.size, AudioTrack.WRITE_BLOCKING)
        audio.play()
        kotlinx.coroutines.delay(sample.samples.size * 1000L / sample.sampleRate + 200)
        if (_playing.value == voice.key) stop()
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Preview failed")
        _loading.value = null
        _playing.value = "!" + (e.message ?: "This voice could not play.")
      }
    }
  }

  // Full focus, not transient: a playing book pauses and stays paused, and starting a book
  // again takes focus back, which stops the preview.
  private val attributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()
  private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
    .setAudioAttributes(attributes)
    .setOnAudioFocusChangeListener { change -> if (change < 0) stop() }
    .build()

  private fun requestFocus(): Boolean =
    audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

  fun stop() {
    job?.cancel()
    _loading.value = null
    audioManager.abandonAudioFocusRequest(focusRequest)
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
