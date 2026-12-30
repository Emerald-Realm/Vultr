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
import androidx.compose.runtime.saveable.rememberSaveable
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
  val allProgress by remember { repository.progress() }.collectAsState()
  val progress = allProgress.firstOrNull { it.documentId == documentId }
  var convertChapter by rememberSaveable { mutableStateOf<Int?>(null) }
  var showLocation by rememberSaveable { mutableStateOf(false) }
  var converting by rememberSaveable { mutableStateOf(false) }
  val current = document

  LaunchedEffect(current, conversionState.milestone) {
    val doc = current ?: return@LaunchedEffect
    chapters = runCatching { converter.chapterTitles(doc) }.getOrDefault(emptyList())
    converted = converter.convertedChapters(doc)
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
          androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(0.55f), contentAlignment = Alignment.Center) {
            EbookCover(doc, Modifier.fillMaxWidth())
            MakingProgressPie(doc.id, size = 64.dp)
          }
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
          Stat(UiR.drawable.ic_mage_book, "${doc.chapterCount} ${if (doc.format == DocumentFormat.PDF.name) "page" else "chapter"}${if (doc.chapterCount == 1) "" else "s"}")
          Stat(UiR.drawable.ic_mage_file, DocumentFormat.valueOf(doc.format).label.substringBefore(" ("))
          if (converted.isNotEmpty()) Stat(UiR.drawable.ic_mage_heaphone, "${converted.size} with audio")
        }
      }
      item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
          androidx.compose.material3.TextButton(onClick = { showLocation = true }) { Text("View location") }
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
      item { EbookDescription(doc) }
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

    if (showLocation) EbookFileLocationDialog(doc, onDismiss = { showLocation = false })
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

/**
 * The book's blurb, from the file or added by the listener. Without one, the listener can look
 * one up online; only the title and author are sent, and only after the tap.
 */
@Composable
private fun EbookDescription(doc: voice.core.data.ebook.SourceDocument) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val scope = rememberCoroutineScope()
  var expanded by remember { mutableStateOf(false) }
  var lookup by remember(doc.id) { mutableStateOf<DescriptionLookupResult?>(null) }
  var searching by remember(doc.id) { mutableStateOf(false) }
  var shown by remember(doc.id) { mutableStateOf(0) }
  val description = doc.description?.takeIf { it.isNotBlank() }

  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text("Description", style = MaterialTheme.typography.titleLarge)
    if (description != null) {
      Text(description, style = MaterialTheme.typography.bodyLarge, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
      Text(
        if (expanded) "Read less" else "Read more",
        Modifier.clickable { expanded = !expanded },
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.bodyLarge,
      )
      return@Column
    }
    when (val result = lookup) {
      is DescriptionLookupResult.Found -> {
        val suggestion = result.suggestions[shown % result.suggestions.size]
        Text(suggestion.text, style = MaterialTheme.typography.bodyLarge, maxLines = 8, overflow = TextOverflow.Ellipsis)
        Text("From ${suggestion.source} · ${suggestion.matchedTitle}", style = MaterialTheme.typography.labelMedium, color = RavenTheme.colors.caption)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(onClick = {
            scope.launch { graph.ebookRepository.updateDocument(doc.id) { it.copy(description = suggestion.text) } }
          }) { Text("Use this") }
          if (result.suggestions.size > 1) {
            OutlinedButton(onClick = { shown++ }) { Text("Next", color = RavenTheme.colors.title) }
          }
          androidx.compose.material3.TextButton(onClick = { lookup = null }) { Text("Cancel") }
        }
      }
      else -> {
        Text(
          when (result) {
            DescriptionLookupResult.NotFound -> "No description found online for this book."
            DescriptionLookupResult.Offline -> "Could not reach the internet."
            else -> "No description yet."
          },
          style = MaterialTheme.typography.bodyMedium,
          color = RavenTheme.colors.caption,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = {
              searching = true
              scope.launch {
                lookup = graph.descriptionLookup.find(doc.title, doc.author)
                shown = 0
                searching = false
              }
            },
            enabled = !searching,
          ) { Text(if (searching) "Searching…" else "Find one online", color = RavenTheme.colors.title) }
          androidx.compose.material3.TextButton(onClick = { graph.ebookNavigator.goTo(Destination.EbookEdit(doc.id)) }) { Text("Write one") }
        }
      }
    }
  }
}
