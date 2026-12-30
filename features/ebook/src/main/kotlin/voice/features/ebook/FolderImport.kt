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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.withTimeoutOrNull
import voice.core.common.rootGraphAs
import voice.core.data.audioFileCount
import voice.core.data.bookRoots
import voice.core.data.isAudioFileName
import voice.core.data.ebook.EbookDao
import voice.core.data.ebook.Libraries
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.DocumentFileWithUri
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
  /** Why Raven cannot import this file, or null when it can. */
  val problem: String? = null,
  /** The listener added this audio file on its own before, so the folder must not add it again. */
  val addedAsFile: Boolean = false,
)

/** How many books an import added, and the files that Raven could not add, each with the reason. */
data class ImportOutcome(
  val added: Int,
  val failures: List<String>,
) {
  operator fun plus(other: ImportOutcome) = ImportOutcome(added + other.added, failures + other.failures)
}

/** One document has different addresses when it comes from a folder and from the file picker. */
internal fun sameDocument(
  first: String,
  second: String,
): Boolean {
  if (first == second) return true
  fun key(uri: String) = runCatching { Uri.parse(uri).let { it.authority!! to DocumentsContract.getDocumentId(it) } }.getOrNull()
  val key = key(first) ?: return false
  return key == key(second)
}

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
    val active = bookRepository.all().map { it.id.value }.toSet()
    val documents = dao.allDocuments()

    // Each folder of audio is one book. A chosen folder that holds audio itself is one book.
    val audio = root.bookRoots().filter { it.isFile || it.audioFileCount() > 0 }.map { book ->
      val addedAsFile = book.isFile && active.any { it != book.uri && sameDocument(it, book.uri) }
      FoundBook(
        uri = book.uri,
        name = book.displayName(),
        isAudio = true,
        alreadyImported = addedAsFile || book.uri !in excluded && book.uri in active,
        addedAsFile = addedAsFile,
      )
    }
    val texts = root.walk()
      .filter { it.isFile && it.name?.substringAfterLast('.', "")?.lowercase() in extensions }
      .toList()
      .map { file ->
        val known = documents.firstOrNull { sameDocument(it.sourceUri, file.uri) }
        FoundBook(
          uri = known?.sourceUri ?: file.uri,
          name = file.name?.substringBeforeLast('.') ?: "Book",
          isAudio = false,
          alreadyImported = known?.let { inLibrary(it.id) } == true,
        )
      }
    texts + audio
  }

  /** Sorts the picked files into audiobooks, e-books and files that Raven cannot open. */
  suspend fun discoverFiles(uris: List<Uri>): List<FoundBook> = withContext(Dispatchers.IO) {
    val documents = dao.allDocuments()
    val active = bookRepository.all().map { it.id.value }
    val excluded = excludedBooks.all()
    val extensions = DocumentFormat.entries.flatMap { repository.extensionsOf(it) }.toSet()
    uris.map { uri ->
      try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      } catch (_: SecurityException) {
        // The provider does not give lasting access; the import reports a file it cannot read.
      }
      val address = uri.toString()
      val fileName = fileFactory.create(address).name ?: uri.lastPathSegment.orEmpty()
      val extension = fileName.substringAfterLast('.', "").lowercase()
      val name = fileName.substringBeforeLast('.').ifBlank { "Book" }
      when {
        isAudioFileName(fileName) -> {
          val inLibrary = active.firstOrNull { it !in excluded && sameDocument(it, address) }
          val skipped = excluded.firstOrNull { sameDocument(it, address) }
          FoundBook(inLibrary ?: skipped ?: address, name, isAudio = true, alreadyImported = inLibrary != null)
        }
        extension in extensions || extension.isEmpty() -> {
          val known = documents.firstOrNull { sameDocument(it.sourceUri, address) }
          FoundBook(known?.sourceUri ?: address, name, isAudio = false, alreadyImported = known?.let { inLibrary(it.id) } == true)
        }
        else -> FoundBook(address, fileName, isAudio = false, alreadyImported = false, problem = "Raven cannot open .$extension files.")
      }
    }
  }

  /** Imports the picked files that are still ticked. Each audio file is one book. */
  suspend fun importFiles(
    found: List<FoundBook>,
    chosen: Set<String>,
    onProgress: (Int, Int) -> Unit,
  ): ImportOutcome = withContext(Dispatchers.IO) {
    val wanted = found.filter { it.uri in chosen && !it.alreadyImported && it.problem == null }
    val (audio, texts) = wanted.partition { it.isAudio }
    val outcome = importTexts(texts, onProgress)
    if (audio.isEmpty()) return@withContext outcome
    val excluded = excludedBooks.all()
    // A book that the listener once unticked in a folder comes back from that folder.
    val (skipped, new) = audio.partition { it.uri in excluded }
    excludedBooks.include(skipped.map { it.uri })
    new.forEach { audiobookFolders.add(Uri.parse(it.uri), FolderType.SingleFile) }
    val missing = awaitRegistered(new.map { it.uri })
    mediaScanTrigger.scan(restartIfScanning = true)
    outcome + ImportOutcome(
      added = audio.size - missing.size,
      failures = new.filter { it.uri in missing }.map { "${it.name}: Raven cannot keep access to this file. Copy it to this phone and try again." },
    )
  }

  private suspend fun inLibrary(documentId: String) = Libraries.EBOOK in dao.libraries(documentId)

  private suspend fun importTexts(
    texts: List<FoundBook>,
    onProgress: (Int, Int) -> Unit,
  ): ImportOutcome {
    var done = 0
    val failures = mutableListOf<String>()
    texts.forEach { book ->
      onProgress(done, texts.size)
      when (val result = repository.import(Uri.parse(book.uri), addToEbookLibrary = true)) {
        is ImportResult.Imported -> done++
        is ImportResult.Rejected -> failures += "${book.name}: ${result.reason}"
      }
    }
    return ImportOutcome(done, failures)
  }

  /** Saving an address is asynchronous, and a scan that starts first misses it. Returns the ones not saved. */
  private suspend fun awaitRegistered(uris: List<String>): Set<String> {
    fun Map<FolderType, List<DocumentFileWithUri>>.missing() = uris.toSet() - values.flatten().map { it.uri.toString() }.toSet()
    withTimeoutOrNull(3000) { audiobookFolders.all().first { it.missing().isEmpty() } }
    return audiobookFolders.all().first().missing()
  }

  /** Imports the chosen books; unticked audiobooks in this folder are skipped by future scans. */
  suspend fun import(
    treeUri: Uri,
    found: List<FoundBook>,
    chosen: Set<String>,
    onProgress: (Int, Int) -> Unit,
  ): ImportOutcome = withContext(Dispatchers.IO) {
    if (found.any { !it.isAudio }) preferences.addImportedFolder(treeUri.toString())
    val texts = found.filter { !it.isAudio && it.uri in chosen && !it.alreadyImported }
    var outcome = importTexts(texts, onProgress)
    val audio = found.filter { it.isAudio }
    if (audio.isNotEmpty()) {
      val (keep, skip) = audio.partition { it.uri in chosen && !it.addedAsFile }
      excludedBooks.exclude(skip.map { it.uri })
      excludedBooks.include(keep.map { it.uri })
      if (keep.isNotEmpty()) {
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)).toString()
        val type = if (audio.any { it.uri == rootUri }) FolderType.SingleFolder else FolderType.Root
        val registered = audiobookFolders.all().first().values.flatten().any { it.uri == treeUri }
        if (!registered) {
          audiobookFolders.add(treeUri, type)
          if (awaitRegistered(listOf(treeUri.toString())).isNotEmpty()) {
            return@withContext outcome + ImportOutcome(0, listOf("Raven cannot keep access to this folder. Choose the folder again."))
          }
        }
        mediaScanTrigger.scan(restartIfScanning = true)
      }
      outcome += ImportOutcome(keep.count { !it.alreadyImported }, emptyList())
    }
    outcome
  }

  private fun CachedDocumentFile.displayName(): String = name?.let { if (isFile) it.substringBeforeLast('.') else it } ?: "Book"
}

