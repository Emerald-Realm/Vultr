package voice.features.ebook

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.core.ui.R as UiR

/**
 * Books with chapters being made, and every audiobook made before. A book's card opens to its
 * queue: the chapter being made, then the waiting chapters, each with its own bar and stop button.
 */
@Composable
fun ConversionsScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val conversions by remember { converter.allConversions() }.collectAsState(initial = emptyList())
  val queued by converter.queuedBooks.collectAsState()
  val bookIds = (queued + conversions.map { it.documentId }).distinct()

  RavenScreen {
    ScreenHeader("Audiobook making", onBack = { graph.ebookNavigator.goBack() })
    if (bookIds.isEmpty()) {
      Text("Nothing made yet", Modifier.padding(horizontal = 20.dp), color = RavenTheme.colors.caption)
      return@RavenScreen
    }
    LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      items(bookIds, key = { it }) { documentId ->
        SwipeToRemove(onRemove = { converter.remove(documentId) }) {
          ConversionCard(documentId, conversions.firstOrNull { it.documentId == documentId })
        }
      }
    }
  }
}

@Composable
private fun ConversionCard(
  documentId: String,
  conversion: AudiobookConversion?,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val document by produceState<SourceDocument?>(null, documentId) { value = graph.ebookRepository.getDocument(documentId) }
  val state by remember(documentId) { converter.state(documentId) }.collectAsState()
  val running = state as? ConversionState.Running
  val voices = remember(documentId, conversion, state.milestone) { converter.chapterVoices(documentId) }
  // A book that is being made opens on its queue, so its chapters show without a tap.
  var expanded by remember(running != null) { mutableStateOf(running != null) }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
  ) {
    Column(Modifier.animateContentSize().padding(14.dp)) {
      Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
          document?.let { EbookCover(it, Modifier.fillMaxWidth()) }
          if (running != null) PieProgress(running.overallProgress, size = 36.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text(document?.title ?: "Book", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
          Text(
            summaryLine(running, voices),
            fontSize = 12.sp,
            color = RavenTheme.colors.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          running?.secondsLeft?.let { Text(timeLeftText(it), fontSize = 12.sp, color = RavenTheme.colors.caption) }
        }
        if (running != null) IconAction(UiR.drawable.ic_mage_stop_circle, "Stop all chapters") { converter.cancel(documentId) }
        MageIcon(if (expanded) UiR.drawable.ic_mage_chevron_up else UiR.drawable.ic_mage_chevron_down, null, size = 20.dp)
      }
      (state as? ConversionState.Failed)?.let {
        Text(it.message, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.errorBase)
      }
      if (expanded) {
        Spacer(Modifier.padding(top = 8.dp))
        if (running != null) {
          running.current?.let { task ->
            ChapterProgressRow(task, running.chapterProgress) { converter.cancelChapter(documentId, task.index) }
          }
          running.pending.forEach { task ->
            ChapterProgressRow(task, progress = null) { converter.cancelChapter(documentId, task.index) }
          }
        } else if (voices.isNotEmpty() && conversion != null) {
          Text(
            "Open audiobook",
            Modifier
              .padding(top = 4.dp)
              .clickable { graph.ebookNavigator.goTo(Destination.BookDetails(BookId(conversion.audiobookFolderUri))) },
            color = RavenTheme.colors.primary,
            fontWeight = FontWeight.Medium,
          )
        } else {
          Text("No chapters are being made.", fontSize = 13.sp, color = RavenTheme.colors.caption)
        }
      }
    }
  }
}

private fun summaryLine(
  running: ConversionState.Running?,
  voices: Map<Int, ChapterVoice>,
): String = when {
  running == null -> listOfNotNull(
    "${voices.size} ${if (voices.size == 1) "chapter" else "chapters"} with audio",
    voices.values.map { it.voiceName }.distinct().takeIf { it.isNotEmpty() }?.joinToString(", "),
  ).joinToString(" · ")
  running.waiting -> "Waiting for another book · ${running.total} queued"
  running.current == null -> "Starting the voice · ${running.total} queued"
  else -> "Chapter ${running.finished + 1} of ${running.total} · ${(running.overallProgress * 100).toInt()}% done"
}

/** Swiping a card left stops its conversion and takes it off the list. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToRemove(
  onRemove: () -> Unit,
  content: @Composable () -> Unit,
) {
  val state = androidx.compose.material3.rememberSwipeToDismissBoxState()
  androidx.compose.material3.SwipeToDismissBox(
    state = state,
    enableDismissFromStartToEnd = false,
    onDismiss = { value -> if (value == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) onRemove() },
    backgroundContent = {
      androidx.compose.foundation.layout.Box(
        Modifier
          .fillMaxSize()
          .background(RavenTheme.colors.errorBase, RoundedCornerShape(12.dp))
          .padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterEnd,
      ) {
        MageIcon(UiR.drawable.ic_mage_trash, "Remove", size = 22.dp, tint = androidx.compose.ui.graphics.Color.White)
      }
    },
  ) { content() }
}
