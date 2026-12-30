package voice.features.ebook

import voice.core.ui.pressClickable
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import voice.core.ui.BadgeButton
import voice.core.ui.LocalInterfacePreferences
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import voice.core.ui.RavenSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.BookId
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EbookLibraryScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val scope = rememberCoroutineScope()
  val documents by remember { repository.documents(Libraries.EBOOK) }.collectAsState()
  val progress by remember { repository.progress() }.collectAsState()
  val conversions by remember { graph.audiobookConverter.allConversions() }.collectAsState(initial = emptyList())
  val prefs by remember { graph.ebookInterfacePreferences.data }.collectAsState(initial = LocalInterfacePreferences.current)
  var actionsFor by remember { mutableStateOf<SourceDocument?>(null) }
  var locationFor by remember { mutableStateOf<SourceDocument?>(null) }
  // Saved by id so the sheet is still open after the listener visits Voices and comes back.
  var convertForId by rememberSaveable { mutableStateOf<String?>(null) }
  val convertFor = convertForId?.let { id -> documents.orEmpty().firstOrNull { it.id == id } }
  var sorting by remember { mutableStateOf(false) }
  val sort by graph.ebookPreferences.sort.collectAsState()

  convertFor?.let { document -> ConvertToAudiobookSheet(document, onDismiss = { convertForId = null }) }

  if (sorting) {
    RavenSheet(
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
            if (option == sort) MageIcon(UiR.drawable.ic_mage_check_circle, null, size = 20.dp, tint = RavenTheme.colors.primary)
          }
        }
      }
    }
  }

  locationFor?.let { EbookFileLocationDialog(it, onDismiss = { locationFor = null }) }

  actionsFor?.let { document ->
    val audiobook = remember(document, conversions) { graph.audiobookConverter.audiobookId(document) }
    val read = progress.firstOrNull { it.documentId == document.id }?.progress ?: 0f
    voice.core.ui.BookActionsSheet(
      title = document.title,
      actions = listOfNotNull(
        voice.core.ui.BookActions.read(started = read > 0f) { graph.ebookNavigator.goTo(Destination.EbookReader(document.id)) },
        audiobook?.let { voice.core.ui.BookActions.listen { graph.ebookNavigator.goTo(Destination.BookDetails(it)) } },
        voice.core.ui.BookActions.makeAudio(audiobook != null) { convertForId = document.id },
        voice.core.ui.BookActions.markNotStarted { scope.launch { repository.markProgress(document, finished = false) } },
        voice.core.ui.BookActions.markCompleted { scope.launch { repository.markProgress(document, finished = true) } },
        voice.core.ui.BookActions.edit { graph.ebookNavigator.goTo(Destination.EbookEdit(document.id)) },
        voice.core.ui.BookActions.fileLocation { locationFor = document },
        voice.core.ui.BookActions.remove("Remove from Library") { scope.launch { repository.removeFromEbookLibrary(document.id) } },
      ),
      onDismiss = { actionsFor = null },
    )
  }

  RavenScreen {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("E-books", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
      IconButton(onClick = { sorting = true }, modifier = Modifier.size(40.dp)) {
        voice.core.ui.DesignIcon("library_fluent_arrow_sort24_regular", "Sort", Modifier.size(24.dp), RavenTheme.colors.title)
      }
      IconAction(UiR.drawable.ic_mage_search, "Search", modifier = Modifier.size(40.dp)) { graph.ebookNavigator.goTo(Destination.LibrarySearch) }
      IconAction(UiR.drawable.ic_mage_sound_waves, "Audiobook making", modifier = Modifier.size(40.dp)) { graph.ebookNavigator.goTo(Destination.Conversions) }
      if (prefs.mode == voice.core.data.InterfaceMode.DEFAULT) {
        BadgeButton { graph.ebookNavigator.goTo(Destination.Profile) }
      } else {
        // Without the bottom dock (minimal interface), adding books and Settings must still be reachable.
        IconAction(UiR.drawable.ic_mage_plus, "Add books") { graph.ebookNavigator.goTo(Destination.AddContent(voice.navigation.Origin.Default)) }
        IconAction(UiR.drawable.ic_mage_settings, "Settings") { graph.ebookNavigator.goTo(Destination.Settings) }
      }
    }
    val list = documents ?: return@RavenScreen
    val progressById = progress.associateBy { it.documentId }
    val pager = rememberCategoryPager()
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

/** Opens on the tab the listener used last and saves each change. */
@Composable
internal fun rememberCategoryPager(): PagerState {
  val preferences = remember { rootGraphAs<EbookGraph>().ebookPreferences }
  val pager = rememberPagerState(initialPage = preferences.category.ordinal) { ReadingCategory.entries.size }
  LaunchedEffect(pager) {
    snapshotFlow { pager.settledPage }.collect { preferences.category = ReadingCategory.entries[it] }
  }
  return pager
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
  val wooden = layout == LibraryLayout.WOOD_SHELF
  LazyColumn(
    Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp),
    verticalArrangement = Arrangement.spacedBy(if (wooden) 0.dp else if (shelf) 8.dp else 16.dp),
  ) {
    // The wood shelf matches the audiobook library: a top board, wood behind every row, and a
    // ledge under it, with no gaps between rows.
    if (wooden) item(key = "top-board") { voice.core.ui.WoodPanel(Modifier.fillMaxWidth().height(18.dp), ledge = true, top = true) }
    books.chunked(columns).forEach { row ->
      item(key = row.first().id) {
        Column {
          Box {
          if (wooden) voice.core.ui.WoodPanel(Modifier.matchParentSize())
          Row(
            Modifier.fillMaxWidth().padding(horizontal = if (wooden) 12.dp else if (shelf) 6.dp else 0.dp).padding(top = if (wooden) 16.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = if (shelf) Alignment.Bottom else Alignment.Top,
          ) {
            row.forEach { document ->
              Box(Modifier.weight(1f)) {
                val hasAudio = remember(document, conversions) { rootGraphAs<EbookGraph>().audiobookConverter.audiobookId(document) != null }
                if (columns == 1) {
                  BookRow(document, progressById[document.id], hasAudio, onOpen, onMore)
                } else {
                  BookTile(document, progressById[document.id], hasAudio, showTitle = !shelf, onOpen, onMore)
                }
              }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
          }
          }
          if (wooden) {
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
  Column(Modifier.pressClickable(onClick = { onOpen(document) }, onLongClick = { onMore(document) })) {
    // Shelves hide the title, so TalkBack reads it from the cover.
    Box(if (showTitle) Modifier else Modifier.semantics { contentDescription = document.title }) {
      EbookCover(document, Modifier.fillMaxWidth())
      if (hasAudio) AudioBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
      MakingProgressPie(document.id, Modifier.align(Alignment.Center), size = 44.dp)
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
    Modifier.fillMaxWidth().pressClickable(onClick = { onOpen(document) }, onLongClick = { onMore(document) }),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.width(64.dp), contentAlignment = Alignment.Center) {
      EbookCover(document, Modifier.fillMaxWidth())
      MakingProgressPie(document.id, size = 32.dp)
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
