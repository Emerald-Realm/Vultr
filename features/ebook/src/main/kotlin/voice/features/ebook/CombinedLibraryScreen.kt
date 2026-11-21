package voice.features.ebook

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import voice.core.ui.WoodPanel
import voice.core.data.LibraryLayout
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.Book
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.SourceDocument
import voice.core.data.isFinished
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import java.io.File
import voice.core.ui.R as UiR

private sealed interface LibraryItem {
  val key: String
  val recency: Long

  data class Audio(val book: Book) : LibraryItem {
    override val key: String get() = "a:${book.id.value}"
    override val recency: Long get() = book.content.lastPlayedAt.toEpochMilliseconds()
  }

  data class Reading(val document: SourceDocument, val progress: Float, override val recency: Long) : LibraryItem {
    override val key: String get() = "e:${document.id}"
  }
}

/**
 * "Together" mode: audiobooks (square art) and e-books (portrait covers) in one masonry grid,
 * so both shapes keep their true proportions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CombinedLibraryScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val scope = rememberCoroutineScope()
  val audiobooks by remember { graph.ebookBookRepository.flow() }.collectAsState(initial = emptyList())
  val documents by remember { graph.ebookRepository.documents(Libraries.EBOOK) }.collectAsState()
  val progress by remember { graph.ebookRepository.progress() }.collectAsState()
  val prefs by remember { graph.ebookInterfacePreferences.data }.collectAsState(initial = voice.core.data.InterfacePreferences())
  var choosingLibrary by remember { mutableStateOf(false) }
  var actionsFor by remember { mutableStateOf<LibraryItem?>(null) }
  actionsFor?.let { item ->
    ItemActionsSheet(item, onDismiss = { actionsFor = null })
  }
  if (choosingLibrary) LibraryChooserSheet("together") { choosingLibrary = false }

  val progressById = progress.associateBy { it.documentId }
  val pager = rememberPagerState { ReadingCategory.entries.size }

  RavenScreen {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(
        Modifier.weight(1f).clickable(onClickLabel = "Choose library") { choosingLibrary = true },
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("All Books", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(4.dp))
        MageIcon(UiR.drawable.ic_mage_chevron_down, null, size = 20.dp)
      }
      if (prefs.mode != voice.core.data.InterfaceMode.DEFAULT) {
        IconAction(UiR.drawable.ic_mage_settings, "Settings") { graph.ebookNavigator.goTo(Destination.Settings) }
      }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      ReadingCategory.entries.forEachIndexed { index, category ->
        val selected = pager.targetPage == index
        Surface(
          modifier = Modifier.weight(1f).clickable { scope.launch { pager.animateScrollToPage(index) } },
          shape = RoundedCornerShape(88.dp),
          color = if (selected) RavenTheme.colors.active else RavenTheme.colors.bgSecondary,
          contentColor = if (selected) RavenTheme.colors.inverse else RavenTheme.colors.subTitle,
        ) {
          Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(category.icon), null, Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(category.label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
          }
        }
      }
    }
    HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
      val category = ReadingCategory.entries[page]
      val items = remember(audiobooks, documents, progress, category) {
        val audio = audiobooks.filter { it.readingCategory() == category }.map { LibraryItem.Audio(it) }
        val reading = documents.orEmpty().filter { progressById[it.id].category() == category }.map { document ->
          val readingProgress = progressById[document.id]
          LibraryItem.Reading(document, readingProgress?.progress ?: 0f, readingProgress?.lastOpenedAt ?: document.addedAt)
        }
        (audio + reading).sortedByDescending { it.recency }
      }
      if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing here", color = RavenTheme.colors.caption) }
      } else {
        MixedShelf(items, prefs.layout, onLongPress = { actionsFor = it }, onOpen = { item ->
          when (item) {
            is LibraryItem.Audio -> graph.ebookNavigator.goTo(Destination.BookDetails(item.book.id))
            is LibraryItem.Reading -> graph.ebookNavigator.goTo(Destination.EbookDetails(item.document.id))
          }
        })
      }
    }
  }
}

/**
 * Audiobooks are square and e-books are portrait. Grids become masonry so both keep their shape;
 * shelves stand covers of different heights on one plank, bottom-aligned like real books.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MixedShelf(
  items: List<LibraryItem>,
  layout: LibraryLayout,
  onOpen: (LibraryItem) -> Unit,
  onLongPress: (LibraryItem) -> Unit,
) {
  val padding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp)
  when (layout) {
    LibraryLayout.ROW -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
      items(items, key = { it.key }) { item ->
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onOpen(item) }, onLongClick = { onLongPress(item) }), verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.width(64.dp)) { MixedCover(item, Modifier.fillMaxWidth()) }
          Spacer(Modifier.width(14.dp))
          Column(Modifier.weight(1f)) { TileText(item.title, item.author) }
        }
      }
    }
    LibraryLayout.WOOD_SHELF, LibraryLayout.ADAPTIVE_SHELF -> {
      val wooden = layout == LibraryLayout.WOOD_SHELF
      LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(if (wooden) 0.dp else 8.dp)) {
        items.chunked(2).forEach { row ->
          item(key = row.first().key) {
            Column {
              Box {
                if (wooden) WoodPanel(Modifier.matchParentSize())
                Row(
                  Modifier.fillMaxWidth().padding(horizontal = if (wooden) 18.dp else 6.dp).padding(top = if (wooden) 16.dp else 0.dp),
                  horizontalArrangement = Arrangement.spacedBy(16.dp),
                  verticalAlignment = Alignment.Bottom,
                ) {
                  row.forEach { item -> Box(Modifier.weight(1f).combinedClickable(onClick = { onOpen(item) }, onLongClick = { onLongPress(item) })) { MixedCover(item, Modifier.fillMaxWidth()) } }
                  repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                }
              }
              if (wooden) {
                WoodPanel(Modifier.fillMaxWidth().height(18.dp), ledge = true)
              } else {
                Box(
                  Modifier.fillMaxWidth().height(12.dp).shadow(3.dp, RoundedCornerShape(3.dp))
                    .background(RavenTheme.colors.bgTertiary, RoundedCornerShape(3.dp)),
                )
              }
            }
          }
        }
      }
    }
    else -> LazyVerticalStaggeredGrid(
      columns = StaggeredGridCells.Fixed(2),
      modifier = Modifier.fillMaxSize(),
      contentPadding = padding,
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalItemSpacing = 18.dp,
    ) {
      items(items, key = { it.key }) { item ->
        val card = layout == LibraryLayout.CARD
        Surface(
          modifier = Modifier.combinedClickable(onClick = { onOpen(item) }, onLongClick = { onLongPress(item) }),
          shape = RoundedCornerShape(if (card) 14.dp else 0.dp),
          color = if (card) RavenTheme.colors.bgSecondary else androidx.compose.ui.graphics.Color.Transparent,
        ) {
          Column(Modifier.padding(if (card) 8.dp else 0.dp)) {
            MixedCover(item, Modifier.fillMaxWidth())
            TileText(item.title, item.author)
          }
        }
      }
    }
  }
}

private val LibraryItem.title: String
  get() = when (this) {
    is LibraryItem.Audio -> book.content.name
    is LibraryItem.Reading -> document.title
  }

private val LibraryItem.author: String?
  get() = when (this) {
    is LibraryItem.Audio -> book.content.author
    is LibraryItem.Reading -> document.author
  }

@Composable
private fun MixedCover(
  item: LibraryItem,
  modifier: Modifier,
) {
  Box(modifier) {
    when (item) {
      is LibraryItem.Audio -> AsyncImage(
        model = item.book.content.cover?.let { File(it) },
        contentDescription = null,
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(RavenTheme.colors.bgSecondary),
        contentScale = ContentScale.Crop,
        placeholder = painterResource(UiR.drawable.album_art),
        error = painterResource(UiR.drawable.album_art),
      )
      is LibraryItem.Reading -> EbookCover(item.document, Modifier.fillMaxWidth())
    }
    when (item) {
      is LibraryItem.Audio -> KindBadge(UiR.drawable.ic_mage_heaphone, "Audiobook", Modifier.align(Alignment.TopEnd).padding(6.dp))
      is LibraryItem.Reading -> KindBadge(UiR.drawable.ic_mage_book_text, "E-book", Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
  }
}

private fun Book.readingCategory(): ReadingCategory = when {
  position == 0L -> ReadingCategory.NotStarted
  isFinished -> ReadingCategory.Completed
  else -> ReadingCategory.InProgress
}

@Composable
private fun KindBadge(
  icon: Int,
  description: String,
  modifier: Modifier,
) {
  Box(modifier.size(26.dp).clip(CircleShape).background(RavenTheme.colors.bgMain.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
    MageIcon(icon, description, size = 15.dp)
  }
}

@Composable
private fun TileText(
  title: String,
  author: String?,
) {
  Text(title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge, color = RavenTheme.colors.title)
  author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = RavenTheme.colors.caption) }
}

/** Long-press actions in All Books, the same for audiobooks and e-books. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ItemActionsSheet(
  item: LibraryItem,
  onDismiss: () -> Unit,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val scope = rememberCoroutineScope()
  androidx.compose.material3.ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
    sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
      Text(item.title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
      ActionRow(UiR.drawable.ic_mage_check_circle, "Mark as completed") {
        onDismiss()
        scope.launch {
          when (item) {
            is LibraryItem.Audio -> graph.ebookBookRepository.updateBook(item.book.id) { content ->
              val last = item.book.chapters.last()
              content.copy(currentChapter = last.id, positionInChapter = last.duration)
            }
            is LibraryItem.Reading -> graph.ebookRepository.markProgress(item.document, finished = true)
          }
        }
      }
      ActionRow(UiR.drawable.ic_mage_refresh, "Mark as not started") {
        onDismiss()
        scope.launch {
          when (item) {
            is LibraryItem.Audio -> graph.ebookBookRepository.updateBook(item.book.id) { content ->
              content.copy(currentChapter = item.book.chapters.first().id, positionInChapter = 0L)
            }
            is LibraryItem.Reading -> graph.ebookRepository.markProgress(item.document, finished = false)
          }
        }
      }
    }
  }
}

@Composable
private fun ActionRow(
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
