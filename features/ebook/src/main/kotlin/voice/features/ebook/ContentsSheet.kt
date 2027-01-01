package voice.features.ebook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.ui.RavenSheet
import voice.core.ui.RavenTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import voice.core.ui.R as UiR

/** The book's chapters and the reading history, side by side. The listener taps or swipes between them. */
@Composable
internal fun ContentsSheet(
  documentId: String,
  chapters: List<String>,
  current: Int,
  converted: Set<Int>,
  onOpen: (Int) -> Unit,
  onPlay: (Int) -> Unit,
  onMake: (Int) -> Unit,
  onReturn: (ReadingPlace) -> Unit,
  onDismiss: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val pager = rememberPagerState { 2 }
  RavenSheet(onDismissRequest = onDismiss, tall = true) {
    Row(
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(RavenTheme.colors.bgTertiary)
        .padding(3.dp),
      horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      listOf("Contents", "History").forEachIndexed { index, label ->
        val active = pager.targetPage == index
        Text(
          label,
          Modifier
            .weight(1f)
            .clip(RoundedCornerShape(9.dp))
            .background(when {
              !active -> Color.Transparent
              RavenTheme.colors.isDark -> Color.White.copy(alpha = 0.14f)
              else -> RavenTheme.colors.bgActive
            })
            .selectable(active, role = Role.Tab, onClick = { scope.launch { pager.animateScrollToPage(index) } })
            .padding(vertical = 9.dp),
          color = if (active) RavenTheme.colors.title else RavenTheme.colors.support,
          fontSize = 14.sp,
          fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
          textAlign = TextAlign.Center,
        )
      }
    }
    HorizontalPager(pager, Modifier.weight(1f).padding(top = 12.dp)) { page ->
      if (page == 0) {
        Chapters(chapters, current, converted, onOpen, onPlay, onMake)
      } else {
        HistoryList(documentId, placeName = { chapters.getOrNull(it) ?: "Chapter ${it + 1}" }, showPercent = true, onReturn)
      }
    }
  }
}

/** A PDF has pages and no chapter list, so its sheet has only the history. */
@Composable
internal fun PageHistorySheet(
  documentId: String,
  onReturn: (ReadingPlace) -> Unit,
  onDismiss: () -> Unit,
) {
  RavenSheet(onDismissRequest = onDismiss, tall = true) {
    Text("History", Modifier.fillMaxWidth().padding(bottom = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    HistoryList(documentId, placeName = { "Page ${it + 1}" }, showPercent = false, onReturn)
  }
}

@Composable
private fun bottomSpace() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp

@Composable
private fun Chapters(
  chapters: List<String>,
  current: Int,
  converted: Set<Int>,
  onOpen: (Int) -> Unit,
  onPlay: (Int) -> Unit,
  onMake: (Int) -> Unit,
) {
  // Opens at the chapter on screen, with some chapters above it.
  val list = rememberLazyListState((current - 3).coerceAtLeast(0))
  LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = bottomSpace())) {
    itemsIndexed(chapters) { index, title ->
      val active = index == current
      Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onOpen(index) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          "${index + 1}",
          Modifier.widthIn(min = 24.dp),
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
          color = if (active) RavenTheme.colors.primary else RavenTheme.colors.caption,
        )
        Text(
          title,
          Modifier.weight(1f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
          color = if (active) RavenTheme.colors.primary else RavenTheme.colors.title,
        )
        ChapterAudioSlot(hasAudio = index in converted, onPlay = { onPlay(index) }, onMake = { onMake(index) })
      }
    }
  }
}

@Composable
private fun HistoryList(
  documentId: String,
  placeName: (Int) -> String,
  showPercent: Boolean,
  onReturn: (ReadingPlace) -> Unit,
) {
  val history = remember { rootGraphAs<EbookGraph>().readingHistory }
  val places by remember(documentId) { history.places(documentId) }.collectAsState()
  if (places.isEmpty()) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
      Text(
        "The places you read, leave and jump from show here. Tap one to go back to it.",
        color = RavenTheme.colors.caption,
        fontSize = 14.sp,
        textAlign = TextAlign.Center,
      )
    }
    return
  }
  val zone = remember { ZoneId.systemDefault() }
  val days = remember(places) { places.groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() } }
  LazyColumn(
    Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = bottomSpace()),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    days.forEach { (date, entries) ->
      item(key = date.toString()) {
        Text(dayName(date), Modifier.padding(top = 10.dp), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      }
      items(entries) { place ->
        PlaceRow(place, placeName(place.chapter), showPercent, onClick = { onReturn(place) }, onDelete = { history.remove(documentId, place) })
      }
    }
  }
}

@Composable
private fun PlaceRow(
  place: ReadingPlace,
  name: String,
  showPercent: Boolean,
  onClick: () -> Unit,
  onDelete: () -> Unit,
) {
  var menu by remember { mutableStateOf(false) }
  val time = remember(place.at) {
    Instant.ofEpochMilli(place.at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
  }
  Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = RavenTheme.colors.bgTertiary, contentColor = RavenTheme.colors.title) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        Text(
          listOfNotNull(
            "${(place.fraction * 100).toInt()}%".takeIf { showPercent },
            listOfNotNull(place.action.label, place.target).joinToString(" "),
            time,
          ).joinToString(" · "),
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          fontSize = 12.sp,
          lineHeight = 16.sp,
          color = RavenTheme.colors.caption,
        )
      }
      Box {
        IconAction(UiR.drawable.ic_mage_dots, "More") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
          DropdownMenuItem(
            text = { Text("Remove from history") },
            onClick = {
              menu = false
              onDelete()
            },
          )
        }
      }
    }
  }
}

private fun dayName(date: LocalDate): String = when (date) {
  LocalDate.now() -> "Today"
  LocalDate.now().minusDays(1) -> "Yesterday"
  else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
}
