package voice.features.ebook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.ebook.ReadingProgress
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.core.ui.R as UiR

/** The e-book counterpart of the audiobook details page: cover, facts, actions, chapters. */
@Composable
fun EbookDetailsScreen(documentId: String) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val converter = graph.audiobookConverter
  val scope = rememberCoroutineScope()
  val document by remember(documentId) { repository.document(documentId) }.collectAsState(initial = null)
  val conversionState by remember(documentId) { converter.state(documentId) }.collectAsState()
  var chapters by remember { mutableStateOf<List<String>>(emptyList()) }
  var converted by remember { mutableStateOf(setOf<Int>()) }
  var progress by remember { mutableStateOf<ReadingProgress?>(null) }
  var convertChapter by remember { mutableStateOf<Int?>(null) }
  var converting by remember { mutableStateOf(false) }
  val current = document

  LaunchedEffect(current, conversionState) {
    val doc = current ?: return@LaunchedEffect
    chapters = runCatching { converter.chapterTitles(doc) }.getOrDefault(emptyList())
    converted = converter.convertedChapters(doc)
    progress = repository.readingProgress(doc.id)
  }

  RavenScreen {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      IconAction(UiR.drawable.ic_mage_arrow_left, "Back") { graph.ebookNavigator.goBack() }
      Spacer(Modifier.weight(1f))
      IconAction(UiR.drawable.ic_mage_dots, "Edit book") { graph.ebookNavigator.goTo(Destination.EbookEdit(documentId)) }
    }
    val doc = current ?: return@RavenScreen
    val audiobookId = converter.audiobookFolderUri(doc)?.takeIf { converted.isNotEmpty() }?.let { BookId(it) }

    fun openReader(chapter: Int?) {
      scope.launch {
        if (chapter != null) {
          repository.saveProgress(
            ReadingProgress(
              documentId = doc.id,
              chapterIndex = chapter,
              chapterFraction = 0f,
              pdfPage = 0,
              pdfMode = "",
              progress = progress?.progress ?: 0f,
              lastOpenedAt = System.currentTimeMillis(),
            ),
          )
        }
        graph.ebookNavigator.goTo(Destination.EbookReader(doc.id))
      }
    }

    LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 4.dp, bottom = 40.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
          EbookCover(doc, Modifier.fillMaxWidth(0.55f))
        }
      }
      item {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
          Text(doc.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
          doc.author?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = RavenTheme.colors.caption, textAlign = TextAlign.Center)
          }
        }
      }
      item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
          Stat(UiR.drawable.ic_mage_book, "${doc.chapterCount} ${if (doc.format == DocumentFormat.PDF.name) "pages" else "chapters"}")
          Stat(UiR.drawable.ic_mage_file, DocumentFormat.valueOf(doc.format).label.substringBefore(" ("))
          if (converted.isNotEmpty()) Stat(UiR.drawable.ic_mage_heaphone, "${converted.size} with audio")
        }
      }
      val read = progress?.progress ?: 0f
      if (read > 0f) {
        item {
          Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(progress = { read }, modifier = Modifier.weight(1f), drawStopIndicator = {})
            Text("${(read * 100).toInt()}%", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium)
          }
        }
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Button(
            onClick = { openReader(null) },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RavenTheme.colors.primary),
          ) { Text(if (read > 0f) "Continue reading" else "Read") }
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (audiobookId != null) {
              OutlinedButton(
                onClick = { graph.ebookNavigator.goTo(Destination.BookDetails(audiobookId)) },
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
              ) { Text("Listen", color = RavenTheme.colors.title) }
            }
            OutlinedButton(
              onClick = { converting = true },
              modifier = Modifier.weight(1f).height(48.dp),
              shape = RoundedCornerShape(12.dp),
            ) { Text(if (audiobookId == null) "Make audiobook" else "Add audio", color = RavenTheme.colors.title) }
          }
        }
      }
      doc.description?.takeIf { it.isNotBlank() }?.let { description ->
        item {
          var expanded by remember { mutableStateOf(false) }
          Column {
            Text(description, style = MaterialTheme.typography.bodyLarge, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            Text(
              if (expanded) "Read less" else "Read more",
              Modifier.padding(top = 4.dp).clickable { expanded = !expanded },
              fontWeight = FontWeight.Bold,
              style = MaterialTheme.typography.bodyLarge,
            )
          }
        }
      }
      item { Text("Chapters", style = MaterialTheme.typography.titleLarge) }
      itemsIndexed(chapters) { index, title ->
        Column(Modifier.fillMaxWidth().clickable { openReader(index) }) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              "${index + 1}",
              Modifier.width(28.dp),
              style = MaterialTheme.typography.labelMedium,
              color = if (index == progress?.chapterIndex) RavenTheme.colors.primary else RavenTheme.colors.caption,
            )
            Text(
              title,
              Modifier.weight(1f),
              style = MaterialTheme.typography.titleMedium,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              color = if (index == progress?.chapterIndex) RavenTheme.colors.primary else RavenTheme.colors.title,
            )
            ChapterAudioSlot(
              hasAudio = index in converted,
              onPlay = { scope.launch { playChapterAudio(graph, doc, index) } },
              onMake = { convertChapter = index },
            )
          }
          Spacer(Modifier.height(10.dp))
          HorizontalDivider(color = RavenTheme.colors.borderMild)
        }
      }
    }

    if (converting) ConvertToAudiobookSheet(doc, onDismiss = { converting = false })
    convertChapter?.let { ConvertToAudiobookSheet(doc, onDismiss = { convertChapter = null }, initialChapter = it) }
  }
}

@Composable
private fun Stat(
  icon: Int,
  text: String,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    MageIcon(icon, null, size = 18.dp, tint = RavenTheme.colors.primary)
    Spacer(Modifier.width(6.dp))
    Text(text, style = MaterialTheme.typography.labelLarge, color = RavenTheme.colors.caption)
  }
}
