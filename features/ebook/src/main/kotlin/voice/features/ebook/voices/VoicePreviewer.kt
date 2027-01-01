package voice.features.ebook.voices

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger
import voice.features.ebook.Timing

/**
 * Plays a voice preview: a short clip shipped inside the app, so the preview starts at once,
 * works offline, and needs no download.
 */
@SingleIn(AppScope::class)
@Inject
class VoicePreviewer(
  private val context: android.content.Context,
  private val bookPlayer: voice.core.playback.PlayerController,
) {

  private val audioManager = context.getSystemService(AudioManager::class.java)

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var player: MediaPlayer? = null
  private val _playing = MutableStateFlow<String?>(null)

  /** The key of the voice being previewed, or a failure message prefixed with "!". */
  val playing: StateFlow<String?> = _playing

  /** Plays a voice's sample. A playing book pauses. */
  fun speak(voice: SavedVoice) {
    Timing.mark("preview.tap ${voice.key}")
    stop()
    pauseBook()
    _playing.value = voice.key
    player = MediaPlayer().apply {
      setAudioAttributes(attributes)
      context.assets.openFd(clipPath(voice)).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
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
    audioManager.abandonAudioFocusRequest(focusRequest)
    player?.release()
    player = null
    _playing.value = null
  }

  companion object {
    fun clipPath(voice: SavedVoice) = "voice-samples/${voice.modelId}/${voice.voiceId}.m4a"
  }
}
