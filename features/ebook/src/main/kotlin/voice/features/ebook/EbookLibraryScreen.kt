package voice.features.ebook

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination

private enum class ImportDestination(val label: String, val detail: String) {
  Ebook("E-book Library", "Read it in Raven's reader"),
  Audiobook("Audiobook Library", "Turn it into an audiobook with a voice on this device"),
  Both("Both libraries", "Read it, and also make an audiobook"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EbookLibraryScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val scope = rememberCoroutineScope()
  val documents by remember { repository.documents(Libraries.EBOOK) }.collectAsState(initial = null)
  val progress by remember { repository.progress() }.collectAsState(initial = emptyList())
  val conversions by remember { graph.audiobookConverter.allConversions() }.collectAsState(initial = emptyList())
  val enabledFormats by graph.ebookPreferences.enabledFormats.collectAsState()
  var choosingLibrary by remember { mutableStateOf(false) }
  var pickedUri by remember { mutableStateOf<Uri?>(null) }
  var message by remember { mutableStateOf<String?>(null) }
  var actionsFor by remember { mutableStateOf<SourceDocument?>(null) }
  var convertFor by remember { mutableStateOf<SourceDocument?>(null) }

  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) pickedUri = uri
  }
  val mimeTypes = enabledFormats.flatMap { it.mimeTypes } +
    (if (enabledFormats.any { it == DocumentFormat.MARKDOWN || it == DocumentFormat.TXT }) listOf("text/*") else emptyList())

  if (choosingLibrary) LibraryChooserSheet(Libraries.EBOOK) { choosingLibrary = false }

  pickedUri?.let { uri ->
    AlertDialog(
      onDismissRequest = { pickedUri = null },
      title = { Text("Add this book to") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          ImportDestination.entries.forEach { destination ->
            Surface(
              onClick = {
                pickedUri = null
                scope.launch {
                  val toEbook = destination != ImportDestination.Audiobook
                  when (val result = repository.import(uri, addToEbookLibrary = toEbook)) {
                    is ImportResult.Rejected -> message = result.reason
                    is ImportResult.Imported -> {
                      if (result.alreadyPresent) message = "This book is already in Raven."
                      if (destination != ImportDestination.Ebook) convertFor = result.document
                    }
                  }
                }
              },
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, RavenTheme.colors.borderMild),
              color = RavenTheme.colors.bgMain,
            ) {
              Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text(destination.label, color = RavenTheme.colors.title)
                Text(destination.detail, fontSize = 12.sp, color = RavenTheme.colors.caption)
              }
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = { TextButton(onClick = { pickedUri = null }) { Text("Cancel") } },
    )
  }

  message?.let {
    AlertDialog(
      onDismissRequest = { message = null },
      text = { Text(it) },
      confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
    )
  }

  convertFor?.let { document ->
    ConvertToAudiobookSheet(document, onDismiss = { convertFor = null })
  }

  actionsFor?.let { document ->
    val documentConversions = conversions.filter { it.documentId == document.id && it.status == "done" }
    ModalBottomSheet(
      onDismissRequest = { actionsFor = null },
      containerColor = RavenTheme.colors.bgMain,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          EbookCover(document, Modifier.width(64.dp))
          Spacer(Modifier.width(16.dp))
          Column {
            Text(document.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            document.author?.let { Text(it, color = RavenTheme.colors.caption, fontSize = 13.sp) }
            Text(
              "${DocumentFormat.valueOf(document.format).label} · ${document.chapterCount} ${if (document.format == DocumentFormat.PDF.name) "pages" else "chapters"}",
              color = RavenTheme.colors.caption,
              fontSize = 12.sp,
            )
          }
        }
        Spacer(Modifier.height(16.dp))
        SheetAction("Read") {
          actionsFor = null
          graph.ebookNavigator.goTo(Destination.EbookReader(document.id))
        }
        documentConversions.forEachIndexed { index, conversion ->
          SheetAction(if (documentConversions.size == 1) "Listen to the audiobook" else "Listen to audiobook ${index + 1} (${conversionScope(conversion)})") {
            actionsFor = null
            graph.ebookNavigator.goTo(Destination.BookDetails(BookId(conversion.audiobookFolderUri)))
          }
        }
        SheetAction("Make an audiobook") {
          actionsFor = null
          convertFor = document
        }
        SheetAction("Remove from E-book Library") {
          actionsFor = null
          scope.launch { repository.removeFromEbookLibrary(document.id) }
        }
      }
    }
  }

  Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(
        "E-book Library ▾",
        modifier = Modifier.weight(1f).combinedClickable(onClick = { choosingLibrary = true }),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Medium,
      )
      TextButton(onClick = { if (mimeTypes.isNotEmpty()) picker.launch(mimeTypes.distinct().toTypedArray()) else message = "All import formats are turned off in Settings." }) {
        Text("Import")
      }
    }
    val list = documents
    when {
      list == null -> Unit
      list.isEmpty() -> EmptyLibrary()
      else -> {
        val progressById = progress.associateBy { it.documentId }
        val recent = list.mapNotNull { doc -> progressById[doc.id]?.let { doc to it } }
          .sortedByDescending { it.second.lastOpenedAt }
          .take(10)
        LazyVerticalGrid(
          columns = GridCells.Adaptive(110.dp),
          contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
          horizontalArrangement = Arrangement.spacedBy(14.dp),
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          if (recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
              Column {
                SectionTitle("Continue reading")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                  items(recent, key = { it.first.id }) { (document, readingProgress) ->
                    ContinueCard(document, readingProgress) { graph.ebookNavigator.goTo(Destination.EbookReader(document.id)) }
                  }
                }
                Spacer(Modifier.height(8.dp))
                SectionTitle("All books")
              }
            }
          }
          items(list, key = { it.id }) { document ->
            BookTile(
              document = document,
              progress = progressById[document.id],
              hasAudiobook = conversions.any { it.documentId == document.id && it.status == "done" },
              onOpen = { graph.ebookNavigator.goTo(Destination.EbookReader(document.id)) },
              onMore = { actionsFor = document },
            )
          }
        }
      }
    }
  }
}

