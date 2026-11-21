package voice.features.ebook

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.InterfacePreferences
import voice.core.data.LibraryLayout
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.core.ui.R as UiR

/** Same order, labels and icons as the audiobook library's filters. */
internal enum class ReadingCategory(val label: String, val icon: Int) {
  NotStarted("Not started", UiR.drawable.ic_mage_inbox),
  InProgress("In Progress", UiR.drawable.ic_mage_chart_15),
  Completed("Completed", UiR.drawable.ic_mage_inbox_check),
}

internal fun ReadingProgress?.category(): ReadingCategory = when {
  this == null || progress <= 0f -> ReadingCategory.NotStarted
  progress >= 0.98f -> ReadingCategory.Completed
  else -> ReadingCategory.InProgress
}

private enum class ImportDestination(val label: String) {
  Ebook("E-book Library"),
  Audiobook("Audiobook Library"),
  Both("Both libraries"),
}

private sealed interface PickedSource {
  data class Files(val uris: List<Uri>) : PickedSource

  data class Folder(val uri: Uri) : PickedSource
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EbookLibraryScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val scope = rememberCoroutineScope()
  val documents by remember { repository.documents(Libraries.EBOOK) }.collectAsState()
  val progress by remember { repository.progress() }.collectAsState()
  val conversions by remember { graph.audiobookConverter.allConversions() }.collectAsState(initial = emptyList())
  val prefs by remember { graph.ebookInterfacePreferences.data }.collectAsState(initial = InterfacePreferences())
  val enabledFormats by graph.ebookPreferences.enabledFormats.collectAsState()
  var choosingLibrary by remember { mutableStateOf(false) }
  var picked by remember { mutableStateOf<PickedSource?>(null) }
  var importing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
  var message by remember { mutableStateOf<String?>(null) }
  var actionsFor by remember { mutableStateOf<SourceDocument?>(null) }
  var convertFor by remember { mutableStateOf<SourceDocument?>(null) }
  var addMenu by remember { mutableStateOf(false) }
  var sorting by remember { mutableStateOf(false) }
  val sort by graph.ebookPreferences.sort.collectAsState()

