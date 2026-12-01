package voice.features.ebook

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import voice.core.ui.R as UiR
import voice.core.data.ChapterId
import voice.core.data.BookId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import java.io.File

@Composable
fun EbookReaderScreen(documentId: String) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val document by remember(documentId) { graph.ebookRepository.document(documentId) }.collectAsState(initial = null)
  val current = document ?: return
  if (current.format == DocumentFormat.PDF.name) {
    PdfReaderScreen(current)
  } else {
    ReflowableReader(current)
  }
}

/** Global defaults, the book's own override, and whether the override is active. */
internal data class SettingsState(
  val effective: ReadingSettings,
  val bookOnly: Boolean,
)

@Composable
internal fun rememberReadingSettings(documentId: String): Pair<SettingsState?, (ReadingSettings, Boolean) -> Unit> {
  val repository = remember { rootGraphAs<EbookGraph>().ebookRepository }
  val scope = rememberCoroutineScope()
  var state by remember { mutableStateOf<SettingsState?>(null) }
  LaunchedEffect(documentId) {
    val book = repository.bookSettings(documentId)
    state = SettingsState(book ?: repository.globalSettings(), bookOnly = book != null)
  }
  return state to { settings, bookOnly ->
    state = SettingsState(settings, bookOnly)
    scope.launch {
      if (bookOnly) {
        repository.saveBookSettings(documentId, settings)
      } else {
        repository.saveBookSettings(documentId, null)
        repository.saveGlobalSettings(settings)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ReflowableReader(document: SourceDocument) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val converter = graph.audiobookConverter
  val scope = rememberCoroutineScope()
  var manifest by remember { mutableStateOf<DocumentManifest?>(null) }
  var failed by remember { mutableStateOf(false) }
  var chapterIndex by remember { mutableIntStateOf(-1) }
  var fraction by remember { mutableFloatStateOf(0f) }
  var startFraction by remember { mutableFloatStateOf(0f) }
  var controls by remember { mutableStateOf(true) }
  var showToc by remember { mutableStateOf(false) }
  var showSettings by remember { mutableStateOf(false) }
  var convertChapter by rememberSaveable { mutableStateOf<Int?>(null) }
  var listenSheet by remember { mutableStateOf(false) }
  var readAlong by remember { mutableStateOf(false) }
  var webView by remember { mutableStateOf<WebView?>(null) }
  var highlighted by remember { mutableStateOf<String?>(null) }
  val (settingsState, updateSettings) = rememberReadingSettings(document.id)
  val dark = RavenTheme.colors.isDark
  val conversionState by remember(document.id) { converter.state(document.id) }.collectAsState()
  val audioBookId = remember(document.id, conversionState.milestone) { converter.audiobookFolderUri(document)?.let { BookId(it) } }
  val live by remember(audioBookId) { graph.ebookPlayer.livePlaybackStateFlow(audioBookId) }.collectAsState(initial = null)

  LaunchedEffect(document.id) {
    manifest = runCatching { repository.manifest(document) }.getOrNull()
    failed = manifest == null
    val saved = repository.readingProgress(document.id)
    chapterIndex = (saved?.chapterIndex ?: 0).coerceIn(0, (manifest?.chapters?.size ?: 1) - 1)
    startFraction = saved?.chapterFraction ?: 0f
    fraction = startFraction
  }

  fun save() {
    val count = manifest?.chapters?.size ?: return
    if (chapterIndex < 0) return
    scope.launch {
      repository.saveProgress(
        ReadingProgress(
          documentId = document.id,
          chapterIndex = chapterIndex,
          chapterFraction = fraction,
          pdfPage = 0,
          pdfMode = "",
          progress = ((chapterIndex + fraction) / count).coerceIn(0f, 1f),
          lastOpenedAt = System.currentTimeMillis(),
        ),
      )
    }
  }

  /**
   * Opens a chapter. When the listener opens one themselves while audio plays, the reader stops
   * following the audio, so it does not pull them back; the audio keeps playing. Coming back to
   * the chapter being read starts following again.
   */
  fun openChapter(
    index: Int,
    at: Float,
    byListener: Boolean = true,
  ) {
    val count = manifest?.chapters?.size ?: return
    if (index !in 0 until count) return
    if (byListener && index != chapterIndex) readAlong = false
    chapterIndex = index
    startFraction = at
    fraction = at
    highlighted = null
    save()
  }

  fun playChapterAudio() {
    val audio = converter.chapterAudio(document, chapterIndex)
    val bookId = audioBookId
    if (audio == null || bookId == null) {
      convertChapter = chapterIndex
      return
    }
    scope.launch {
      graph.ebookCurrentBook.updateData { bookId }
      val segment = converter.segments(document, chapterIndex)
      val startMs = segment.getOrNull((segment.size * fraction).toInt().coerceAtMost(segment.lastIndex))?.startMs ?: 0L
      graph.ebookPlayer.setPosition(startMs, ChapterId(android.net.Uri.fromFile(audio).toString()))
      graph.ebookPlayer.play()
      readAlong = true
    }
  }

  // Read-along: follow the audio, mark the spoken passage, and turn the chapter with it.
  val segments = remember(chapterIndex, conversionState.milestone) { if (chapterIndex >= 0) converter.segments(document, chapterIndex) else emptyList() }
  LaunchedEffect(readAlong, live, chapterIndex) {
    val state = live ?: return@LaunchedEffect
    val playingIndex = android.net.Uri.decode(state.chapterId.value.substringAfterLast('/')).take(3).toIntOrNull()?.minus(1)
    if (!readAlong) {
      // Back on the chapter being read while it plays: follow it again.
      if (state.isPlaying && playingIndex == chapterIndex) readAlong = true
      return@LaunchedEffect
    }
    if (playingIndex != null && playingIndex != chapterIndex) {
      openChapter(playingIndex, 0f, byListener = false)
      return@LaunchedEffect
    }
    val text = segments.lastOrNull { it.startMs <= state.positionMs }?.text?.trim() ?: return@LaunchedEffect
    if (text != highlighted) {
      highlighted = text
      // The page may still be loading; then nothing is marked and the next tick tries again.
      webView?.evaluateJavascript("!!(window.ravenHighlight && ravenHighlight(${org.json.JSONObject.quote(text)}))") { marked ->
        if (marked != "true" && highlighted == text) highlighted = null
      }
    }
  }

  DisposableEffect(Unit) { onDispose { save() } }

  val latestOpen by rememberUpdatedState(::openChapter)
  val latestSave by rememberUpdatedState(::save)
  val bridge = remember {
    ReaderBridge(
      onPosition = { value ->
        fraction = value
        latestSave()
      },
      onNext = { latestOpen(chapterIndex + 1, 0f, true) },
      onPrevious = { latestOpen(chapterIndex - 1, 1f, true) },
      onToggle = { controls = !controls },
    )
  }

  val chapters = manifest?.chapters
  val settings = settingsState?.effective
  Box(Modifier.fillMaxSize().background(RavenTheme.colors.bgMain)) {
    when {
      failed -> Text("Raven could not open this book.", Modifier.align(Alignment.Center).padding(32.dp))
      chapters == null || settings == null || chapterIndex < 0 -> Unit
      else -> {
        val chapter = chapters[chapterIndex]
        val file = File(repository.workDir(document.id), chapter.file)
        AndroidView(
          modifier = Modifier.fillMaxSize(),
          factory = { context ->
            WebView(context).apply {
              this.settings.javaScriptEnabled = true
              this.settings.allowFileAccess = true
              this.settings.blockNetworkLoads = true
              // Paint the reader's own background before the page loads, instead of white.
              setBackgroundColor(android.graphics.Color.TRANSPARENT)
              addJavascriptInterface(bridge, "Raven")
              webView = this
            }
          },
          update = { view ->
            val key = "${file.path}|$settings|$dark|$startFraction"
            if (view.tag != key) {
              view.tag = key
              val html = ReaderHtml.wrap(file.readText(), settings, dark, startFraction)
              view.loadDataWithBaseURL("file://${file.parent}/", html, "text/html", "utf-8", null)
            }
          },
        )
      }
    }
    if (controls && chapters != null && chapterIndex >= 0) {
      Surface(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = RavenTheme.colors.bgMain) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          IconAction(UiR.drawable.ic_mage_arrow_left, "Back") { graph.ebookNavigator.goBack() }
          Text(
            chapters[chapterIndex].title,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 15.sp,
            color = RavenTheme.colors.title,
          )
          IconAction(UiR.drawable.ic_mage_playlist, "Table of contents") { showToc = true }
          IconAction(
            if (readAlong && live?.isPlaying == true) UiR.drawable.ic_mage_pause else UiR.drawable.ic_mage_heaphone,
            if (readAlong) "Pause read-along" else "Listen",
          ) {
            when {
              readAlong && live?.isPlaying == true -> graph.ebookPlayer.pause()
              converter.chapterAudio(document, chapterIndex) != null -> listenSheet = true
              else -> convertChapter = chapterIndex
            }
          }
          IconAction(UiR.drawable.ic_mage_settings, "Reading settings") { showSettings = true }
        }
      }
      Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter), color = RavenTheme.colors.bgMain) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          TextButton(onClick = { openChapter(chapterIndex - 1, 0f) }, enabled = chapterIndex > 0) {
            Text("Previous", color = if (chapterIndex > 0) RavenTheme.colors.title else RavenTheme.colors.caption)
          }
          Text(
            "${chapterIndex + 1} of ${chapters.size} · ${(fraction * 100).toInt()}%",
            Modifier.weight(1f),
            fontSize = 12.sp,
            color = RavenTheme.colors.caption,
            textAlign = TextAlign.Center,
          )
          TextButton(onClick = { openChapter(chapterIndex + 1, 0f) }, enabled = chapterIndex < chapters.lastIndex) {
            Text("Next", color = if (chapterIndex < chapters.lastIndex) RavenTheme.colors.title else RavenTheme.colors.caption)
          }
        }
      }
    }
  }

  if (listenSheet) {
    val voice = remember(chapterIndex, conversionState.milestone) { converter.chapterVoices(document.id)[chapterIndex] }
    ModalBottomSheet(
      onDismissRequest = { listenSheet = false },
      containerColor = RavenTheme.colors.bgMain,
      contentColor = RavenTheme.colors.title,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
        Text("Listen", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleLarge)
        voice?.let {
          Text("Read by ${it.voiceName} · ${it.voiceDetail}", Modifier.padding(horizontal = 12.dp, vertical = 4.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
        }
        ListenAction(UiR.drawable.ic_mage_play_circle, "Play with read-along") {
          listenSheet = false
          playChapterAudio()
        }
        ListenAction(UiR.drawable.ic_mage_refresh, "Make again with another voice") {
          listenSheet = false
          convertChapter = chapterIndex
        }
      }
    }
  }

  convertChapter?.let { index ->
    ConvertToAudiobookSheet(document, onDismiss = { convertChapter = null }, initialChapter = index)
  }

  if (showToc && chapters != null) {
    val converted = remember(conversionState.milestone) { converter.convertedChapters(document) }
    ModalBottomSheet(
      onDismissRequest = { showToc = false },
      containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Text("Table of contents", style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
          itemsIndexed(chapters) { index, chapter ->
            Row(
              Modifier
                .fillMaxWidth()
                .clickable {
                  showToc = false
                  openChapter(index, 0f)
                }
                .padding(vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                chapter.title,
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (index == chapterIndex) RavenTheme.colors.primary else RavenTheme.colors.title,
              )
              ChapterAudioSlot(
                hasAudio = index in converted,
                onPlay = {
                  showToc = false
                  scope.launch { playChapterAudio(graph, document, index) }
                },
                onMake = {
                  showToc = false
                  convertChapter = index
                },
              )
            }
          }
        }
      }
    }
  }

  if (showSettings && settingsState != null) {
    ReaderSettingsSheet(
      state = settingsState,
      reflowable = true,
      onChange = { newSettings, bookOnly ->
        startFraction = fraction
        updateSettings(newSettings, bookOnly)
      },
      onDismiss = { showSettings = false },
    )
  }
}

internal class ReaderBridge(
  private val onPosition: (Float) -> Unit,
  private val onNext: () -> Unit,
  private val onPrevious: () -> Unit,
  private val onToggle: () -> Unit,
) {
  private val main = Handler(Looper.getMainLooper())

  @JavascriptInterface
  fun onPosition(value: Float) {
    main.post { onPosition(value.coerceIn(0f, 1f)) }
  }

  @JavascriptInterface
  fun nextChapter() {
    main.post(onNext)
  }

  @JavascriptInterface
  fun previousChapter() {
    main.post(onPrevious)
  }

  @JavascriptInterface
  fun toggleControls() {
    main.post(onToggle)
  }
}

@Composable
private fun ListenAction(
  icon: Int,
  label: String,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    MageIcon(icon, null, size = 22.dp)
    androidx.compose.foundation.layout.Spacer(Modifier.padding(horizontal = 8.dp))
    Text(label, fontSize = 15.sp, color = RavenTheme.colors.title)
  }
}
