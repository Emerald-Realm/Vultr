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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import voice.core.ui.BookArtwork
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import java.io.File
import voice.core.ui.R as UiR

private sealed interface LibraryItem {
  val key: String
  val recency: Long
  val progress: Float

  data class Audio(val book: Book) : LibraryItem {
    override val key: String get() = "a:${book.id.value}"
    override val recency: Long get() = book.content.lastPlayedAt.toEpochMilliseconds()
    override val progress: Float get() = if (book.duration > 0) (book.position.toFloat() / book.duration).coerceIn(0f, 1f) else 0f
  }

  data class Reading(
    val document: SourceDocument,
    override val progress: Float,
    override val recency: Long,
    val hasAudio: Boolean = false,
  ) : LibraryItem {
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
  val conversions by remember { graph.audiobookConverter.allConversions() }.collectAsState(initial = emptyList())
  val prefs by remember { graph.ebookInterfacePreferences.data }.collectAsState(initial = voice.core.ui.LocalInterfacePreferences.current)
  var choosingLibrary by remember { mutableStateOf(false) }
  var actionsFor by remember { mutableStateOf<LibraryItem?>(null) }
  var locationFor by remember { mutableStateOf<voice.core.data.ebook.SourceDocument?>(null) }
  locationFor?.let { EbookFileLocationDialog(it, onDismiss = { locationFor = null }) }
  actionsFor?.let { item ->
    ItemActionsSheet(item, scope, onFileLocation = { locationFor = it }, onDismiss = { actionsFor = null })
  }
  if (choosingLibrary) LibraryChooserSheet("together") { choosingLibrary = false }

  val progressById = progress.associateBy { it.documentId }
  val pager = rememberCategoryPager()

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
      // One folder can hold audiobooks and e-books; the next page lists both.
      IconAction(UiR.drawable.ic_mage_plus, "Add books") { graph.ebookNavigator.goTo(Destination.AddContent(voice.navigation.Origin.Default)) }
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
      val items = remember(audiobooks, documents, progress, category, conversions) {
        // An audiobook made from an e-book shows once, as the e-book with a headphones badge.
        val audioIds = documents.orEmpty().associate { it.id to graph.audiobookConverter.audiobookId(it) }
        val generated = audioIds.values.filterNotNull().map { it.value }.toSet()
        val audio = audiobooks.filter { it.id.value !in generated && it.readingCategory() == category }.map { LibraryItem.Audio(it) }
        val reading = documents.orEmpty().filter { progressById[it.id].category() == category }.map { document ->
          val readingProgress = progressById[document.id]
          LibraryItem.Reading(
            document,
            readingProgress?.progress ?: 0f,
            readingProgress?.lastOpenedAt ?: document.addedAt,
            hasAudio = audioIds[document.id] != null,
          )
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
  Column(modifier) {
    Box {
      when (item) {
        is LibraryItem.Audio -> BookArtwork(Modifier.fillMaxWidth().aspectRatio(1f), corner = 8.dp) { artwork ->
          AsyncImage(
            model = item.book.content.cover?.let { File(it) },
            contentDescription = null,
            modifier = artwork.background(RavenTheme.colors.bgSecondary),
            contentScale = ContentScale.Crop,
            placeholder = painterResource(UiR.drawable.album_art),
            error = painterResource(UiR.drawable.album_art),
          )
        }
        is LibraryItem.Reading -> EbookCover(item.document, Modifier.fillMaxWidth())
      }
      if (item is LibraryItem.Reading) MakingProgressPie(item.document.id, Modifier.align(Alignment.Center), size = 44.dp)
      when (item) {
        is LibraryItem.Audio -> KindBadge(UiR.drawable.ic_mage_heaphone, "Audiobook", Modifier.align(Alignment.TopEnd).padding(6.dp))
        is LibraryItem.Reading -> KindBadge(
          if (item.hasAudio) UiR.drawable.ic_mage_heaphone else UiR.drawable.ic_mage_book_text,
          if (item.hasAudio) "E-book with audiobook" else "E-book",
          Modifier.align(Alignment.TopEnd).padding(6.dp),
        )
      }
    }
    val progress = item.progress
    if (progress in 0.01f..0.98f) {
      LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(MaterialTheme.shapes.small),
        drawStopIndicator = {},
      )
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

/** Long-press actions in All Books, the same sheet as every library. */
@Composable
private fun ItemActionsSheet(
  item: LibraryItem,
  // The screen's scope, not the sheet's: the sheet closes on tap, and its own scope would cancel the change.
  scope: kotlinx.coroutines.CoroutineScope,
  onFileLocation: (voice.core.data.ebook.SourceDocument) -> Unit,
  onDismiss: () -> Unit,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val actions = when (item) {
    is LibraryItem.Audio -> listOf(
      voice.core.ui.BookAction("Open Audiobook", UiR.drawable.ic_mage_heaphone) { graph.ebookNavigator.goTo(Destination.BookDetails(item.book.id)) },
      voice.core.ui.BookActions.markNotStarted {
        scope.launch {
          graph.ebookBookRepository.updateBook(item.book.id) { it.copy(currentChapter = item.book.chapters.first().id, positionInChapter = 0L) }
        }
      },
      voice.core.ui.BookActions.markCompleted {
        scope.launch {
          val last = item.book.chapters.last()
          graph.ebookBookRepository.updateBook(item.book.id) { it.copy(currentChapter = last.id, positionInChapter = last.duration) }
        }
      },
      voice.core.ui.BookActions.edit { graph.ebookNavigator.goTo(Destination.EditBook(item.book.id)) },
      voice.core.ui.BookActions.remove("Remove from Library") { scope.launch { graph.libraryRemoval.remove(item.book.id) } },
    )
    is LibraryItem.Reading -> listOf(
      voice.core.ui.BookActions.read(started = item.progress > 0f) { graph.ebookNavigator.goTo(Destination.EbookReader(item.document.id)) },
      voice.core.ui.BookActions.markNotStarted { scope.launch { graph.ebookRepository.markProgress(item.document, finished = false) } },
      voice.core.ui.BookActions.markCompleted { scope.launch { graph.ebookRepository.markProgress(item.document, finished = true) } },
      voice.core.ui.BookActions.edit { graph.ebookNavigator.goTo(Destination.EbookEdit(item.document.id)) },
      voice.core.ui.BookActions.fileLocation { onFileLocation(item.document) },
    )
  }
  voice.core.ui.BookActionsSheet(item.title, actions, onDismiss)
}

