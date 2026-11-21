package voice.features.ebook

import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.navigation.Navigator

@ContributesTo(AppScope::class)
interface EbookGraph {
  val ebookRepository: EbookRepository
  val ebookPreferences: EbookPreferences
  val audiobookConverter: AudiobookConverter
  val ebookNavigator: Navigator
  val modelInstaller: voice.features.ebook.voices.ModelInstaller
  val savedVoices: voice.features.ebook.voices.SavedVoices
  val voicePreviewer: voice.features.ebook.voices.VoicePreviewer
}

@ContributesTo(AppScope::class)
interface EbookNavEntries {

  @Provides
  @IntoSet
  fun ebookLibraryEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookLibrary> { key ->
    NavEntry(key) { EbookLibraryScreen() }
  }

  @Provides
  @IntoSet
  fun ebookReaderEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookReader> { key ->
    NavEntry(key) { EbookReaderScreen(key.documentId) }
  }

  @Provides
  @IntoSet
  fun voicesEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.Voices> { key ->
    NavEntry(key) { voice.features.ebook.voices.VoicesScreen() }
  }

  @Provides
  @IntoSet
  fun ebookImportSettingsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookImportSettings> { key ->
    NavEntry(key) { ImportSettingsScreen() }
  }
}
