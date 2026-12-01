package voice.features.ebook

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import voice.features.ebook.voices.ModelState
import voice.features.ebook.voices.VoiceCatalog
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
  val state by remember(document.id) { converter.state(document.id) }.collectAsState()
  val savedVoices by graph.savedVoices.voices.collectAsState()
  val consented by graph.ebookPreferences.conversionConsent.collectAsState()
  val playing by previewer.playing.collectAsState()
  val loading by previewer.loading.collectAsState()
  var chapters by remember { mutableStateOf<List<String>>(emptyList()) }
  var converted by remember { mutableStateOf(setOf<Int>()) }
  var voiceKey by rememberSaveable { mutableStateOf<String?>(null) }
  // Kept across a visit to Voices. A Set cannot be saved directly, so it is saved as an IntArray.
  var selected by rememberSaveable(stateSaver = ChapterSelectionSaver) { mutableStateOf(setOfNotNull(initialChapter)) }
  var confirmed by remember { mutableStateOf(false) }
  val context = androidx.compose.ui.platform.LocalContext.current
  // Battery limits slow or stop making when the screen is off. Raven asks once to be exempt,
  // after the notification question, so the two dialogs do not overlap.
  fun askBatteryExemption() {
    val power = context.getSystemService(android.os.PowerManager::class.java)
    if (power?.isIgnoringBatteryOptimizations(context.packageName) == false && !graph.ebookPreferences.askedBatteryExemption) {
      graph.ebookPreferences.askedBatteryExemption = true
      graph.ebookNavigator.goTo(Destination.BatteryOptimization)
    }
  }
  val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
  ) { askBatteryExemption() }

  LaunchedEffect(document.id, state.milestone) {
    chapters = runCatching { converter.chapterTitles(document) }.getOrDefault(emptyList())
    converted = converter.convertedChapters(document)
  }
  LaunchedEffect(savedVoices) {
    if (voiceKey == null || savedVoices.none { it.key == voiceKey }) {
      voiceKey = (savedVoices.firstOrNull { graph.modelInstaller.isInstalled(it.modelId) } ?: savedVoices.firstOrNull())?.key
    }
  }
  var estimate by remember { mutableStateOf<Long?>(null) }
  LaunchedEffect(selected, voiceKey) {
    val voice = savedVoices.firstOrNull { it.key == voiceKey }
    estimate = if (voice == null || selected.isEmpty()) null else runCatching { converter.estimateSeconds(document, selected, voice) }.getOrNull()
  }
  DisposableEffect(Unit) { onDispose { previewer.stop() } }
  // Loading a model takes seconds, so it starts while the listener picks chapters.
  LaunchedEffect(voiceKey, consented) {
    if (consented) savedVoices.firstOrNull { it.key == voiceKey }?.let { graph.enginePool.warm(it) }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        // The sheet changes height between choosing and progress; this makes that a glide, not a jump.
        .animateContentSize()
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
        Row(
          Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = confirmed, role = Role.Checkbox) { confirmed = it },
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Checkbox(checked = confirmed, onCheckedChange = null)
          Spacer(Modifier.width(12.dp))
          Text("I own this book or have permission", fontSize = 14.sp)
        }
        Button(onClick = { graph.ebookPreferences.acceptConversionTerms() }, enabled = confirmed, modifier = Modifier.fillMaxWidth()) {
          Text("Continue")
        }
        return@Column
      }

      val working = state.isWorking
      if (working) {
        ConversionProgress(state)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedButton(onClick = { converter.cancel(document.id) }, modifier = Modifier.weight(1f).height(48.dp)) {
            Text("Stop all", color = RavenTheme.colors.title)
          }
          Button(onClick = {
            onDismiss()
            graph.ebookNavigator.goTo(Destination.Conversions)
          }, modifier = Modifier.weight(1f).height(48.dp)) { Text("View") }
        }
        return@Column
      }

      val chosenModelId = savedVoices.firstOrNull { it.key == voiceKey }?.modelId ?: VoiceCatalog.PHONON
      val modelState = graph.modelInstaller.states.collectAsState().value[chosenModelId]
      val voicesReady = chosenModelId == VoiceCatalog.SYSTEM || modelState == ModelState.Installed

      // The choices scroll; the button below them stays on screen whatever happens above.
      Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Voice", Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
          TextButton(onClick = { graph.ebookNavigator.goTo(Destination.Voices) }) { Text("Manage voices") }
        }
        if (savedVoices.isEmpty()) {
          Text("Pick a voice to read this book. You can listen to each one first.", fontSize = 14.sp, color = RavenTheme.colors.caption)
          OutlinedButton(onClick = { graph.ebookNavigator.goTo(Destination.Voices) }, modifier = Modifier.fillMaxWidth()) {
            Text("Choose a voice", color = RavenTheme.colors.title)
          }
        }
        savedVoices.forEach { voice ->
          Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = voice.key == voiceKey, role = Role.RadioButton) { voiceKey = voice.key },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(selected = voice.key == voiceKey, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Text(voice.name, fontSize = 14.sp, color = RavenTheme.colors.title)
              Text(voice.detail.substringAfter(" · ", voice.detail), fontSize = 12.sp, color = RavenTheme.colors.caption)
            }
            if (loading == voice.key) {
              androidx.compose.foundation.layout.Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = RavenTheme.colors.primary)
              }
            } else {
              IconAction(
                if (playing == voice.key) UiR.drawable.ic_mage_stop_circle else UiR.drawable.ic_mage_play_circle,
                "Play sample",
                tint = RavenTheme.colors.primary,
              ) {
                if (playing == voice.key) previewer.stop() else previewer.speak(voice)
              }
            }
          }
        }
        playing?.takeIf { it.startsWith("!") }?.let { Text(it.drop(1), fontSize = 13.sp, color = RavenTheme.colors.errorBase) }

        val withoutAudio = chapters.indices.filter { it !in converted }.toSet()
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Chapters", Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
          if (converted.isNotEmpty() && withoutAudio.isNotEmpty()) {
            TextButton(onClick = { selected = withoutAudio }) { Text("Without audio") }
          }
          TextButton(onClick = {
            selected = if (selected.size == chapters.size) emptySet() else chapters.indices.toSet()
          }) { Text(if (selected.size == chapters.size && chapters.isNotEmpty()) "Clear" else "Select all") }
        }
        chapters.forEachIndexed { index, title ->
          Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = index in selected, role = Role.Checkbox) { checked ->
              selected = if (checked) selected + index else selected - index
            },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(checked = index in selected, onCheckedChange = null)
            Spacer(Modifier.width(12.dp))
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            if (index in converted) {
              MageIcon(UiR.drawable.ic_mage_heaphone, "Has audio", size = 18.dp, tint = RavenTheme.colors.primary)
            }
          }
        }
      }

      // Footer: always visible.
      (state as? ConversionState.Failed)?.let { Text(it.message, color = RavenTheme.colors.errorBase, fontSize = 13.sp) }
      if (state is ConversionState.Done) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          MageIcon(UiR.drawable.ic_mage_check_circle, null, size = 18.dp, tint = RavenTheme.colors.successBase)
          Spacer(Modifier.width(8.dp))
          Text("Audio ready", Modifier.weight(1f), fontSize = 14.sp, color = RavenTheme.colors.title)
          TextButton(onClick = {
            onDismiss()
            graph.ebookNavigator.goTo(Destination.BookDetails(BookId((state as ConversionState.Done).audiobookFolderUri)))
          }) { Text("Open audiobook") }
        }
      }
      val voice = savedVoices.firstOrNull { it.key == voiceKey }
      val again = selected.count { it in converted }
      if (again > 0 && voicesReady) {
        Text(
          if (again == 1) "1 chosen chapter already has audio. It will be made again." else "$again chosen chapters already have audio. They will be made again.",
          fontSize = 12.sp,
          color = RavenTheme.colors.caption,
        )
      }
      when {
        voice != null && voice.modelId != VoiceCatalog.SYSTEM && !voicesReady && VoiceCatalog.model(voice.modelId) != null -> {
          // The chosen voice's model downloads right here, without a trip to the Voices screen.
          val model = VoiceCatalog.model(voice.modelId)!!
          val what = if (model.id == VoiceCatalog.PHONON) "voices" else voice.name
          when (modelState) {
            is ModelState.Downloading -> {
              Text("Downloading $what · ${((modelState.doneBytes * 100) / modelState.totalBytes.coerceAtLeast(1))}%", fontSize = 13.sp, color = RavenTheme.colors.caption)
              LinearProgressIndicator(progress = { modelState.doneBytes.toFloat() / modelState.totalBytes.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
            }
            ModelState.Verifying -> {
              Text("Checking the download", fontSize = 13.sp, color = RavenTheme.colors.caption)
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            else -> Button(onClick = { graph.modelInstaller.install(model) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Text("Download $what · ${formatBytes(model.installedSizeBytes)}")
            }
          }
        }
        else -> {
          Button(
            onClick = {
              previewer.stop()
              if (voice != null) converter.convert(document, selected.sorted(), voice)
              if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
              ) {
                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
              } else {
                askBatteryExemption()
              }
            },
            enabled = voice != null && graph.modelInstaller.isInstalled(voice.modelId) && selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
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
  }
}

/** "About 12 min left", rounded so the number does not jump every second. */
internal fun timeLeftText(seconds: Long): String =
  if (seconds < 60) "Less than a minute left" else durationText(seconds).replaceFirstChar { it.uppercase() } + " left"

/** "about 12 min", "about 1 h 15 min", or "less than a minute". */
internal fun durationText(seconds: Long): String = when {
  seconds < 60 -> "less than a minute"
  seconds < 3_600 -> "about ${(seconds + 30) / 60} min"
  else -> {
    val hours = seconds / 3_600
    val minutes = (seconds % 3_600) / 60
    if (minutes == 0L) "about $hours h" else "about $hours h $minutes min"
  }
}

private val ChapterSelectionSaver = androidx.compose.runtime.saveable.Saver<Set<Int>, IntArray>(
  save = { it.toIntArray() },
  restore = { it.toSet() },
)
