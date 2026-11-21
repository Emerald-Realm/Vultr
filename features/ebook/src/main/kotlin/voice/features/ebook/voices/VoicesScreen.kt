package voice.features.ebook.voices

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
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
  var filter by remember { mutableStateOf(VoiceFilter()) }
  LaunchedEffect(Unit) { phoneVoices = runCatching { SystemSynthesizer.offlineVoices(context) }.getOrDefault(emptyList()) }
  // Downloaded models get their sample sentences made in the background, one voice at a time.
  LaunchedEffect(states) {
    states.filterValues { it == ModelState.Installed }.keys.forEach { graph.sampleCache.prepareModel(it) }
  }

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
        SavedSlots(
          voices = savedVoices,
          playing = playing,
          loading = loading,
          installed = { installer.isInstalled(it.modelId) },
          onPlay = { voice -> if (playing == voice.key) previewer.stop() else previewer.speak(voice) },
          onRemove = { saved.remove(it.key) },
        )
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
          item {
            VoiceFilters(filter, onChange = { filter = it })
          }
          val all = VoiceCatalog.models.flatMap { model ->
            VoiceCatalog.voicesOf(model.id).map { it.toSaved(model) to model.id }
          } + phoneVoices.orEmpty().map { it to VoiceCatalog.SYSTEM }
          val shown = all.filter { (voice, modelId) ->
            val catalogVoice = VoiceCatalog.voices.firstOrNull { it.key == voice.key }
            val gender = catalogVoice?.gender.orEmpty()
            val accent = catalogVoice?.accent.orEmpty()
            (filter.gender == null || gender.equals(filter.gender, ignoreCase = true)) &&
              (filter.accent == null || accent.equals(filter.accent, ignoreCase = true)) &&
              (filter.model == null || filter.model == modelId) &&
              (!filter.downloadedOnly || installer.isInstalled(modelId)) &&
              (filter.query.isBlank() || voice.name.contains(filter.query, ignoreCase = true))
          }
          if (shown.isEmpty()) {
            item { Text("No voices match.", Modifier.padding(vertical = 24.dp), color = RavenTheme.colors.caption) }
          }
          items(shown, key = { it.first.key }) { (voice, modelId) ->
            val installed = installer.isInstalled(modelId)
            val catalogVoice = VoiceCatalog.voices.firstOrNull { it.key == voice.key }
            val isSaved = savedVoices.any { it.key == voice.key }
            VoiceListRow(
              voice = voice,
              subtitle = listOf(
                catalogVoice?.accent.orEmpty(),
                catalogVoice?.gender.orEmpty().replaceFirstChar { it.uppercase() },
                VoiceCatalog.model(modelId)?.name ?: "Phone",
              ).filter { it.isNotBlank() }.joinToString(" · ") + if (installed) "" else " · not downloaded",
              modelId = modelId,
              isPlaying = playing == voice.key,
              isLoading = loading == voice.key,
              canPreview = installed || catalogVoice?.sampleUrl != null,
              onPreview = {
                when {
                  playing == voice.key -> previewer.stop()
                  installed -> previewer.speak(voice)
                  else -> previewer.playSample(voice.key, catalogVoice!!.sampleUrl!!)
                }
              },
              trailing = { SaveButton(isSaved, saved.isFull, { saved.save(voice) }, { saved.remove(voice.key) }) },
            )
          }
          if (savedVoices.size >= SavedVoices.MAX_SAVED) {
            item {
              Text("All five slots are full. Remove a saved voice to save another.", Modifier.padding(top = 12.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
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

data class VoiceFilter(
  val gender: String? = null,
  val accent: String? = null,
  val model: String? = null,
  val downloadedOnly: Boolean = false,
  val query: String = "",
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VoiceFilters(
  filter: VoiceFilter,
  onChange: (VoiceFilter) -> Unit,
) {
  Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    androidx.compose.material3.OutlinedTextField(
      value = filter.query,
      onValueChange = { onChange(filter.copy(query = it)) },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true,
      placeholder = { Text("Search voices") },
      leadingIcon = { voice.features.ebook.MageIcon(UiR.drawable.ic_mage_search, null, size = 20.dp, tint = RavenTheme.colors.caption) },
      shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    )
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChipChoice("All", filter.gender == null) { onChange(filter.copy(gender = null)) }
      ChipChoice("Female", filter.gender == "female") { onChange(filter.copy(gender = "female")) }
      ChipChoice("Male", filter.gender == "male") { onChange(filter.copy(gender = "male")) }
      ChipChoice("American", filter.accent == "American") { onChange(filter.copy(accent = if (filter.accent == "American") null else "American")) }
      ChipChoice("British", filter.accent == "British") { onChange(filter.copy(accent = if (filter.accent == "British") null else "British")) }
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChipChoice("Any model", filter.model == null) { onChange(filter.copy(model = null)) }
      VoiceCatalog.models.forEach { model ->
        ChipChoice(model.name.substringBefore(" ·").substringBefore(" ("), filter.model == model.id) { onChange(filter.copy(model = model.id)) }
      }
      ChipChoice("Phone", filter.model == VoiceCatalog.SYSTEM) { onChange(filter.copy(model = VoiceCatalog.SYSTEM)) }
      ChipChoice("Downloaded", filter.downloadedOnly) { onChange(filter.copy(downloadedOnly = !filter.downloadedOnly)) }
    }
  }
}

@Composable
private fun ChipChoice(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 13.sp) })
}

