package voice.features.ebook

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import voice.core.data.ebook.Libraries

@SingleIn(AppScope::class)
@Inject
class EbookPreferences(context: Context) {

  private val preferences = context.getSharedPreferences("ebook_preferences", Context.MODE_PRIVATE)

  private val _enabledFormats = MutableStateFlow(readFormats())
  val enabledFormats: StateFlow<Set<DocumentFormat>> = _enabledFormats

  private val _lastLibrary = MutableStateFlow(preferences.getString(KEY_LAST_LIBRARY, Libraries.AUDIOBOOK) ?: Libraries.AUDIOBOOK)
  val lastLibrary: StateFlow<String> = _lastLibrary

  fun setFormatEnabled(
    format: DocumentFormat,
    enabled: Boolean,
  ) {
    val updated = if (enabled) _enabledFormats.value + format else _enabledFormats.value - format
    preferences.edit().putStringSet(KEY_FORMATS, updated.map { it.name }.toSet()).apply()
    _enabledFormats.value = updated
  }

  fun setLastLibrary(library: String) {
    preferences.edit().putString(KEY_LAST_LIBRARY, library).apply()
    _lastLibrary.value = library
  }

  private fun readFormats(): Set<DocumentFormat> {
    val stored = preferences.getStringSet(KEY_FORMATS, null)
      ?: return DocumentFormat.entries.filter { it.supported }.toSet()
    return stored.mapNotNull { name -> DocumentFormat.entries.firstOrNull { it.name == name } }
      .filter { it.supported }
      .toSet()
  }

  private companion object {
    const val KEY_FORMATS = "enabled_formats"
    const val KEY_LAST_LIBRARY = "last_library"
  }
}
