package voice.features.ebook.voices

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.features.ebook.EbookGraph
import voice.features.ebook.IconAction
import voice.features.ebook.RavenScreen
import voice.features.ebook.ScreenHeader
import voice.features.ebook.formatBytes
import voice.core.ui.R as UiR

@Composable
fun VoicesScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val installer = graph.modelInstaller
  val previewer = graph.voicePreviewer
  val saved = graph.savedVoices
  val state = installer.states.collectAsState().value[VoiceModel.id] ?: ModelState.NotInstalled
  val savedVoices by saved.voices.collectAsState()
  val playing by previewer.playing.collectAsState()
  var removing by remember { mutableStateOf(false) }
  var filter by remember { mutableStateOf(VoiceFilter()) }
  DisposableEffect(Unit) { onDispose { previewer.stop() } }

  if (removing) {
    RemoveVoicesDialog(
      onRemove = {
        installer.remove(VoiceModel.id)
        removing = false
      },
      onDismiss = { removing = false },
    )
  }

  RavenScreen {
    ScreenHeader("Voices", onBack = { graph.ebookNavigator.goBack() })
    LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
    ) {
      if (state != ModelState.Installed) {
        item {
          VoiceDownloadCard(
            state = state,
            onInstall = { installer.install(VoiceModel) },
            onCancel = { installer.cancel(VoiceModel.id) },
          )
        }
      }
      item { SavedVoicesSection(savedVoices, playing, previewer, onRemove = { saved.remove(it.key) }) }
      item { VoiceFilters(filter, onChange = { filter = it }) }
      items(VoiceCatalog.voices.filter(filter::matches), key = { it.key }) { voice ->
        VoiceListRow(
          voice = voice,
          isPlaying = playing == voice.key,
          isSaved = savedVoices.any { it.key == voice.key },
          canSave = savedVoices.size < SavedVoices.MAX_SAVED,
          onPreview = { if (playing == voice.key) previewer.stop() else previewer.speak(voice.toSaved()) },
          onSave = { saved.save(voice.toSaved()) },
          onRemove = { saved.remove(voice.key) },
        )
      }
      if (state == ModelState.Installed) {
        item {
          DownloadedRow(
            title = "Voices on this phone",
            detail = formatBytes(VoiceModel.installedSizeBytes),
            removeLabel = "Remove the voices",
            onRemove = { removing = true },
            modifier = Modifier.padding(top = 20.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun RemoveVoicesDialog(
  onRemove: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Remove the voices?") },
    text = {
      Text(
        "This frees ${formatBytes(VoiceModel.installedSizeBytes)}. The audiobooks you made keep their audio. " +
          "You can download the voices again at any time.",
      )
    },
    confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

/** The one download the voices need. Samples play before it, so the listener can choose first. */
@Composable
private fun VoiceDownloadCard(
  state: ModelState,
  onInstall: () -> Unit,
  onCancel: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgSecondary,
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Get all ${VoiceCatalog.voices.size} voices", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      Text(
        "One download, and your phone can read any e-book aloud without the internet. You can play the samples first.",
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = RavenTheme.colors.caption,
      )
      when (state) {
        is ModelState.Downloading -> {
          Progress(state.doneBytes, state.totalBytes, "Downloading")
          TextButton(onClick = onCancel) { Text("Stop") }
        }
        ModelState.Verifying -> Progress(1, 1, "Checking files")
        is ModelState.Paused -> {
          Progress(state.doneBytes, state.totalBytes, "Paused")
          DownloadButton("Continue the download", onInstall)
        }
        is ModelState.Failed -> {
          Text(state.message, fontSize = 13.sp, color = RavenTheme.colors.errorBase)
          DownloadButton("Try again", onInstall)
        }
        else -> DownloadButton("Download · ${formatBytes(VoiceModel.downloadBytes)}", onInstall)
      }
    }
  }
}

@Composable
private fun DownloadButton(
  label: String,
  onClick: () -> Unit,
) {
  Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(label) }
}

@Composable
private fun Progress(
  done: Long,
  total: Long,
  label: String,
) {
  Column(Modifier.padding(top = 8.dp)) {
    LinearProgressIndicator(progress = { if (total > 0) done.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
    Text("$label · ${formatBytes(done)} of ${formatBytes(total)}", fontSize = 12.sp, color = RavenTheme.colors.caption)
  }
}

/** Says what a download uses on the phone, and frees it. */
@Composable
internal fun DownloadedRow(
  title: String,
  detail: String,
  removeLabel: String,
  onRemove: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = RavenTheme.colors.bgSecondary) {
    Row(Modifier.padding(start = 16.dp, top = 10.dp, end = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(title, fontSize = 15.sp, color = RavenTheme.colors.title)
        Text(detail, fontSize = 13.sp, color = RavenTheme.colors.caption)
      }
      IconAction(UiR.drawable.ic_mage_trash, removeLabel, onClick = onRemove)
    }
  }
}

internal data class VoiceFilter(
  val gender: String? = null,
  val accent: String? = null,
) {
  fun matches(voice: CatalogVoice): Boolean =
    (gender == null || voice.gender == gender) && (accent == null || voice.accent == accent)
}

@Composable
private fun VoiceFilters(
  filter: VoiceFilter,
  onChange: (VoiceFilter) -> Unit,
) {
  Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Choice("All", filter == VoiceFilter()) { onChange(VoiceFilter()) }
    Choice("Male", filter.gender == "male") { onChange(filter.copy(gender = "male".takeIf { filter.gender != it })) }
    Choice("Female", filter.gender == "female") { onChange(filter.copy(gender = "female".takeIf { filter.gender != it })) }
    Choice("American", filter.accent == "American") { onChange(filter.copy(accent = "American".takeIf { filter.accent != it })) }
    Choice("British", filter.accent == "British") { onChange(filter.copy(accent = "British".takeIf { filter.accent != it })) }
  }
}

@Composable
private fun Choice(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 13.sp, maxLines = 1) })
}

