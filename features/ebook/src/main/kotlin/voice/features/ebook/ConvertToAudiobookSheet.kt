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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConvertToAudiobookSheet(
  document: SourceDocument,
  onDismiss: () -> Unit,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val converter = graph.audiobookConverter
  val state by remember(document.id) { converter.state(document.id) }.collectAsState()
  var voices by remember { mutableStateOf<List<ReaderVoice>?>(null) }
  var chapters by remember { mutableStateOf<List<String>>(emptyList()) }
  var selectedVoice by remember { mutableStateOf<String?>(null) }
  var wholeBook by remember { mutableStateOf(true) }
  var selectedChapters by remember { mutableStateOf(setOf<Int>()) }

  LaunchedEffect(document.id) {
    voices = runCatching { converter.voices() }.getOrDefault(emptyList())
    selectedVoice = voices?.firstOrNull()?.name
    chapters = runCatching { converter.chapterTitles(document) }.getOrDefault(emptyList())
  }
  DisposableEffect(Unit) { onDispose { converter.stopSample() } }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("Make an audiobook", style = MaterialTheme.typography.titleLarge)
      Text(document.title, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
      val consented by graph.ebookPreferences.conversionConsent.collectAsState()
      var confirmed by remember { mutableStateOf(false) }
      if (!consented) {
        Text("Before you start", color = RavenTheme.colors.title)
        Text(
          "Make audiobooks only from books you own or have permission to copy. The audio is for your own personal use. Do not share, sell, or upload it unless the rights holder allows it. Copyright rules differ between countries.",
          fontSize = 13.sp,
          color = RavenTheme.colors.caption,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
          Text("I own this book or have permission, and the audio is for my personal use.", fontSize = 13.sp)
        }
        Button(
          onClick = { graph.ebookPreferences.acceptConversionTerms() },
          enabled = confirmed,
          modifier = Modifier.fillMaxWidth(),
        ) { Text("Continue") }
        return@Column
      }
      when (val current = state) {
        is ConversionState.Running -> {
          Text("Recording chapter ${current.chapter} of ${current.totalChapters}: ${current.chapterTitle}", color = RavenTheme.colors.title)
          LinearProgressIndicator(
            progress = { (current.chapter - 1f) / current.totalChapters },
            modifier = Modifier.fillMaxWidth(),
          )
          Text("You can keep using Raven. The audiobook appears in the Audiobook Library when it is ready.", fontSize = 13.sp, color = RavenTheme.colors.caption)
          OutlinedButton(onClick = { converter.cancel(document.id) }, modifier = Modifier.fillMaxWidth()) { Text("Stop") }
        }
        is ConversionState.Done -> {
          Text("Your audiobook is ready in the Audiobook Library.", color = RavenTheme.colors.title)
          Button(onClick = {
            onDismiss()
            graph.ebookNavigator.goTo(Destination.BookDetails(BookId(current.audiobookFolderUri)))
          }, modifier = Modifier.fillMaxWidth()) { Text("Open audiobook") }
        }
        else -> {
          if (current is ConversionState.Failed) Text(current.message, color = RavenTheme.colors.errorBase, fontSize = 13.sp)
          val available = voices
          when {
            available == null -> Text("Looking for voices on this device…", color = RavenTheme.colors.caption)
            available.isEmpty() -> Text(
              "No offline voice is installed. Install one in Android Settings › Text-to-speech, then try again.",
              color = RavenTheme.colors.caption,
            )
            else -> {
              Text("Voice", fontSize = 13.sp, color = RavenTheme.colors.caption)
              LazyColumn(Modifier.heightIn(max = 180.dp)) {
                itemsIndexed(available) { _, voice ->
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = voice.name == selectedVoice, onClick = { selectedVoice = voice.name })
                    Text(voice.label, Modifier.weight(1f), fontSize = 14.sp)
                  }
                }
              }
              TextButton(onClick = { converter.playSample(selectedVoice) }) { Text("Play a sample") }
              Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = wholeBook, onClick = { wholeBook = true })
                Text("Whole book")
                Spacer(Modifier.padding(8.dp))
                RadioButton(selected = !wholeBook, onClick = { wholeBook = false })
                Text("Chosen chapters")
              }
              if (!wholeBook) {
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                  itemsIndexed(chapters) { index, title ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Checkbox(
                        checked = index in selectedChapters,
                        onCheckedChange = { checked -> selectedChapters = if (checked) selectedChapters + index else selectedChapters - index },
                      )
                      Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    }
                  }
                }
              }
              Spacer(Modifier.height(4.dp))
              Button(
                onClick = {
                  converter.stopSample()
                  converter.convert(document, if (wholeBook) null else selectedChapters.sorted(), selectedVoice)
                },
                enabled = wholeBook || selectedChapters.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
              ) { Text("Make audiobook") }
              Text(
                "Raven records the audio on this device. The text never leaves your phone.",
                fontSize = 12.sp,
                color = RavenTheme.colors.caption,
              )
            }
          }
        }
      }
    }
  }
}