private fun avatarColor(modelId: String): androidx.compose.ui.graphics.Color = when (modelId) {
  VoiceCatalog.KOKORO -> androidx.compose.ui.graphics.Color(0xFFD546A4)
  VoiceCatalog.PHONON -> androidx.compose.ui.graphics.Color(0xFF168CC3)
  VoiceCatalog.PIPER_LESSAC_HIGH -> androidx.compose.ui.graphics.Color(0xFFF5A019)
  else -> androidx.compose.ui.graphics.Color(0xFF5E6B7A)
}

@Composable
private fun VoiceAvatar(
  name: String,
  modelId: String,
  size: androidx.compose.ui.unit.Dp = 40.dp,
) {
  androidx.compose.foundation.layout.Box(
    Modifier
      .size(size)
      .clip(androidx.compose.foundation.shape.CircleShape)
      .background(avatarColor(modelId)),
    contentAlignment = Alignment.Center,
  ) {
    Text(name.take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
private fun VoiceListRow(
  voice: SavedVoice,
  subtitle: String,
  modelId: String,
  isPlaying: Boolean,
  isLoading: Boolean,
  canPreview: Boolean,
  onPreview: () -> Unit,
  trailing: @Composable () -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    VoiceAvatar(voice.name, modelId)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(voice.name, fontSize = 15.sp, color = RavenTheme.colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(subtitle, fontSize = 12.sp, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (isLoading) {
      androidx.compose.foundation.layout.Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = RavenTheme.colors.primary)
      }
    } else {
      IconAction(
        if (isPlaying) UiR.drawable.ic_mage_stop_circle else UiR.drawable.ic_mage_play_circle,
        if (isPlaying) "Stop sample" else "Play sample",
        enabled = canPreview,
        tint = RavenTheme.colors.primary,
        onClick = onPreview,
      )
    }
    trailing()
  }
}

/** The five saved slots as avatars; empty slots stay visible so the limit is clear. */
@Composable
private fun SavedSlots(
  voices: List<SavedVoice>,
  playing: String?,
  loading: String?,
  installed: (SavedVoice) -> Boolean,
  onPlay: (SavedVoice) -> Unit,
  onRemove: (SavedVoice) -> Unit,
) {
  var selected by remember { mutableStateOf<SavedVoice?>(null) }
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    repeat(SavedVoices.MAX_SAVED) { slot ->
      val voice = voices.getOrNull(slot)
      Column(Modifier.weight(1f).clickable(enabled = voice != null) { selected = voice }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (voice == null) {
          androidx.compose.foundation.layout.Box(
            Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
              .border(1.dp, RavenTheme.colors.borderAvg, androidx.compose.foundation.shape.CircleShape),
          )
          Text("Empty", fontSize = 11.sp, color = RavenTheme.colors.caption)
        } else {
          androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            VoiceAvatar(voice.name, voice.modelId, 48.dp)
            if (loading == voice.key) androidx.compose.material3.CircularProgressIndicator(Modifier.size(52.dp), strokeWidth = 2.dp, color = RavenTheme.colors.primary)
          }
          Text(voice.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing == voice.key) RavenTheme.colors.primary else RavenTheme.colors.title)
        }
      }
    }
  }
  selected?.let { voice ->
    AlertDialog(
      onDismissRequest = { selected = null },
      title = { Text(voice.name) },
      text = { Text(voice.detail) },
      confirmButton = {
        TextButton(onClick = {
          onPlay(voice)
          selected = null
        }, enabled = installed(voice)) { Text("Play sample") }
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
