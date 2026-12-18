package voice.features.ebook

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import voice.navigation.Destination
import voice.core.ui.R as UiR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.audioFileCount
import voice.core.data.bookRoots
import voice.core.data.ebook.EbookDao
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.core.data.repo.BookRepository
import voice.core.documentfile.CachedDocumentFile
import voice.core.documentfile.CachedDocumentFileFactory
import voice.core.documentfile.walk
import voice.core.scanner.ExcludedBooks
import voice.core.scanner.MediaScanTrigger
import voice.core.ui.RavenTheme

/** A book found in a folder. Text goes to the E-book Library, audio to the Audiobook Library. */
data class FoundBook(
  val uri: String,
  val name: String,
  val isAudio: Boolean,
  val alreadyImported: Boolean,
)

/** Finds the books in a folder and imports the ones the listener keeps ticked. */
@Inject
class FolderImporter(
  private val context: Context,
  private val repository: EbookRepository,
  private val dao: EbookDao,
  private val preferences: EbookPreferences,
  private val fileFactory: CachedDocumentFileFactory,
  private val audiobookFolders: AudiobookFolders,
  private val bookRepository: BookRepository,
  private val excludedBooks: ExcludedBooks,
  private val mediaScanTrigger: MediaScanTrigger,
) {

  suspend fun discover(treeUri: Uri): List<FoundBook> = withContext(Dispatchers.IO) {
    try {
      context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (_: SecurityException) {
      // Already granted, or the provider does not support it; reading still works this session.
    }
    val root = fileFactory.create(DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)).toString())
    val enabled = preferences.enabledFormats.value
    val extensions = enabled.flatMap { repository.extensionsOf(it) }.toSet()
    val excluded = excludedBooks.all()

    // Each folder of audio is one book. A chosen folder that holds audio itself is one book.
    val audio = root.bookRoots().filter { it.isFile || it.audioFileCount() > 0 }.map { book ->
      FoundBook(
        uri = book.uri,
        name = book.displayName(),
        isAudio = true,
        alreadyImported = book.uri !in excluded && bookRepository.get(BookId(book.uri)) != null,
      )
    }
    val texts = root.walk()
      .filter { it.isFile && it.name?.substringAfterLast('.', "")?.lowercase() in extensions }
      .toList()
      .map { file ->
        FoundBook(
          uri = file.uri,
          name = file.name?.substringBeforeLast('.') ?: "Book",
          isAudio = false,
          alreadyImported = dao.documentBySource(file.uri) != null,
        )
      }
    texts + audio
  }

  /** Imports the chosen books; unticked audiobooks in this folder are skipped by future scans. */
  suspend fun import(
    treeUri: Uri,
    found: List<FoundBook>,
    chosen: Set<String>,
    onProgress: (Int, Int) -> Unit,
  ): Int = withContext(Dispatchers.IO) {
    if (found.any { !it.isAudio }) preferences.addImportedFolder(treeUri.toString())
    val texts = found.filter { !it.isAudio && it.uri in chosen && !it.alreadyImported }
    var done = 0
    texts.forEach { book ->
      onProgress(done, texts.size)
      if (repository.import(Uri.parse(book.uri), addToEbookLibrary = true) is ImportResult.Imported) done++
    }
    val audio = found.filter { it.isAudio }
    if (audio.isNotEmpty()) {
      val (keep, skip) = audio.partition { it.uri in chosen }
      excludedBooks.exclude(skip.map { it.uri })
      excludedBooks.include(keep.map { it.uri })
      if (keep.isNotEmpty()) {
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)).toString()
        val type = if (audio.any { it.uri == rootUri }) FolderType.SingleFolder else FolderType.Root
        val registered = audiobookFolders.all().first().values.flatten().any { it.uri == treeUri }
        if (!registered) audiobookFolders.add(treeUri, type)
        mediaScanTrigger.scan(restartIfScanning = true)
      }
      done += keep.count { !it.alreadyImported }
    }
    done
  }

  private fun CachedDocumentFile.displayName(): String = name?.let { if (isFile) it.substringBeforeLast('.') else it } ?: "Book"
}

/**
 * Every book found in the chosen folders, each with a tick, all ticked at first. Unticked books
 * stay out of the library, and later scans skip them too.
 */