/**
 * Every book found in the chosen folders, or the picked files, each with a tick, all ticked at first. Unticked books
 * stay out of the library, and later scans skip them too.
 */
@Composable
fun ImportBooksScreen(
  folders: List<String>,
  onlyNew: Boolean,
  next: Destination.ImportNext,
  files: List<String> = emptyList(),
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val importer = graph.folderImporter
  val scope = rememberCoroutineScope()
  val treeUris = remember(folders) { folders.map(Uri::parse) }
  var found by remember { mutableStateOf<List<Pair<Uri, FoundBook>>?>(null) }
  var chosen by remember { mutableStateOf(setOf<String>()) }
  var failures by remember { mutableStateOf(emptyList<String>()) }
  var importing by remember { mutableStateOf<Pair<Int, Int>?>(null) }

  LaunchedEffect(treeUris, files) {
    val picked = if (files.isEmpty()) emptyList() else importer.discoverFiles(files.map(Uri::parse)).map { Uri.EMPTY to it }
    val all = picked + treeUris.flatMap { tree -> runCatching { importer.discover(tree) }.getOrDefault(emptyList()).map { tree to it } }
      .filter { (_, book) -> !onlyNew || !book.alreadyImported }
      .distinctBy { it.second.uri }
    found = all
    chosen = all.filter { it.second.problem == null }.map { it.second.uri }.toSet()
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

  fun finishWithChosen() {
    val kept = found.orEmpty().map { it.second }.filter { it.uri in chosen }
    finish(importedAudio = kept.any { it.isAudio }, importedText = kept.any { !it.isAudio })
  }

  if (failures.isNotEmpty()) {
    AlertDialog(
      onDismissRequest = { failures = emptyList(); finishWithChosen() },
      title = { Text(if (failures.size == 1) "1 book was not added" else "${failures.size} books were not added") },
      text = { Text(failures.joinToString("\n\n"), Modifier.verticalScroll(rememberScrollState())) },
      confirmButton = { TextButton(onClick = { failures = emptyList(); finishWithChosen() }) { Text("OK") } },
    )
  }

  RavenScreen {
    ScreenHeader(if (onlyNew) "New books" else if (files.isNotEmpty()) "Add files" else "Books found", onBack = { graph.ebookNavigator.goBack() })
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
            val group = list.filter { it.second.isAudio == audio && it.second.problem == null }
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
          val problems = list.filter { it.second.problem != null }
          if (problems.isNotEmpty()) {
            item(key = "problems") {
              Text("Not supported · ${problems.size}", Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
            }
            items(problems, key = { it.second.uri }) { (_, file) ->
              Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
                Text(file.problem.orEmpty(), fontSize = 12.sp, color = RavenTheme.colors.caption)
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
              var outcome = ImportOutcome(0, emptyList())
              list.groupBy { it.first }.forEach { (tree, group) ->
                val books = group.map { it.second }
                val progress = { done: Int, total: Int -> importing = done to total }
                outcome += if (tree == Uri.EMPTY) importer.importFiles(books, chosen, progress) else importer.import(tree, books, chosen, progress)
              }
              Timing.mark("import.done added=${outcome.added}")
              importing = null
              failures = outcome.failures
              if (failures.isEmpty()) finishWithChosen()
            }
          },
          enabled = importing == null && failures.isEmpty(),
          modifier = Modifier.fillMaxWidth().height(48.dp),
          shape = RoundedCornerShape(12.dp),
        ) {
          Text(
            when {
              list.all { it.second.problem != null } -> "Continue"
              newCount == 0 -> if (files.isEmpty()) "Save choices" else "Continue"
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
  val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
    if (uris.isNotEmpty()) {
      graph.ebookNavigator.goTo(
        Destination.ImportBooks(emptyList(), onlyNew = false, next = Destination.ImportNext.FinishOnboarding, files = uris.map { it.toString() }),
      )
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
        "Choose a folder of EPUB, PDF, Word or text books, or pick single files. Raven reads them, and can make audiobooks from them on your phone.",
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RavenTheme.colors.caption,
      )
      Text("You can add more books later in Book folders.", fontSize = 14.sp, lineHeight = 20.sp, color = RavenTheme.colors.caption)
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
      OutlinedButton(
        onClick = {
          try {
            filePicker.launch(arrayOf("*/*"))
          } catch (_: android.content.ActivityNotFoundException) {
            // No file manager on this phone; the listener can still skip.
          }
        },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
      ) { Text("Choose files") }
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
