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
import voice.features.ebook.captions.CaptionModel
import voice.features.ebook.captions.CaptionsStorageCard
import voice.features.ebook.formatBytes
import voice.core.ui.R as UiR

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
  var phoneVoices by remember { mutableStateOf<List<SavedVoice>?>(null) }
  var removing by remember { mutableStateOf<TtsModel?>(null) }
  var filter by remember { mutableStateOf(VoiceFilter()) }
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

  val model = VoiceCatalog.model(VoiceCatalog.PHONON)!!
  val modelState = states[model.id] ?: ModelState.NotInstalled

  RavenScreen {
    ScreenHeader("Voices", onBack = { graph.ebookNavigator.goBack() })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
      item {
        SectionLabel("Saved voices · ${savedVoices.size} of ${SavedVoices.MAX_SAVED}")
        SavedSlots(
          voices = savedVoices,
          playing = playing,
          loading = loading,
          canPlay = { it.modelId != VoiceCatalog.SYSTEM || installer.isInstalled(it.modelId) },
          onPlay = { voice -> if (playing == voice.key) previewer.stop() else previewer.speak(voice) },
          onRemove = { saved.remove(it.key) },
        )
        playing?.takeIf { it.startsWith("!") }?.let { Text(it.drop(1), fontSize = 13.sp, color = RavenTheme.colors.errorBase) }
      }
      if (modelState != ModelState.Installed) {
        item {
          VoiceDownloadCard(
            model = model,
            state = modelState,
            onInstall = { installer.install(model) },
            onCancel = { installer.cancel(model.id) },
          )
        }
      }
      item {
        VoiceFilters(filter, onChange = { filter = it })
      }
      val all = VoiceCatalog.voices.map { it.toSaved(VoiceCatalog.model(it.modelId)!!) to it.modelId } +
        phoneVoices.orEmpty().map { it to VoiceCatalog.SYSTEM }
      val shown = all.filter { (voice, modelId) ->
        val catalogVoice = VoiceCatalog.voices.firstOrNull { it.key == voice.key }
        (filter.phone == (modelId == VoiceCatalog.SYSTEM) || filter == VoiceFilter()) &&
          (filter.gender == null || catalogVoice?.gender.equals(filter.gender, ignoreCase = true)) &&
          (filter.accent == null || catalogVoice?.accent.equals(filter.accent, ignoreCase = true))
      }
      items(shown, key = { it.first.key }) { (voice, modelId) ->
        val catalogVoice = VoiceCatalog.voices.firstOrNull { it.key == voice.key }
        val isSaved = savedVoices.any { it.key == voice.key }
        VoiceListRow(
          voice = voice,
          subtitle = if (catalogVoice != null) {
            listOf(
              catalogVoice.accent,
              catalogVoice.gender.replaceFirstChar { it.uppercase() },
              if (catalogVoice.modelId in PIPER_MODEL_IDS) "Fast" else "",
            ).filter { it.isNotBlank() }.joinToString(" · ")
          } else {
            "Phone voice"
          },
          modelId = modelId,
          isPlaying = playing == voice.key,
          isLoading = loading == voice.key,
          canPreview = true,
          onPreview = { if (playing == voice.key) previewer.stop() else previewer.speak(voice) },
          trailing = { SaveButton(isSaved, saved.isFull, { saved.save(voice) }, { saved.remove(voice.key) }) },
        )
      }
      if (savedVoices.size >= SavedVoices.MAX_SAVED) {
        item {
          Text("All five slots are full. Remove a saved voice to save another.", Modifier.padding(top = 12.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
        }
      }
      // Phonon's download card sits at the top until it is installed. Each fast Piper model is
      // its own download, because the listener may want only one of them.
      val shownModels = VoiceCatalog.models.filter { it.id != VoiceCatalog.PHONON || modelState == ModelState.Installed }
      item { SectionLabel("Voice models") }
      items(shownModels, key = { "model-" + it.id }) { shownModel ->
        ModelCard(
          model = shownModel,
          state = states[shownModel.id] ?: ModelState.NotInstalled,
          onInstall = { installer.install(shownModel) },
          onCancel = { installer.cancel(shownModel.id) },
          onRemove = { removing = shownModel },
        )
      }
      if (states[CaptionModel.id] == ModelState.Installed) {
        item {
          SectionLabel("Captions")
          CaptionsStorageCard(graph)
        }
      }
      item {
        PhoneVoicesCard {
          context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
      }
    }
  }
}

/**
 * The one download Raven's voices need. Samples play before it, so the listener can choose
 * first and download once.
 */
@Composable
private fun VoiceDownloadCard(
  model: TtsModel,
  state: ModelState,
  onInstall: () -> Unit,
  onCancel: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    shape = RoundedCornerShape(12.dp),
    color = RavenTheme.colors.bgSecondary,
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Download the voices once", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      Text(
        "One ${formatBytes(model.installedSizeBytes)} download gives you all ${VoiceCatalog.voicesOf(model.id).size} Phonon voices. You can play every sample now.",
        fontSize = 13.sp,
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
          androidx.compose.material3.Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) { Text("Resume download") }
        }
        is ModelState.Failed -> {
          Text(state.message, fontSize = 13.sp, color = RavenTheme.colors.errorBase)
          androidx.compose.material3.Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
        }
        else -> androidx.compose.material3.Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
          Text("Download voices · ${formatBytes(model.installedSizeBytes)}")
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
      Detail("Size", formatBytes(model.installedSizeBytes))
      Detail("Licence", model.licence)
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
  val phone: Boolean = false,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VoiceFilters(
  filter: VoiceFilter,
  onChange: (VoiceFilter) -> Unit,
) {
  Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    // Two rows of three, stretched to the full width.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChipChoice("All", filter == VoiceFilter(), Modifier.weight(1f)) { onChange(VoiceFilter()) }
      ChipChoice("Male", filter.gender == "male", Modifier.weight(1f)) { onChange(filter.copy(gender = "male", phone = false)) }
      ChipChoice("Female", filter.gender == "female", Modifier.weight(1f)) { onChange(filter.copy(gender = "female", phone = false)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChipChoice("American", filter.accent == "American", Modifier.weight(1f)) { onChange(filter.copy(accent = if (filter.accent == "American") null else "American", phone = false)) }
      ChipChoice("British", filter.accent == "British", Modifier.weight(1f)) { onChange(filter.copy(accent = if (filter.accent == "British") null else "British", phone = false)) }
      ChipChoice("Phone", filter.phone, Modifier.weight(1f)) { onChange(VoiceFilter(phone = !filter.phone)) }
    }
  }
}

@Composable
private fun ChipChoice(
  label: String,
  selected: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    modifier = modifier,
    label = { Text(label, Modifier.fillMaxWidth(), fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
  )
}

/** Female voices are pink and male voices blue, so the two groups read apart at a glance. */
private fun avatarColor(gender: String?): androidx.compose.ui.graphics.Color = when (gender?.lowercase()) {
  "female" -> androidx.compose.ui.graphics.Color(0xFFD546A4)
  "male" -> androidx.compose.ui.graphics.Color(0xFF168CC3)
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
      .background(avatarColor(VoiceCatalog.voices.firstOrNull { it.modelId == modelId && it.name == name }?.gender)),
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
  canPlay: (SavedVoice) -> Boolean,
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
        }, enabled = canPlay(voice)) { Text("Play sample") }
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
