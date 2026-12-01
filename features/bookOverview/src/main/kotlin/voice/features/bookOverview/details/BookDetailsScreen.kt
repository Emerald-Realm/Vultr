package voice.features.bookOverview.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.features.bookOverview.views.MiniPlayer
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.core.ui.R as UiR

@ContributesTo(AppScope::class)
interface BookDetailsGraph {
  val bookDetailsViewModelFactory: BookDetailsViewModel.Factory
}

@ContributesTo(AppScope::class)
interface BookDetailsProvider {

  @Provides
  @IntoSet
  fun bookDetailsNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.BookDetails> { key ->
    NavEntry(key) {
      BookDetailsScreen(key.bookId)
    }
  }
}

@Composable
fun BookDetailsScreen(bookId: voice.core.data.BookId) {
  val viewModel = retain(bookId.value) {
    rootGraphAs<BookDetailsGraph>().bookDetailsViewModelFactory.create(bookId)
  }
  val viewState = viewModel.viewState() ?: return
  // An audiobook made from an e-book offers the same actions as the e-book: read it, or add audio.
  val ebooks = remember { rootGraphAs<voice.features.ebook.EbookGraph>() }
  val linked by androidx.compose.runtime.produceState<voice.core.data.ebook.SourceDocument?>(null, bookId) {
    value = ebooks.audiobookConverter.documentForAudiobook(bookId)
  }
  var addingAudio by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
  val actions: (@Composable () -> Unit)? = linked?.let {
    {
      LinkedEbookButtons(
        onRead = { ebooks.ebookNavigator.goTo(voice.navigation.Destination.EbookReader(it.id)) },
        onAddAudio = { addingAudio = true },
      )
    }
  }
  androidx.compose.runtime.CompositionLocalProvider(LocalLinkedEbookActions provides actions) {
    BookDetailsScreen(
      viewState = viewState,
      onBackClick = viewModel::onBackClick,
      onPlayClick = viewModel::onPlayClick,
      onChapterClick = viewModel::onChapterClick,
      onMiniPlayerClick = viewModel::onMiniPlayerClick,
      onMiniPlayerPlayClick = viewModel::onMiniPlayerPlayClick,
      onEditClick = viewModel::onEditClick,
    )
  }
  val document = linked
  if (addingAudio && document != null) {
    voice.features.ebook.ConvertToAudiobookSheet(document, onDismiss = { addingAudio = false })
  }
}

private val LocalLinkedEbookActions = androidx.compose.runtime.staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
private fun LinkedEbookButtons(
  onRead: () -> Unit,
  onAddAudio: () -> Unit,
) {
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    androidx.compose.material3.OutlinedButton(
      onClick = onRead,
      modifier = Modifier.weight(1f).height(48.dp),
      shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    ) { Text("Read", color = MaterialTheme.colorScheme.onSurface) }
    androidx.compose.material3.OutlinedButton(
      onClick = onAddAudio,
      modifier = Modifier.weight(1f).height(48.dp),
      shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    ) { Text("Add audio", color = MaterialTheme.colorScheme.onSurface) }
  }
}

@Composable
internal fun BookDetailsScreen(
  viewState: BookDetailsViewState,
  onBackClick: () -> Unit,
  onPlayClick: () -> Unit,
  onChapterClick: (BookDetailsViewState.ChapterViewState) -> Unit,
  onMiniPlayerClick: (voice.core.data.BookId) -> Unit,
  onMiniPlayerPlayClick: () -> Unit,
  onEditClick: () -> Unit = {},
) {
  val useLandscapeLayout = with(LocalConfiguration.current) { screenWidthDp > screenHeightDp }

  Scaffold(
    topBar = {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .statusBarsPadding(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(onClick = onBackClick) {
          Icon(
            painter = painterResource(UiR.drawable.ic_mage_arrow_left),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
          )
        }
        IconButton(onClick = onEditClick) {
          Icon(
            painter = painterResource(UiR.drawable.ic_mage_dots),
            contentDescription = "Edit book",
            modifier = Modifier.size(24.dp),
          )
        }
      }
    },
    bottomBar = {
      viewState.miniPlayer?.let {
        MiniPlayer(
          viewState = it,
          onClick = { onMiniPlayerClick(it.id) },
          onPlayClick = onMiniPlayerPlayClick,
        )
      }
    },
  ) { padding ->
    if (useLandscapeLayout) {
      BookDetailsLandscape(
        padding = padding,
        viewState = viewState,
        onPlayClick = onPlayClick,
        onChapterClick = onChapterClick,
      )
    } else {
      BookDetailsPortrait(
        padding = padding,
        viewState = viewState,
        onPlayClick = onPlayClick,
        onChapterClick = onChapterClick,
      )
    }
  }
}

@Composable
private fun BookDetailsPortrait(
  padding: PaddingValues,
  viewState: BookDetailsViewState,
  onPlayClick: () -> Unit,
  onChapterClick: (BookDetailsViewState.ChapterViewState) -> Unit,
) {
  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(padding),
    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    item {
      BookCoverArt(
        cover = viewState.cover,
        playing = viewState.isPlaying,
        onPlayClick = onPlayClick,
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(1F),
      )
    }
    bookDetailsMetadataItems(viewState)
    bookDetailsChapterItems(viewState, onChapterClick)
  }
}

