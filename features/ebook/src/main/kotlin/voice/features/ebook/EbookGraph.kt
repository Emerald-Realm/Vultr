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
  fun ebookImportSettingsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookImportSettings> { key ->
    NavEntry(key) { ImportSettingsScreen() }
  }
}
