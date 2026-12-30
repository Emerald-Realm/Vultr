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

  private val _libraryMode = MutableStateFlow(
    LibraryMode.entries.firstOrNull { it.name == preferences.getString(KEY_LIBRARY_MODE, null) } ?: LibraryMode.AudiobooksFirst,
  )
  val libraryMode: StateFlow<LibraryMode> = _libraryMode

  private val _conversionConsent = MutableStateFlow(preferences.getBoolean(KEY_CONVERSION_CONSENT, false))
  val conversionConsent: StateFlow<Boolean> = _conversionConsent

  private val _librariesGuideSeen = MutableStateFlow(preferences.getBoolean(KEY_GUIDE_SEEN, false))
  val librariesGuideSeen: StateFlow<Boolean> = _librariesGuideSeen

  fun markLibrariesGuideSeen() {
    preferences.edit().putBoolean(KEY_GUIDE_SEEN, true).apply()
    _librariesGuideSeen.value = true
  }

  private val _sort = MutableStateFlow(
    EbookSort.entries.firstOrNull { it.name == preferences.getString(KEY_SORT, null) } ?: EbookSort.Recent,
  )
  val sort: StateFlow<EbookSort> = _sort

  /** The library tab the listener used last, so the library opens there again. */
  internal var category: ReadingCategory
    get() = ReadingCategory.entries.firstOrNull { it.name == preferences.getString(KEY_CATEGORY, null) } ?: ReadingCategory.NotStarted
    set(value) = preferences.edit().putString(KEY_CATEGORY, value.name).apply()

  /** Folders imported before, checked again by "Check folders for new books". */
  val importedFolders: Set<String> get() = preferences.getStringSet(KEY_FOLDERS, emptySet()).orEmpty()

  fun addImportedFolder(uri: String) {
    preferences.edit().putStringSet(KEY_FOLDERS, importedFolders + uri).apply()
    _folders.value = importedFolders
  }

  /** True once Raven has asked to run without battery limits while making audiobooks. */
  var askedBatteryExemption: Boolean
    get() = preferences.getBoolean("asked_battery_exemption", false)
    set(value) = preferences.edit().putBoolean("asked_battery_exemption", value).apply()

  fun removeImportedFolder(uri: String) {
    preferences.edit().putStringSet(KEY_FOLDERS, importedFolders - uri).apply()
    _folders.value = importedFolders
  }

  private val _folders = kotlinx.coroutines.flow.MutableStateFlow(importedFolders)

  /** Folders searched for e-books, as a flow for the Book folders page. */
  val importedFolderFlow: kotlinx.coroutines.flow.StateFlow<Set<String>> get() = _folders

  fun setSort(sort: EbookSort) {
    preferences.edit().putString(KEY_SORT, sort.name).apply()
    _sort.value = sort
  }

  fun setLibraryMode(mode: LibraryMode) {
    preferences.edit().putString(KEY_LIBRARY_MODE, mode.name).apply()
    _libraryMode.value = mode
  }

  fun acceptConversionTerms() {
    preferences.edit().putBoolean(KEY_CONVERSION_CONSENT, true).apply()
    _conversionConsent.value = true
  }

  /** The tab the app opens on: the one the listener used last, Audio or E-books. */
  fun homeLibrary(): String = if (_lastLibrary.value == Libraries.EBOOK) Libraries.EBOOK else Libraries.AUDIOBOOK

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
    const val KEY_LIBRARY_MODE = "library_mode"
    const val KEY_GUIDE_SEEN = "libraries_guide_seen"
    const val KEY_CATEGORY = "ebook_category"
    const val KEY_SORT = "ebook_sort"
    const val KEY_FOLDERS = "imported_folders"
    const val KEY_CONVERSION_CONSENT = "conversion_consent_v1"
  }
}

enum class EbookSort(val label: String) {
  Recent("Recently read"),
  Title("Title"),
  Author("Author"),
  Added("Recently added"),
}

/** The home library value for the combined masonry library. */
const val TOGETHER: String = "together"

enum class LibraryMode(val label: String, val detail: String) {
  AudiobooksFirst("Audiobooks first", "Two libraries. Raven opens the Audiobook Library."),
  EbooksFirst("E-books first", "Two libraries. Raven opens the E-book Library."),
  RememberLast("Remember my last choice", "Two libraries. Raven opens the one you used last."),
  Together("Together", "One library with audiobooks and e-books side by side."),
}