  val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
    if (uris.isNotEmpty()) picked = PickedSource.Files(uris)
  }
  val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) picked = PickedSource.Folder(uri)
  }
  val mimeTypes = (
    enabledFormats.flatMap { it.mimeTypes } +
      if (enabledFormats.any { it == DocumentFormat.MARKDOWN || it == DocumentFormat.TXT }) listOf("text/*") else emptyList()
    ).distinct().toTypedArray()

  if (choosingLibrary) LibraryChooserSheet(Libraries.EBOOK) { choosingLibrary = false }

  fun runImport(
    source: PickedSource,
    destination: ImportDestination,
  ) {
    scope.launch {
      val toEbook = destination != ImportDestination.Audiobook
      val results = when (source) {
        is PickedSource.Files -> source.uris.mapIndexed { index, uri ->
          importing = index to source.uris.size
          repository.import(uri, addToEbookLibrary = toEbook)
        }
        is PickedSource.Folder -> repository.importFolder(source.uri, toEbook) { done, total -> importing = done to total }
      }
      importing = null
      val added = results.filterIsInstance<ImportResult.Imported>()
      val rejected = results.filterIsInstance<ImportResult.Rejected>()
      message = when {
        results.isEmpty() -> "No books found."
        rejected.isEmpty() -> null
        added.isEmpty() -> rejected.first().reason
        else -> "${added.size} added · ${rejected.size} skipped"
      }
      if (destination != ImportDestination.Ebook && added.size == 1) convertFor = added.single().document
    }
  }

  picked?.let { source ->
    AlertDialog(
      onDismissRequest = { picked = null },
      title = { Text("Add to") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          ImportDestination.entries.forEach { destination ->
            Surface(
              onClick = {
                picked = null
                runImport(source, destination)
              },
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, RavenTheme.colors.borderMild),
              color = RavenTheme.colors.bgMain,
            ) {
              Text(destination.label, Modifier.fillMaxWidth().padding(14.dp), color = RavenTheme.colors.title)
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = { TextButton(onClick = { picked = null }) { Text("Cancel") } },
    )
  }

  message?.let {
    AlertDialog(
      onDismissRequest = { message = null },
      text = { Text(it) },
      confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
    )
  }

  if (addMenu) {
    ModalBottomSheet(
      onDismissRequest = { addMenu = false },
      containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
        Text("Import", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        SheetAction(UiR.drawable.ic_mage_file_plus, "Books") {
          addMenu = false
          if (mimeTypes.isEmpty()) message = "All book types are off in Settings." else filePicker.launch(mimeTypes)
        }
        SheetAction(UiR.drawable.ic_mage_folder_plus, "A folder of books") {
          addMenu = false
          folderPicker.launch(null)
        }
      }
    }
  }

  convertFor?.let { document -> ConvertToAudiobookSheet(document, onDismiss = { convertFor = null }) }

  if (sorting) {
    ModalBottomSheet(
      onDismissRequest = { sorting = false },
      containerColor = RavenTheme.colors.bgMain,
      contentColor = RavenTheme.colors.title,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
        Text("Sort", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        EbookSort.entries.forEach { option ->
          Row(
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable {
                graph.ebookPreferences.setSort(option)
                sorting = false
              }
              .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(option.label, Modifier.weight(1f), fontSize = 15.sp, color = if (option == sort) RavenTheme.colors.primary else RavenTheme.colors.title)
            if (option == sort) MageIcon(UiR.drawable.ic_mage_check, null, size = 20.dp, tint = RavenTheme.colors.primary)
          }
        }
      }
    }
  }

  actionsFor?.let { document ->
    val audiobook = conversions.firstOrNull { it.documentId == document.id && it.status == "done" }
    ModalBottomSheet(
      onDismissRequest = { actionsFor = null },
      containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
          EbookCover(document, Modifier.width(56.dp))
          Spacer(Modifier.width(16.dp))
          Column {
            Text(document.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            document.author?.let { Text(it, color = RavenTheme.colors.caption, fontSize = 13.sp) }
          }
        }
        SheetAction(UiR.drawable.ic_mage_book_text, "Read") {
          actionsFor = null
          graph.ebookNavigator.goTo(Destination.EbookReader(document.id))
        }
        if (audiobook != null) {
          SheetAction(UiR.drawable.ic_mage_heaphone, "Open audiobook") {
            actionsFor = null
            graph.ebookNavigator.goTo(Destination.BookDetails(BookId(audiobook.audiobookFolderUri)))
          }
        }
        SheetAction(UiR.drawable.ic_mage_sound_waves, if (audiobook == null) "Make audiobook" else "Add chapters to audiobook") {
          actionsFor = null
          convertFor = document
        }
        val read = progress.firstOrNull { it.documentId == document.id }?.progress ?: 0f
        if (read < 0.98f) {
          SheetAction(UiR.drawable.ic_mage_check_circle, "Mark as completed") {
            actionsFor = null
            scope.launch { repository.markProgress(document, finished = true) }
          }
        }
        if (read > 0f) {
          SheetAction(UiR.drawable.ic_mage_refresh, "Mark as not started") {
            actionsFor = null
            scope.launch { repository.markProgress(document, finished = false) }
          }
        }
        SheetAction(UiR.drawable.ic_mage_trash, "Remove from E-book Library") {
          actionsFor = null
          scope.launch { repository.removeFromEbookLibrary(document.id) }
        }
      }
    }
  }

  RavenScreen {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(
        Modifier.weight(1f).clickable(onClickLabel = "Choose library") { choosingLibrary = true },
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("E-book Library", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(4.dp))
        MageIcon(UiR.drawable.ic_mage_chevron_down, null, size = 20.dp)
      }
      IconButton(onClick = { sorting = true }, modifier = Modifier.size(40.dp)) {
        voice.core.ui.DesignIcon("library_fluent_arrow_sort24_regular", "Sort", Modifier.size(24.dp), RavenTheme.colors.title)
      }
      IconAction(UiR.drawable.ic_mage_sound_waves, "Audiobook making") { graph.ebookNavigator.goTo(Destination.Conversions) }
      IconAction(UiR.drawable.ic_mage_plus, "Import books") { addMenu = true }
      // Without the bottom dock (minimal interface), Settings must still be one tap away.
      if (prefs.mode != voice.core.data.InterfaceMode.DEFAULT) {
        IconAction(UiR.drawable.ic_mage_settings, "Settings") { graph.ebookNavigator.goTo(Destination.Settings) }
      }
    }
    importing?.let { (done, total) ->
      LinearProgressIndicator(
        progress = { if (total > 0) done.toFloat() / total else 0f },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
      )
    }
    val list = documents ?: return@RavenScreen
    val progressById = progress.associateBy { it.documentId }
    val pager = rememberPagerState(initialPage = 0) { ReadingCategory.entries.size }
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ReadingCategory.entries.forEachIndexed { index, category ->
        CategoryChip(category, selected = pager.targetPage == index, modifier = Modifier.weight(1f)) {
          scope.launch { pager.animateScrollToPage(index) }
        }
      }
    }
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
      val category = ReadingCategory.entries[page]
      val books = list.filter { progressById[it.id].category() == category }
        .let { inCategory ->
          when (sort) {
            EbookSort.Recent -> inCategory.sortedByDescending { progressById[it.id]?.lastOpenedAt ?: it.addedAt }
            EbookSort.Title -> inCategory.sortedBy { it.title.lowercase() }
            EbookSort.Author -> inCategory.sortedBy { it.author?.lowercase() ?: "\uFFFF" }
            EbookSort.Added -> inCategory.sortedByDescending { it.addedAt }
          }
        }
      if (books.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(if (list.isEmpty()) "No books yet" else "Nothing here", color = RavenTheme.colors.caption)
        }
      } else {
        EbookShelf(
          books = books,
          layout = prefs.layout,
          progressById = progressById,
          conversions = conversions,
          onOpen = { graph.ebookNavigator.goTo(Destination.EbookDetails(it.id)) },
          onMore = { actionsFor = it },
        )
      }
    }
  }
}

