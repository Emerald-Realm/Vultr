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
  val readingTime: ReadingTime
  val readingHistory: ReadingHistory
  val audiobookConverter: AudiobookConverter
  val ebookNavigator: Navigator
  val modelInstaller: voice.features.ebook.voices.ModelInstaller
  val savedVoices: voice.features.ebook.voices.SavedVoices
  val voicePreviewer: voice.features.ebook.voices.VoicePreviewer
  val enginePool: voice.features.ebook.voices.EnginePool
  val captionSession: voice.features.ebook.captions.CaptionSession
  val captionStore: voice.features.ebook.captions.CaptionStore
  val folderImporter: FolderImporter
  val descriptionLookup: DescriptionLookup
  val ebookPlayer: voice.core.playback.PlayerController
  val libraryRemoval: voice.core.scanner.LibraryRemoval

  @voice.core.data.store.InterfacePreferencesStore
  val ebookInterfacePreferences: androidx.datastore.core.DataStore<voice.core.data.InterfacePreferences>

  val ebookBookRepository: voice.core.data.repo.BookRepository

  @voice.core.data.store.OnboardingCompletedStore
  val ebookOnboardingCompleted: androidx.datastore.core.DataStore<Boolean>

  @voice.core.data.store.CurrentBookStore
  val ebookCurrentBook: androidx.datastore.core.DataStore<voice.core.data.BookId?>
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
  fun ebookDetailsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookDetails> { key ->
    NavEntry(key) { EbookDetailsScreen(key.documentId) }
  }

  @Provides
  @IntoSet
  fun ebookEditEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookEdit> { key ->
    NavEntry(key) { EbookEditScreen(key.documentId) }
  }

  @Provides
  @IntoSet
  fun ebookReaderEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookReader> { key ->
    NavEntry(key) { EbookReaderScreen(key.documentId) }
  }

  @Provides
  @IntoSet
  fun combinedLibraryEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.CombinedLibrary> { key ->
    NavEntry(key) { CombinedLibraryScreen() }
  }

  @Provides
  @IntoSet
  fun conversionsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.Conversions> { key ->
    NavEntry(key) { ConversionsScreen() }
  }

  @Provides
  @IntoSet
  fun voicesEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.Voices> { key ->
    NavEntry(key) { voice.features.ebook.voices.VoicesScreen() }
  }

  @Provides
  @IntoSet
  fun captionsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.Captions> { key ->
    NavEntry(key) { voice.features.ebook.captions.CaptionsScreen() }
  }

  @Provides
  @IntoSet
  fun importBooksEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.ImportBooks> { key ->
    NavEntry(key) { ImportBooksScreen(key.folders, key.onlyNew, key.next, key.files) }
  }

  @Provides
  @IntoSet
  fun addEbooksEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.AddEbooks> { key ->
    NavEntry(key) { AddEbooksScreen() }
  }

  @Provides
  @IntoSet
  fun ebookImportSettingsEntry(): NavEntryProvider<*> = NavEntryProvider<Destination.EbookImportSettings> { key ->
    NavEntry(key) { ImportSettingsScreen() }
  }
}
