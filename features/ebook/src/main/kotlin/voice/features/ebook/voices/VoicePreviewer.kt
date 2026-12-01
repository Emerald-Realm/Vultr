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
import voice.features.ebook.Timing

/**
 * Plays a voice preview. Raven's own voices play a short clip shipped inside the app, so the
 * preview starts at once, works offline, and needs no model download. Phone voices have no
 * clip, so their sample sentence is made on the phone once and kept.
 */
@SingleIn(AppScope::class)
@Inject
class VoicePreviewer(
  private val sampleCache: SampleCache,
  private val context: android.content.Context,
  private val bookPlayer: voice.core.playback.PlayerController,
) {

  private val audioManager = context.getSystemService(AudioManager::class.java)

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var job: Job? = null
  private var player: MediaPlayer? = null
  private var track: AudioTrack? = null
  private val _playing = MutableStateFlow<String?>(null)

  /** The key of the voice being previewed, or a failure message prefixed with "!". */
  val playing: StateFlow<String?> = _playing

  private fun playClip(voice: SavedVoice): Boolean {
    val clip = try {
      context.assets.openFd(clipPath(voice))
    } catch (_: java.io.IOException) {
      return false
    }
    _playing.value = voice.key
    player = MediaPlayer().apply {
      setAudioAttributes(attributes)
      clip.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
      setOnPreparedListener {
        if (requestFocus()) {
          start()
          Timing.mark("preview.playing ${voice.key}")
        } else {
          this@VoicePreviewer.stop()
        }
      }
      // Inside apply, a bare stop() is MediaPlayer.stop(), which left the button on "Stop" and kept audio focus.
      setOnCompletionListener { this@VoicePreviewer.stop() }
      setOnErrorListener { _, _, _ ->
        this@VoicePreviewer.stop()
        _playing.value = "!This sample could not play."
        true
      }
      prepareAsync()
    }
    return true
  }

  private val _loading = MutableStateFlow<String?>(null)

  /** The key of the voice whose preview is being prepared, for an immediate spinner. */
  val loading: StateFlow<String?> = _loading

  /**
   * Plays a voice's sample: the shipped clip, or for a phone voice its sample sentence, made the
   * first time (the spinner shows) and kept. A playing book pauses.
   */
  fun speak(voice: SavedVoice) {
    Timing.mark("preview.tap ${voice.key}")
    stop()
    pauseBook()
    if (playClip(voice)) return
    // The file read happens off the main thread; the spinner shows only if the sample must be made.
    job = scope.launch {
      try {
        val sample = sampleCache.cached(voice) ?: run {
          _loading.value = voice.key
          sampleCache.get(voice)
        }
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
        Timing.mark("preview.playing ${voice.key}")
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

  /**
   * Audio focus alone did not pause the book on every phone, so both played at once. Pausing
   * the player directly is certain. The listener starts the book again when they want it.
   */
  private fun pauseBook() {
    // Only a playing book is paused: pause() on an idle player would load the last book.
    scope.launch {
      runCatching { if (bookPlayer.livePlaybackState()?.isPlaying == true) bookPlayer.pause() }
        .onFailure { Logger.w(it, "Could not pause the book for a preview") }
    }
  }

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

  companion object {
    fun clipPath(voice: SavedVoice) = "voice-samples/${voice.modelId}/${voice.voiceId}.m4a"
  }
}