/** Mirrors the audiobook library's layouts, with portrait covers. */
@Composable
private fun EbookShelf(
  books: List<SourceDocument>,
  layout: LibraryLayout,
  progressById: Map<String, ReadingProgress>,
  conversions: List<AudiobookConversion>,
  onOpen: (SourceDocument) -> Unit,
  onMore: (SourceDocument) -> Unit,
) {
  val columns = when (layout) {
    LibraryLayout.ROW -> 1
    LibraryLayout.GRID_3 -> 3
    else -> 2
  }
  val shelf = layout == LibraryLayout.WOOD_SHELF || layout == LibraryLayout.ADAPTIVE_SHELF
  LazyColumn(
    Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp),
    verticalArrangement = Arrangement.spacedBy(if (shelf) 8.dp else 16.dp),
  ) {
    books.chunked(columns).forEach { row ->
      item(key = row.first().id) {
        Column {
          Row(
            Modifier.fillMaxWidth().padding(horizontal = if (shelf) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = if (shelf) Alignment.Bottom else Alignment.Top,
          ) {
            row.forEach { document ->
              Box(Modifier.weight(1f)) {
                val hasAudio = conversions.any { it.documentId == document.id && it.status == "done" }
                if (columns == 1) {
                  BookRow(document, progressById[document.id], hasAudio, onOpen, onMore)
                } else {
                  BookTile(document, progressById[document.id], hasAudio, showTitle = !shelf, onOpen, onMore)
                }
              }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
          }
          if (layout == LibraryLayout.WOOD_SHELF) {
            voice.core.ui.WoodPanel(Modifier.fillMaxWidth().height(18.dp), ledge = true)
          } else if (shelf) {
            Box(
              Modifier
                .fillMaxWidth()
                .height(12.dp)
                .shadow(3.dp, RoundedCornerShape(3.dp))
                .background(RavenTheme.colors.bgTertiary, RoundedCornerShape(3.dp)),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CategoryChip(
  category: ReadingCategory,
  selected: Boolean,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val colors = RavenTheme.colors
  Surface(
    modifier = modifier.clickable(onClick = onClick),
    shape = RoundedCornerShape(88.dp),
    color = if (selected) colors.active else colors.bgSecondary,
    contentColor = if (selected) colors.inverse else colors.subTitle,
  ) {
    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
      Icon(painterResource(category.icon), null, Modifier.size(14.dp))
      Spacer(Modifier.width(4.dp))
      Text(category.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.06).sp)
    }
  }
}

@Composable
private fun SheetAction(
  icon: Int,
  label: String,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    MageIcon(icon, null, size = 22.dp)
    Spacer(Modifier.width(16.dp))
    Text(label, fontSize = 15.sp, color = RavenTheme.colors.title)
  }
}

@Composable
private fun AudioBadge(modifier: Modifier) {
  Box(
    modifier
      .size(26.dp)
      .clip(CircleShape)
      .background(RavenTheme.colors.primary),
    contentAlignment = Alignment.Center,
  ) {
    MageIcon(UiR.drawable.ic_mage_heaphone, "Has audiobook", size = 15.dp, tint = RavenTheme.colors.white)
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(
  document: SourceDocument,
  progress: ReadingProgress?,
  hasAudio: Boolean,
  showTitle: Boolean,
  onOpen: (SourceDocument) -> Unit,
  onMore: (SourceDocument) -> Unit,
) {
  Column(Modifier.combinedClickable(onClick = { onOpen(document) }, onLongClick = { onMore(document) })) {
    Box {
      EbookCover(document, Modifier.fillMaxWidth())
      if (hasAudio) AudioBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
    if (progress != null && progress.progress in 0.01f..0.98f) {
      LinearProgressIndicator(
        progress = { progress.progress },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(MaterialTheme.shapes.small),
        drawStopIndicator = {},
      )
    }
    if (showTitle) {
      Text(
        document.title,
        Modifier.padding(top = 6.dp),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.Medium,
        style = MaterialTheme.typography.bodyLarge,
      )
      document.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = RavenTheme.colors.caption) }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
  document: SourceDocument,
  progress: ReadingProgress?,
  hasAudio: Boolean,
  onOpen: (SourceDocument) -> Unit,
  onMore: (SourceDocument) -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(document) }, onLongClick = { onMore(document) }),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.width(64.dp)) {
      EbookCover(document, Modifier.fillMaxWidth())
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(document.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge)
      document.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = RavenTheme.colors.caption) }
      if (progress != null && progress.progress > 0f) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          LinearProgressIndicator(
            progress = { progress.progress },
            modifier = Modifier.weight(1f).height(4.dp).clip(MaterialTheme.shapes.small),
            drawStopIndicator = {},
          )
          Spacer(Modifier.width(8.dp))
          Text("${(progress.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = RavenTheme.colors.caption)
        }
      }
    }
    if (hasAudio) AudioBadge(Modifier.padding(start = 8.dp))
  }
}
