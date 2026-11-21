package voice.features.ebook

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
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

/** Audiobooks being made now, and every audiobook made before with the voice of each chapter. */
@Composable
fun ConversionsScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val conversions by remember { converter.allConversions() }.collectAsState(initial = emptyList())

  RavenScreen {
    ScreenHeader("Audiobook making", onBack = { graph.ebookNavigator.goBack() })
    if (conversions.isEmpty()) {
      Text("Nothing made yet", Modifier.padding(horizontal = 20.dp), color = RavenTheme.colors.caption)
      return@RavenScreen
    }
    LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      items(conversions.distinctBy { it.documentId }, key = { it.documentId }) { conversion ->
        ConversionCard(conversion)
      }
    }
  }
}

@Composable
private fun ConversionCard(conversion: AudiobookConversion) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val document by produceState<SourceDocument?>(null, conversion.documentId) { value = graph.ebookRepository.getDocument(conversion.documentId) }
  val state by remember(conversion.documentId) { converter.state(conversion.documentId) }.collectAsState()
  val voices = remember(conversion, state) { converter.chapterVoices(conversion.documentId) }
  val titles by produceState(emptyList<String>(), document) {
    value = document?.let { runCatching { converter.chapterTitles(it) }.getOrNull() }.orEmpty()
  }
  var expanded by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
  ) {
    Column(Modifier.animateContentSize().padding(14.dp)) {
      Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
        document?.let { EbookCover(it, Modifier.width(44.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text(document?.title ?: "Book", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
          val names = voices.values.map { it.voiceName }.distinct()
          Text(
            listOfNotNull(
              "${voices.size} ${if (voices.size == 1) "chapter" else "chapters"}",
              names.takeIf { it.isNotEmpty() }?.joinToString(", "),
            ).joinToString(" · "),
            fontSize = 12.sp,
            color = RavenTheme.colors.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        MageIcon(if (expanded) UiR.drawable.ic_mage_chevron_up else UiR.drawable.ic_mage_chevron_down, null, size = 20.dp)
      }
      when (val current = state) {
        is ConversionState.Running -> {
          Spacer(Modifier.padding(top = 10.dp))
          Text("Chapter ${current.chapter} of ${current.totalChapters} · ${current.chapterTitle}", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
          Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
              progress = { (current.chapter - 1 + current.chapterProgress) / current.totalChapters },
              modifier = Modifier.weight(1f),
            )
            IconAction(UiR.drawable.ic_mage_stop_circle, "Stop") { converter.cancel(conversion.documentId) }
          }
        }
        is ConversionState.Failed -> Text(current.message, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.errorBase)
        else -> Unit
      }
      if (expanded) {
        Spacer(Modifier.padding(top = 8.dp))
        voices.toSortedMap().forEach { (index, voice) ->
          Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", Modifier.width(28.dp), fontSize = 12.sp, color = RavenTheme.colors.caption)
            Text(titles.getOrNull(index) ?: "Chapter ${index + 1}", Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = RavenTheme.colors.title)
            Text(voice.voiceName, fontSize = 12.sp, color = RavenTheme.colors.caption)
          }
        }
        if (voices.isNotEmpty()) {
          Text(
            "Open audiobook",
            Modifier
              .padding(top = 8.dp)
              .clickable { graph.ebookNavigator.goTo(Destination.BookDetails(BookId(conversion.audiobookFolderUri))) },
            color = RavenTheme.colors.primary,
            fontWeight = FontWeight.Medium,
          )
        }
      }
    }
  }
}
