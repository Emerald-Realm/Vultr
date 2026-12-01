package voice.features.ebook.voices

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class SavedVoice(
  val modelId: String,
  val voiceId: String,
  val name: String,
  val detail: String,
) {
  val key: String get() = "$modelId/$voiceId"
}

/**
 * At most [MAX_SAVED] voices across every engine. Removing a model keeps its saved voices,
 * so they work again after the model is reinstalled.
 */
@SingleIn(AppScope::class)
@Inject
class SavedVoices(context: Context) {

  private val preferences = context.getSharedPreferences("saved_voices", Context.MODE_PRIVATE)
  private val serializer = ListSerializer(SavedVoice.serializer())
  private val _voices = MutableStateFlow(read())
  val voices: StateFlow<List<SavedVoice>> = _voices

  fun isSaved(key: String): Boolean = _voices.value.any { it.key == key }

  val isFull: Boolean get() = _voices.value.size >= MAX_SAVED

  /** Does nothing when all slots are taken; the UI disables saving then. */
  fun save(voice: SavedVoice) {
    if (isSaved(voice.key) || isFull) return
    write(_voices.value + voice)
  }

  fun remove(key: String) {
    write(_voices.value.filterNot { it.key == key })
  }

  private fun write(voices: List<SavedVoice>) {
    preferences.edit().putString(KEY, Json.encodeToString(serializer, voices)).apply()
    _voices.value = voices
  }

  private fun read(): List<SavedVoice> = preferences.getString(KEY, null)
    ?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() }
    .orEmpty()
    // Voices that left the catalog cannot be downloaded again, so they would never work.
    .filter { it.modelId == VoiceCatalog.SYSTEM || VoiceCatalog.voices.any { voice -> voice.key == it.key } }
    .take(MAX_SAVED)

  companion object {
    const val MAX_SAVED = 5
    private const val KEY = "voices"
  }
}