@Composable
fun ImportBooksScreen(
  folders: List<String>,
  onlyNew: Boolean,
  next: Destination.ImportNext,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val importer = graph.folderImporter
  val scope = rememberCoroutineScope()
  val treeUris = remember(folders) { folders.map(Uri::parse) }
  var found by remember { mutableStateOf<List<Pair<Uri, FoundBook>>?>(null) }
  var chosen by remember { mutableStateOf(setOf<String>()) }
  var importing by remember { mutableStateOf<Pair<Int, Int>?>(null) }

  LaunchedEffect(treeUris) {
    val all = treeUris.flatMap { tree -> runCatching { importer.discover(tree) }.getOrDefault(emptyList()).map { tree to it } }
      .filter { (_, book) -> !onlyNew || !book.alreadyImported }
      .distinctBy { it.second.uri }
    found = all
    chosen = all.map { it.second.uri }.toSet()
  }

  fun finish(importedAudio: Boolean, importedText: Boolean) {
    // Both kinds from one folder land in the library that shows both.
    val library: Destination.Compose = when {
      importedAudio && importedText -> Destination.CombinedLibrary
      importedText -> Destination.EbookLibrary
      else -> Destination.BookOverview
    }
    if (importedAudio && importedText) graph.ebookPreferences.setLastLibrary(TOGETHER)
    when (next) {
      Destination.ImportNext.AddEbooks -> graph.ebookNavigator.goTo(Destination.AddEbooks)
      Destination.ImportNext.FinishOnboarding -> finishOnboarding(graph, scope, library)
      Destination.ImportNext.Library -> graph.ebookNavigator.setRoot(library)
    }
  }

  RavenScreen {
    ScreenHeader(if (onlyNew) "New books" else "Books found", onBack = { graph.ebookNavigator.goBack() })
    val list = found
    Column(Modifier.weight(1f).fillMaxWidth()) {
      when {
        list == null -> Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.padding(end = 12.dp).size(22.dp), strokeWidth = 2.dp)
          Text("Looking for audiobooks and e-books…", color = RavenTheme.colors.caption)
        }
        list.isEmpty() -> Text(
          if (onlyNew) "No new books." else "No audiobooks or e-books found in this folder.",
          Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
          color = RavenTheme.colors.caption,
        )
        else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
          listOf(true to "Audiobooks", false to "E-books").forEach { (audio, title) ->
            val group = list.filter { it.second.isAudio == audio }
            if (group.isNotEmpty()) {
              item(key = "h$audio") {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                  MageIcon(if (audio) UiR.drawable.ic_mage_heaphone else UiR.drawable.ic_mage_book_text, null, size = 18.dp, tint = RavenTheme.colors.caption)
                  Text("  $title · ${group.size}", Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
                  val uris = group.map { it.second.uri }.toSet()
                  val all = chosen.containsAll(uris)
                  TextButton(onClick = { chosen = if (all) chosen - uris else chosen + uris }) { Text(if (all) "Untick all" else "Tick all") }
                }
              }
              items(group, key = { it.second.uri }) { (_, book) ->
                Row(
                  Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(value = book.uri in chosen, role = Role.Checkbox) { checked ->
                      chosen = if (checked) chosen + book.uri else chosen - book.uri
                    }
                    .padding(vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Checkbox(checked = book.uri in chosen, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                  Column(Modifier.weight(1f)) {
                    Text(book.name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
                    if (book.alreadyImported) Text("Already in your library", fontSize = 12.sp, color = RavenTheme.colors.caption)
                  }
                }
              }
            }
          }
        }
      }
    }
    Column(
      Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      importing?.let { (done, total) -> Text("Importing $done of $total…", color = RavenTheme.colors.caption) }
      if (list != null) {
        val newCount = list.count { it.second.uri in chosen && !it.second.alreadyImported }
        Button(
          onClick = {
            scope.launch {
              importing = 0 to newCount
              val added = list.groupBy { it.first }.entries.sumOf { (tree, books) ->
                importer.import(tree, books.map { it.second }, chosen) { done, total -> importing = done to total }
              }
              Timing.mark("import.folders added=$added")
              importing = null
              finish(
                importedAudio = list.any { it.second.isAudio && it.second.uri in chosen },
                importedText = list.any { !it.second.isAudio && it.second.uri in chosen },
              )
            }
          },
          enabled = importing == null,
          modifier = Modifier.fillMaxWidth().height(48.dp),
          shape = RoundedCornerShape(12.dp),
        ) {
          Text(
            when {
              list.isEmpty() -> "Continue"
              newCount == 0 -> "Save choices"
              newCount == 1 -> "Import 1 book"
              else -> "Import $newCount books"
            },
          )
        }
      }
    }
  }
}

/** The onboarding step after audiobooks: a folder of e-books, or skip. */
@Composable
fun AddEbooksScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val scope = rememberCoroutineScope()
  val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) {
      graph.ebookNavigator.goTo(Destination.ImportBooks(listOf(uri.toString()), onlyNew = false, next = Destination.ImportNext.FinishOnboarding))
    }
  }
  RavenScreen {
    ScreenHeader("", onBack = { graph.ebookNavigator.goBack() })
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(Modifier.size(44.dp).clip(CircleShape).background(RavenTheme.colors.primaryFaint), contentAlignment = Alignment.Center) {
        MageIcon(UiR.drawable.ic_mage_book_text, null, size = 24.dp, tint = RavenTheme.colors.primary)
      }
      Spacer(Modifier.height(24.dp))
      Text("Add your e-books", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      Text(
        "Choose a folder of EPUB, PDF, Word or text books. Raven reads them, and can make audiobooks from them on your phone.",
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RavenTheme.colors.caption,
      )
      Text("You can add more folders later in Book folders.", fontSize = 14.sp, lineHeight = 20.sp, color = RavenTheme.colors.caption)
    }
    Column(
      Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = {
          try {
            folderPicker.launch(null)
          } catch (_: android.content.ActivityNotFoundException) {
            // No file manager on this phone; the listener can still skip.
          }
        },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
      ) { Text("Choose a folder") }
      TextButton(onClick = { finishOnboarding(graph, scope) }, modifier = Modifier.fillMaxWidth()) {
        Text("Skip for now", color = RavenTheme.colors.title)
      }
    }
  }
}

private fun finishOnboarding(
  graph: EbookGraph,
  scope: kotlinx.coroutines.CoroutineScope,
  library: Destination.Compose = Destination.BookOverview,
) {
  scope.launch { graph.ebookOnboardingCompleted.updateData { true } }
  graph.ebookNavigator.setRoot(library)
}