private fun conversionScope(conversion: AudiobookConversion): String =
  if (conversion.chapterIndices == "all") "whole book" else "${conversion.totalChapters} chapters"

@Composable
private fun SectionTitle(text: String) {
  Text(text, Modifier.padding(vertical = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetAction(
  label: String,
  onClick: () -> Unit,
) {
  Text(
    label,
    modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(vertical = 14.dp),
    fontSize = 15.sp,
    color = RavenTheme.colors.title,
  )
}

@Composable
private fun EmptyLibrary() {
  Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text("Your reading shelf is empty", style = MaterialTheme.typography.titleMedium, color = RavenTheme.colors.title)
      Spacer(Modifier.height(8.dp))
      Text(
        "Tap Import to add an EPUB, PDF, Word, text, or Markdown book. Raven reads it from where you keep it.",
        color = RavenTheme.colors.caption,
        fontSize = 14.sp,
      )
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueCard(
  document: SourceDocument,
  progress: ReadingProgress,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .width(260.dp)
      .combinedClickable(onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    EbookCover(document, Modifier.width(56.dp))
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(document.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = RavenTheme.colors.title)
      Spacer(Modifier.height(6.dp))
      LinearProgressIndicator(progress = { progress.progress }, modifier = Modifier.fillMaxWidth().height(4.dp))
      Text("${(progress.progress * 100).toInt()}% read", fontSize = 12.sp, color = RavenTheme.colors.caption)
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(
  document: SourceDocument,
  progress: ReadingProgress?,
  hasAudiobook: Boolean,
  onOpen: () -> Unit,
  onMore: () -> Unit,
) {
  Column(Modifier.combinedClickable(onClick = onOpen, onLongClick = onMore)) {
    Box {
      EbookCover(document, Modifier.fillMaxWidth())
      if (hasAudiobook) {
        Surface(
          modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
          shape = RoundedCornerShape(6.dp),
          color = RavenTheme.colors.primary,
        ) {
          Text("Audio", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, color = RavenTheme.colors.white)
        }
      }
    }
    Spacer(Modifier.height(6.dp))
    Text(document.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = RavenTheme.colors.title)
    document.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = RavenTheme.colors.caption) }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(readingStatus(progress), Modifier.weight(1f), fontSize = 11.sp, color = RavenTheme.colors.caption)
      Text("⋯", Modifier.combinedClickable(onClick = onMore).padding(horizontal = 6.dp), fontSize = 18.sp, color = RavenTheme.colors.caption)
    }
    if (progress != null && progress.progress > 0f) {
      LinearProgressIndicator(progress = { progress.progress }, modifier = Modifier.fillMaxWidth().height(3.dp))
    }
  }
}

private fun readingStatus(progress: ReadingProgress?): String = when {
  progress == null -> "Not started"
  progress.progress >= 0.98f -> "Finished"
  else -> "${(progress.progress * 100).toInt()}% read"
}