@Composable
private fun BookDetailsLandscape(
  padding: PaddingValues,
  viewState: BookDetailsViewState,
  onPlayClick: () -> Unit,
  onChapterClick: (BookDetailsViewState.ChapterViewState) -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxSize()
      .padding(padding)
      .padding(horizontal = 24.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .weight(1F)
        .fillMaxHeight()
        .padding(end = 20.dp),
      contentAlignment = Alignment.Center,
    ) {
      BookCoverArt(
        cover = viewState.cover,
        playing = viewState.isPlaying,
        onPlayClick = onPlayClick,
        modifier = Modifier
          .fillMaxHeight()
          .aspectRatio(1F),
      )
    }
    LazyColumn(
      modifier = Modifier
        .weight(1F)
        .fillMaxHeight(),
      contentPadding = PaddingValues(vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      bookDetailsMetadataItems(viewState, centerHeader = false)
      bookDetailsChapterItems(viewState, onChapterClick)
    }
  }
}

private fun LazyListScope.bookDetailsMetadataItems(
  viewState: BookDetailsViewState,
  centerHeader: Boolean = true,
) {
  item {
    Column(
      modifier = Modifier.fillMaxWidth(),
      horizontalAlignment = if (centerHeader) Alignment.CenterHorizontally else Alignment.Start,
    ) {
      Text(
        text = viewState.title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = if (centerHeader) TextAlign.Center else TextAlign.Start,
      )
      viewState.author?.let {
        Text(
          text = it,
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = if (centerHeader) TextAlign.Center else TextAlign.Start,
        )
      }
    }
  }
  item {
    StatsRow(
      viewState = viewState,
      centered = centerHeader,
    )
  }
  item {
    Column {
      Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
          progress = { viewState.progress },
          modifier = Modifier.weight(1F),
          drawStopIndicator = {},
        )
        Text(
          text = viewState.remainingTime,
          modifier = Modifier.padding(start = 12.dp),
          style = MaterialTheme.typography.labelMedium,
        )
      }
      LocalLinkedEbookActions.current?.let { actions ->
        androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
        actions()
      }
    }
  }
  if (viewState.description.isNotBlank()) {
    item {
      ExpandableDescription(viewState.description)
    }
  }
  item {
    Text("Chapters", style = MaterialTheme.typography.titleLarge)
  }
}

private fun LazyListScope.bookDetailsChapterItems(
  viewState: BookDetailsViewState,
  onChapterClick: (BookDetailsViewState.ChapterViewState) -> Unit,
) {
  items(viewState.chapters) { chapter ->
    ChapterListItem(
      chapter = chapter,
      onClick = { onChapterClick(chapter) },
    )
  }
}

@Composable
private fun ChapterListItem(
  chapter: BookDetailsViewState.ChapterViewState,
  onClick: () -> Unit,
) {
  val primary = MaterialTheme.colorScheme.primary
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .then(if (chapter.isCompleted) Modifier.alpha(0.6f) else Modifier)
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = chapter.number.toString(),
        modifier = Modifier.width(28.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (chapter.isCurrent) primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = chapter.title,
        modifier = Modifier.weight(1F),
        style = MaterialTheme.typography.titleMedium,
        color = if (chapter.isCurrent) primary else MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = chapter.time,
        modifier = Modifier.padding(start = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (chapter.isCurrent) primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.height(14.dp))
    HorizontalDivider()
  }
}

@Composable
private fun ExpandableDescription(description: String) {
  var expanded by remember { mutableStateOf(false) }
  Column(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = description,
      style = MaterialTheme.typography.bodyLarge,
      maxLines = if (expanded) Int.MAX_VALUE else 3,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = if (expanded) "Read less" else "Read more",
      modifier = Modifier
        .padding(top = 4.dp)
        .clickable { expanded = !expanded },
      style = MaterialTheme.typography.bodyLarge,
      fontWeight = FontWeight.Bold,
    )
  }
}

@Composable
private fun StatsRow(
  viewState: BookDetailsViewState,
  modifier: Modifier = Modifier,
  centered: Boolean = true,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = if (centered) {
      Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
    } else {
      Arrangement.spacedBy(20.dp)
    },
    verticalAlignment = Alignment.CenterVertically,
  ) {
    StatItem(painter = painterResource(UiR.drawable.ic_mage_clock), text = viewState.durationText)
    StatItem(painter = painterResource(UiR.drawable.ic_mage_book), text = "${viewState.chapterCount} ${if (viewState.chapterCount == 1) "chapter" else "chapters"}")
    viewState.year?.let { year ->
      StatItem(painter = painterResource(UiR.drawable.ic_mage_calendar), text = year.toString())
    }
  }
}

@Composable
private fun StatItem(
  painter: Painter,
  text: String,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(
      painter = painter,
      contentDescription = null,
      modifier = Modifier.size(18.dp),
      tint = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.width(6.dp))
    Text(
      text = text,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
