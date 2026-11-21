package voice.features.ebook.voices

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

private enum class VoicesTab(val label: String) { Voices("Voices"), Models("Models") }

@Composable
fun VoicesScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val installer = graph.modelInstaller
  val saved = graph.savedVoices
  val previewer = graph.voicePreviewer
  val context = LocalContext.current
  val states by installer.states.collectAsState()
  val savedVoices by saved.voices.collectAsState()
  val playing by previewer.playing.collectAsState()
  val loading by previewer.loading.collectAsState()
  var tab by remember { mutableStateOf(VoicesTab.Voices) }
  var phoneVoices by remember { mutableStateOf<List<SavedVoice>?>(null) }
  var removing by remember { mutableStateOf<TtsModel?>(null) }
  LaunchedEffect(Unit) { phoneVoices = runCatching { SystemSynthesizer.offlineVoices(context) }.getOrDefault(emptyList()) }

  removing?.let { model ->
    val dependent = savedVoices.filter { it.modelId == model.id }
    AlertDialog(
      onDismissRequest = { removing = null },
      title = { Text("Remove ${model.name}?") },
      text = {
        Text(
          if (dependent.isEmpty()) {
            "Frees ${formatBytes(model.installedSizeBytes)}. Audiobooks you already made keep their audio."
          } else {
            "${dependent.joinToString { it.name }} will stop working until you download the model again. Audiobooks you already made keep their audio."
          },
        )
      },
      confirmButton = {
        TextButton(onClick = {
          installer.remove(model.id)
          removing = null
        }) { Text("Remove") }
      },
      dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
    )
  }

  RavenScreen {
    ScreenHeader("Voices", onBack = { graph.ebookNavigator.goBack() })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
      item {
        SectionLabel("Saved voices · ${savedVoices.size} of ${SavedVoices.MAX_SAVED}")
        if (savedVoices.isEmpty()) {
          Text("Save up to five voices to use them for audiobooks.", fontSize = 14.sp, color = RavenTheme.colors.caption)
        }
        savedVoices.forEach { voice ->
          VoiceRow(
            title = voice.name,
            subtitle = (VoiceCatalog.model(voice.modelId)?.name ?: "Phone voice") +
              if (installer.isInstalled(voice.modelId)) "" else " · not downloaded",
            isPlaying = playing == voice.key,
                isLoading = loading == voice.key,
            canPreview = installer.isInstalled(voice.modelId),
            onPreview = { if (playing == voice.key) previewer.stop() else previewer.speak(voice, PREVIEW_TEXT) },
            trailing = { IconAction(UiR.drawable.ic_mage_trash, "Remove ${voice.name}") { saved.remove(voice.key) } },
          )
        }
        playing?.takeIf { it.startsWith("!") }?.let { Text(it.drop(1), fontSize = 13.sp, color = RavenTheme.colors.errorBase) }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          VoicesTab.entries.forEach { option ->
            FilterChip(selected = tab == option, onClick = { tab = option }, label = { Text(option.label) })
          }
        }
      }
      when (tab) {
        VoicesTab.Models -> {
          items(VoiceCatalog.models, key = { it.id }) { model ->
            ModelCard(
              model = model,
              state = states[model.id] ?: ModelState.NotInstalled,
              onInstall = { installer.install(model) },
              onCancel = { installer.cancel(model.id) },
              onRemove = { removing = model },
            )
          }
          item {
            PhoneVoicesCard {
              context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
          }
        }
        VoicesTab.Voices -> {
          VoiceCatalog.models.forEach { model ->
            item(key = "header-${model.id}") {
              val installed = states[model.id] == ModelState.Installed
              SectionLabel(if (installed) model.name else "${model.name} · ${formatBytes(model.downloadBytes)} download")
            }
            items(VoiceCatalog.voicesOf(model.id), key = { it.key }) { voice ->
              val installed = states[model.id] == ModelState.Installed
              val savedVoice = voice.toSaved(model)
              val isSaved = savedVoices.any { it.key == voice.key }
              VoiceRow(
                title = voice.name,
                subtitle = listOf(voice.accent, voice.gender).filter { it.isNotBlank() }.joinToString(" · "),
                isPlaying = playing == voice.key,
                isLoading = loading == voice.key,
                canPreview = installed || voice.sampleUrl != null,
                onPreview = {
                  when {
                    playing == voice.key -> previewer.stop()
                    installed -> previewer.speak(savedVoice, PREVIEW_TEXT)
                    else -> previewer.playSample(voice.key, voice.sampleUrl!!)
                  }
                },
                trailing = { SaveButton(isSaved, saved.isFull, { saved.save(savedVoice) }, { saved.remove(voice.key) }) },
              )
            }
          }
          item(key = "header-phone") { SectionLabel("Phone voices") }
          val phone = phoneVoices
          if (phone == null) {
            item { Text("Looking for voices on this phone…", fontSize = 14.sp, color = RavenTheme.colors.caption) }
          } else if (phone.isEmpty()) {
            item { Text("No offline voices are installed on this phone.", fontSize = 14.sp, color = RavenTheme.colors.caption) }
          } else {
            items(phone, key = { it.key }) { voice ->
              val isSaved = savedVoices.any { it.key == voice.key }
              VoiceRow(
                title = voice.name,
                subtitle = voice.detail,
                isPlaying = playing == voice.key,
                isLoading = loading == voice.key,
                canPreview = true,
                onPreview = { if (playing == voice.key) previewer.stop() else previewer.speak(voice, PREVIEW_TEXT) },
                trailing = { SaveButton(isSaved, saved.isFull, { saved.save(voice) }, { saved.remove(voice.key) }) },
              )
            }
          }
          if (savedVoices.size >= SavedVoices.MAX_SAVED) {
            item {
              Text(
                "All five slots are full. Remove a saved voice to save another.",
                Modifier.padding(top = 12.dp),
                fontSize = 13.sp,
                color = RavenTheme.colors.caption,
              )
            }
          }
        }
      }
    }
  }
}

