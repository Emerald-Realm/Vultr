package voice.features.ebook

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
  val documents by remember { graph.ebookRepository.documents(Libraries.EBOOK) }.collectAsState(initial = emptyList())
  val progress by remember { graph.ebookRepository.progress() }.collectAsState(initial = emptyList())
  var choosingLibrary by remember { mutableStateOf(false) }
  if (choosingLibrary) LibraryChooserSheet("together") { choosingLibrary = false }

  val progressById = progress.associateBy { it.documentId }
  val pager = rememberPagerState { ReadingCategory.entries.size }

  Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(
        Modifier.weight(1f).clickable(onClickLabel = "Choose library") { choosingLibrary = true },
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("My Library", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(4.dp))
        MageIcon(UiR.drawable.ic_mage_chevron_down, null, size = 20.dp)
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
        val reading = documents.filter { progressById[it.id].category() == category }.map { document ->
          val readingProgress = progressById[document.id]
          LibraryItem.Reading(document, readingProgress?.progress ?: 0f, readingProgress?.lastOpenedAt ?: document.addedAt)
        }
        (audio + reading).sortedByDescending { it.recency }
      }
      if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing here", color = RavenTheme.colors.caption) }
      } else {
        LazyVerticalStaggeredGrid(
          columns = StaggeredGridCells.Fixed(2),
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
          verticalItemSpacing = 18.dp,
        ) {
          items(items, key = { it.key }) { item ->
            when (item) {
              is LibraryItem.Audio -> AudioTile(item.book) { graph.ebookNavigator.goTo(Destination.BookDetails(item.book.id)) }
              is LibraryItem.Reading -> ReadingTile(item.document) { graph.ebookNavigator.goTo(Destination.EbookReader(item.document.id)) }
            }
          }
        }
      }
    }
  }
}

private fun Book.readingCategory(): ReadingCategory = when {
  position == 0L -> ReadingCategory.NotStarted
  isFinished -> ReadingCategory.Completed
  else -> ReadingCategory.InProgress
}

@Composable
private fun AudioTile(
  book: Book,
  onClick: () -> Unit,
) {
  Column(Modifier.clickable(onClick = onClick)) {
    Box {
      AsyncImage(
        model = book.content.cover?.let { File(it) },
        contentDescription = null,
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(1f)
          .clip(RoundedCornerShape(8.dp))
          .background(RavenTheme.colors.bgSecondary),
        contentScale = ContentScale.Crop,
        placeholder = painterResource(UiR.drawable.album_art),
        error = painterResource(UiR.drawable.album_art),
      )
      KindBadge(UiR.drawable.ic_mage_heaphone, "Audiobook", Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
    TileText(book.content.name, book.content.author)
  }
}

@Composable
private fun ReadingTile(
  document: SourceDocument,
  onClick: () -> Unit,
) {
  Column(Modifier.clickable(onClick = onClick)) {
    Box {
      EbookCover(document, Modifier.fillMaxWidth())
      KindBadge(UiR.drawable.ic_mage_book_text, "E-book", Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
    TileText(document.title, document.author)
  }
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
  Text(title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyLarge)
  author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = RavenTheme.colors.caption) }
}
