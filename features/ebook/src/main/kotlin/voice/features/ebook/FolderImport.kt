package voice.features.ebook

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
    preferences.addImportedFolder(treeUri.toString())
    val root = fileFactory.create(DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)).toString())
    val enabled = preferences.enabledFormats.value
    val extensions = enabled.flatMap { repository.extensionsOf(it) }.toSet()
    val excluded = excludedBooks.all()

    val audio = root.children.flatMap { it.bookRoots() }.map { book ->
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
        val registered = audiobookFolders.all().first()[FolderType.Root].orEmpty().any { it.uri == treeUri }
        if (!registered) audiobookFolders.add(treeUri, FolderType.Root)
        mediaScanTrigger.scan(restartIfScanning = true)
      }
      done += keep.count { !it.alreadyImported }
    }
    done
  }

  private fun CachedDocumentFile.displayName(): String = name?.let { if (isFile) it.substringBeforeLast('.') else it } ?: "Book"
}

/** Shows what a folder holds, with a tick per book, then imports the ticked ones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderImportSheet(
  treeUris: List<Uri>,
  onlyNew: Boolean,
  onDone: (String?) -> Unit,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val importer = graph.folderImporter
  val scope = rememberCoroutineScope()
  var found by remember { mutableStateOf<List<Pair<Uri, FoundBook>>?>(null) }
  var chosen by remember { mutableStateOf(setOf<String>()) }
  var importing by remember { mutableStateOf<Pair<Int, Int>?>(null) }

  LaunchedEffect(treeUris) {
    val all = treeUris.flatMap { tree -> runCatching { importer.discover(tree) }.getOrDefault(emptyList()).map { tree to it } }
      .filter { (_, book) -> !onlyNew || !book.alreadyImported }
    found = all
    chosen = all.filter { (_, book) -> !book.alreadyImported }.map { it.second.uri }.toSet() +
      all.filter { (_, book) -> book.alreadyImported }.map { it.second.uri }
  }

  ModalBottomSheet(
    onDismissRequest = { onDone(null) },
    containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(if (onlyNew) "New books" else "Found in this folder", style = MaterialTheme.typography.titleLarge)
      val list = found
      if (list == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.padding(end = 12.dp), strokeWidth = 2.dp)
          Text("Looking for books…", color = RavenTheme.colors.caption)
        }
        return@Column
      }
      if (list.isEmpty()) {
        Text(if (onlyNew) "No new books." else "No books found.", color = RavenTheme.colors.caption)
        return@Column
      }
      LazyColumn(Modifier.heightIn(max = 420.dp)) {
        listOf(false to "E-books", true to "Audiobooks").forEach { (audio, title) ->
          val group = list.filter { it.second.isAudio == audio }
          if (group.isNotEmpty()) {
            item(key = "h$audio") {
              Text("$title · ${group.size}", Modifier.padding(top = 12.dp, bottom = 4.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
            }
            items(group, key = { it.second.uri }) { (_, book) ->
              Row(
                Modifier.fillMaxWidth().clickable {
                  chosen = if (book.uri in chosen) chosen - book.uri else chosen + book.uri
                },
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
      importing?.let { (done, total) -> Text("Importing $done of $total…", color = RavenTheme.colors.caption) }
      val newCount = list.count { it.second.uri in chosen && !it.second.alreadyImported }
      Button(
        onClick = {
          scope.launch {
            var imported = 0
            list.groupBy { it.first }.forEach { (tree, books) ->
              imported += importer.import(tree, books.map { it.second }, chosen) { done, total -> importing = done to total }
            }
            importing = null
            onDone(if (imported == 1) "1 book added" else "$imported books added")
          }
        },
        enabled = importing == null,
        modifier = Modifier.fillMaxWidth(),
      ) { Text(if (newCount == 0) "Save choices" else if (newCount == 1) "Import 1 book" else "Import $newCount books") }
    }
  }
}
