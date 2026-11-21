package voice.features.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.core.ui.R as UiR

/**
 * Turns chapters into audio with a saved voice. Every chapter goes into the same audiobook for
 * this book, so converting chapter 2 later adds it next to chapter 1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConvertToAudiobookSheet(
  document: SourceDocument,
  onDismiss: () -> Unit,
  initialChapter: Int? = null,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val previewer = graph.voicePreviewer
  val scope = rememberCoroutineScope()
  val state by remember(document.id) { converter.state(document.id) }.collectAsState()
  val savedVoices by graph.savedVoices.voices.collectAsState()
  val consented by graph.ebookPreferences.conversionConsent.collectAsState()
  val playing by previewer.playing.collectAsState()
  val loading by previewer.loading.collectAsState()
  var chapters by remember { mutableStateOf<List<String>>(emptyList()) }
  var converted by remember { mutableStateOf(setOf<Int>()) }
  var voiceKey by remember { mutableStateOf<String?>(null) }
  var selected by remember { mutableStateOf(initialChapter?.let { setOf(it) } ?: emptySet()) }
  var confirmed by remember { mutableStateOf(false) }

  LaunchedEffect(document.id, state) {
    chapters = runCatching { converter.chapterTitles(document) }.getOrDefault(emptyList())
    converted = converter.convertedChapters(document)
  }
  LaunchedEffect(savedVoices) {
    if (voiceKey == null || savedVoices.none { it.key == voiceKey }) voiceKey = savedVoices.firstOrNull()?.key
  }
  DisposableEffect(Unit) { onDispose { previewer.stop() } }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("Make audiobook", style = MaterialTheme.typography.titleLarge)
      Text(document.title, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)

      if (!consented) {
        Text(
          "Make audio only from books you own or may copy, for your own listening. Do not share it.",
          fontSize = 13.sp,
          color = RavenTheme.colors.caption,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
          Text("I own this book or have permission", fontSize = 14.sp)
        }
        Button(onClick = { graph.ebookPreferences.acceptConversionTerms() }, enabled = confirmed, modifier = Modifier.fillMaxWidth()) {
          Text("Continue")
        }
        return@Column
      }

      when (val current = state) {
        is ConversionState.Running -> {
          Text("Chapter ${current.chapter} of ${current.totalChapters} · ${current.chapterTitle}", color = RavenTheme.colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
          LinearProgressIndicator(
            progress = { (current.chapter - 1 + current.chapterProgress) / current.totalChapters },
            modifier = Modifier.fillMaxWidth(),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { converter.cancel(document.id) }, modifier = Modifier.weight(1f)) {
              Text("Stop", color = RavenTheme.colors.title)
            }
            Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Continue in background") }
          }
          return@Column
        }
        is ConversionState.Done -> {
          Button(onClick = {
            onDismiss()
            graph.ebookNavigator.goTo(Destination.BookDetails(BookId(current.audiobookFolderUri)))
          }, modifier = Modifier.fillMaxWidth()) { Text("Open audiobook") }
        }
        is ConversionState.Failed -> Text(current.message, color = RavenTheme.colors.errorBase, fontSize = 13.sp)
        ConversionState.Idle -> Unit
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Voice", Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
        TextButton(onClick = { graph.ebookNavigator.goTo(Destination.Voices) }) { Text("Manage voices") }
      }
      if (savedVoices.isEmpty()) {
        Text("Save a voice first.", fontSize = 14.sp, color = RavenTheme.colors.caption)
      }
      savedVoices.forEach { voice ->
        val ready = graph.modelInstaller.isInstalled(voice.modelId)
        Row(verticalAlignment = Alignment.CenterVertically) {
          RadioButton(selected = voice.key == voiceKey, onClick = { voiceKey = voice.key }, enabled = ready)
          Column(Modifier.weight(1f)) {
            Text(voice.name, fontSize = 14.sp, color = if (ready) RavenTheme.colors.title else RavenTheme.colors.caption)
            Text(if (ready) voice.detail else "Download its model in Voices", fontSize = 12.sp, color = RavenTheme.colors.caption)
          }
          if (loading == voice.key) {
            androidx.compose.foundation.layout.Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
              androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = RavenTheme.colors.primary)
            }
          } else IconAction(
            if (playing == voice.key) UiR.drawable.ic_mage_stop_circle else UiR.drawable.ic_mage_play_circle,
            "Preview with this book",
            enabled = ready,
            tint = RavenTheme.colors.primary,
          ) {
            if (playing == voice.key) {
              previewer.stop()
            } else {
              scope.launch {
                val text = converter.chapterText(document, selected.minOrNull() ?: 0).ifBlank { document.title }
                previewer.speak(voice, text)
              }
            }
          }
        }
      }
      playing?.takeIf { it.startsWith("!") }?.let { Text(it.drop(1), fontSize = 13.sp, color = RavenTheme.colors.errorBase) }

      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Chapters", Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
        TextButton(onClick = {
          selected = if (selected.size == chapters.size) emptySet() else chapters.indices.toSet()
        }) { Text(if (selected.size == chapters.size && chapters.isNotEmpty()) "Clear" else "Select all") }
      }
      LazyColumn(Modifier.heightIn(max = 260.dp)) {
        itemsIndexed(chapters) { index, title ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
              checked = index in selected,
              onCheckedChange = { checked -> selected = if (checked) selected + index else selected - index },
            )
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            if (index in converted) {
              MageIcon(UiR.drawable.ic_mage_check_circle, "Has audio", size = 18.dp, tint = RavenTheme.colors.successBase)
            }
          }
        }
      }
      Spacer(Modifier.height(4.dp))
      val voice = savedVoices.firstOrNull { it.key == voiceKey }
      Button(
        onClick = {
          previewer.stop()
          if (voice != null) converter.convert(document, selected.sorted(), voice)
        },
        enabled = voice != null && graph.modelInstaller.isInstalled(voice.modelId) && selected.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          when {
            selected.isEmpty() -> "Choose chapters"
            selected.size == 1 -> "Generate 1 chapter"
            else -> "Generate ${selected.size} chapters"
          },
        )
      }
    }
  }
}