/** Female voices are pink and male voices blue, so the two groups read apart at a glance. */
@Composable
private fun VoiceAvatar(
  voice: CatalogVoice,
  size: Dp,
) {
  Box(
    Modifier.size(size).clip(CircleShape).background(if (voice.gender == "female") Color(0xFFD546A4) else Color(0xFF168CC3)),
    contentAlignment = Alignment.Center,
  ) {
    Text(voice.name.take(1), color = Color.White, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
private fun VoiceListRow(
  voice: CatalogVoice,
  isPlaying: Boolean,
  isSaved: Boolean,
  canSave: Boolean,
  onPreview: () -> Unit,
  onSave: () -> Unit,
  onRemove: () -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    VoiceAvatar(voice, 40.dp)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(voice.name, fontSize = 15.sp, color = RavenTheme.colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(voice.detail, fontSize = 12.sp, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    IconAction(
      if (isPlaying) UiR.drawable.ic_mage_stop_circle else UiR.drawable.ic_mage_play_circle,
      if (isPlaying) "Stop the sample" else "Play a sample of ${voice.name}",
      tint = RavenTheme.colors.primary,
      onClick = onPreview,
    )
    if (isSaved) {
      IconAction(UiR.drawable.ic_mage_bookmark_check, "${voice.name} is saved. Tap to remove", tint = RavenTheme.colors.primary, onClick = onRemove)
    } else {
      IconAction(UiR.drawable.ic_mage_bookmark_plus, "Save ${voice.name}", enabled = canSave, onClick = onSave)
    }
  }
}

@Composable
private fun SavedVoicesSection(
  voices: List<SavedVoice>,
  playing: String?,
  previewer: VoicePreviewer,
  onRemove: (SavedVoice) -> Unit,
) {
  var selected by remember { mutableStateOf<SavedVoice?>(null) }
  Column(Modifier.padding(bottom = 8.dp)) {
    Text("Saved voices · ${voices.size} of ${SavedVoices.MAX_SAVED}", fontSize = 13.sp, color = RavenTheme.colors.caption)
    if (voices.isEmpty()) {
      Text(
        "Save the voices you like. You choose from them when you make an audiobook.",
        Modifier.padding(top = 6.dp),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RavenTheme.colors.subTitle,
      )
    } else {
      Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        voices.forEach { voice ->
          Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { selected = voice }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            VoiceCatalog.voice(voice.key)?.let { VoiceAvatar(it, 48.dp) }
            Text(
              voice.name,
              Modifier.padding(top = 4.dp),
              fontSize = 12.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              color = if (playing == voice.key) RavenTheme.colors.primary else RavenTheme.colors.title,
            )
          }
        }
        repeat(SavedVoices.MAX_SAVED - voices.size) { Spacer(Modifier.weight(1f)) }
      }
    }
    if (voices.size == SavedVoices.MAX_SAVED) {
      Text("Remove a saved voice to save another.", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
    }
    playing?.takeIf { it.startsWith("!") }?.let {
      Text(it.drop(1), Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.errorBase)
    }
  }
  selected?.let { voice ->
    AlertDialog(
      onDismissRequest = { selected = null },
      title = { Text(voice.name) },
      text = { Text(voice.detail) },
      confirmButton = {
        TextButton(onClick = {
          previewer.speak(voice)
          selected = null
        }) { Text("Play sample") }
      },
      dismissButton = {
        TextButton(onClick = {
          onRemove(voice)
          selected = null
        }) { Text("Remove", color = RavenTheme.colors.errorBase) }
      },
    )
  }
}