private const val PREVIEW_TEXT = "It was a quiet evening, and the story was just about to begin."

private fun CatalogVoice.toSaved(model: TtsModel) = SavedVoice(
  modelId = modelId,
  voiceId = voiceId,
  name = name,
  detail = listOf(model.name, accent).filter { it.isNotBlank() }.joinToString(" · "),
)

@Composable
private fun SectionLabel(text: String) {
  Text(text, Modifier.padding(top = 16.dp, bottom = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
}

@Composable
private fun SaveButton(
  isSaved: Boolean,
  full: Boolean,
  onSave: () -> Unit,
  onRemove: () -> Unit,
) {
  if (isSaved) {
    IconAction(UiR.drawable.ic_mage_bookmark_check, "Saved. Tap to remove", tint = RavenTheme.colors.primary, onClick = onRemove)
  } else {
    IconAction(UiR.drawable.ic_mage_bookmark_plus, "Save voice", enabled = !full, onClick = onSave)
  }
}

@Composable
private fun VoiceRow(
  title: String,
  subtitle: String,
  isPlaying: Boolean,
  isLoading: Boolean = false,
  canPreview: Boolean,
  onPreview: () -> Unit,
  trailing: @Composable () -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    if (isLoading) {
      androidx.compose.foundation.layout.Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = RavenTheme.colors.primary)
      }
    } else {
      IconAction(
        if (isPlaying) UiR.drawable.ic_mage_stop_circle else UiR.drawable.ic_mage_play_circle,
        if (isPlaying) "Stop preview" else "Preview $title",
        enabled = canPreview,
        tint = RavenTheme.colors.primary,
        onClick = onPreview,
      )
    }
    Column(Modifier.weight(1f)) {
      Text(title, fontSize = 15.sp, color = RavenTheme.colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (subtitle.isNotBlank()) Text(subtitle, fontSize = 12.sp, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    trailing()
  }
}

@Composable
private fun ModelCard(
  model: TtsModel,
  state: ModelState,
  onInstall: () -> Unit,
  onCancel: () -> Unit,
  onRemove: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
  ) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(model.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
          Text(model.provider, fontSize = 12.sp, color = RavenTheme.colors.caption)
        }
        when (state) {
          ModelState.Installed -> IconAction(UiR.drawable.ic_mage_trash, "Remove ${model.name}", onClick = onRemove)
          is ModelState.Downloading, ModelState.Verifying -> IconAction(UiR.drawable.ic_mage_multiply, "Stop download", onClick = onCancel)
          else -> IconAction(UiR.drawable.ic_mage_download, "Download ${model.name}", tint = RavenTheme.colors.primary, onClick = onInstall)
        }
      }
      Spacer(Modifier.height(8.dp))
      Detail("Language", model.language)
      Detail("Voices", "${VoiceCatalog.voicesOf(model.id).size}")
      Detail("Download", formatBytes(model.downloadBytes))
      Detail("On phone", formatBytes(model.installedSizeBytes))
      Detail("Licence", model.licence)
      Detail("Runs on", "${model.runtime} · offline")
      when (state) {
        is ModelState.Downloading -> Progress(state.doneBytes, state.totalBytes, "Downloading")
        ModelState.Verifying -> Progress(1, 1, "Checking files")
        is ModelState.Paused -> Progress(state.doneBytes, state.totalBytes, "Paused · tap download to resume")
        is ModelState.Failed -> Text(state.message, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.errorBase)
        ModelState.Installed -> Text("Downloaded", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.successBase)
        ModelState.NotInstalled -> Unit
      }
    }
  }
}

@Composable
private fun Detail(
  label: String,
  value: String,
) {
  Row(Modifier.padding(vertical = 1.dp)) {
    Text(label, Modifier.weight(0.35f), fontSize = 12.sp, color = RavenTheme.colors.caption)
    Text(value, Modifier.weight(0.65f), fontSize = 12.sp, color = RavenTheme.colors.subTitle)
  }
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

@Composable
private fun PhoneVoicesCard(onOpenSettings: () -> Unit) {
  Surface(
    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
  ) {
    Column(Modifier.padding(16.dp)) {
      Text("Phone voices", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      Text(
        "Voices from your phone's speech engine. Raven does not download them; which voices exist and whether they work offline depends on that engine.",
        fontSize = 12.sp,
        color = RavenTheme.colors.caption,
      )
      TextButton(onClick = onOpenSettings) { Text("Open phone speech settings") }
    }
  }
}
