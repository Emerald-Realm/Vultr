package voice.features.ebook

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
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
  val scope = rememberCoroutineScope()
  var manifest by remember { mutableStateOf<DocumentManifest?>(null) }
  var failed by remember { mutableStateOf(false) }
  var chapterIndex by remember { mutableIntStateOf(-1) }
  var fraction by remember { mutableFloatStateOf(0f) }
  var startFraction by remember { mutableFloatStateOf(0f) }
  var controls by remember { mutableStateOf(true) }
  var showToc by remember { mutableStateOf(false) }
  var showSettings by remember { mutableStateOf(false) }
  val (settingsState, updateSettings) = rememberReadingSettings(document.id)
  val dark = RavenTheme.colors.isDark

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

  fun openChapter(
    index: Int,
    at: Float,
  ) {
    val count = manifest?.chapters?.size ?: return
    if (index !in 0 until count) return
    chapterIndex = index
    startFraction = at
    fraction = at
    save()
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
      onNext = { latestOpen(chapterIndex + 1, 0f) },
      onPrevious = { latestOpen(chapterIndex - 1, 1f) },
      onToggle = { controls = !controls },
    )
  }

  val chapters = manifest?.chapters
  val settings = settingsState?.effective
  Box(Modifier.fillMaxSize()) {
    when {
      failed -> Text("Raven could not open this book. The file may have moved.", Modifier.align(Alignment.Center).padding(32.dp))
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
              addJavascriptInterface(bridge, "Raven")
            }
          },
          update = { webView ->
            val key = "${file.path}|$settings|$dark|$startFraction"
            if (webView.tag != key) {
              webView.tag = key
              val html = ReaderHtml.wrap(file.readText(), settings, dark, startFraction)
              webView.loadDataWithBaseURL("file://${file.parent}/", html, "text/html", "utf-8", null)
            }
          },
        )
      }
    }
    if (controls && chapters != null && chapterIndex >= 0) {
      Surface(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = RavenTheme.colors.bgMain.copy(alpha = 0.96f)) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          TextButton(onClick = { graph.ebookNavigator.goBack() }) { Text("‹ Back") }
          Text(chapters[chapterIndex].title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
          TextButton(onClick = { showToc = true }) { Text("Contents") }
          TextButton(onClick = { showSettings = true }) { Text("Aa") }
        }
      }
      Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter), color = RavenTheme.colors.bgMain.copy(alpha = 0.96f)) {
        Row(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          TextButton(onClick = { openChapter(chapterIndex - 1, 0f) }, enabled = chapterIndex > 0) { Text("‹ Previous") }
          Text(
            "Chapter ${chapterIndex + 1} of ${chapters.size} · ${(fraction * 100).toInt()}%",
            Modifier.weight(1f),
            fontSize = 12.sp,
            color = RavenTheme.colors.caption,
          )
          TextButton(onClick = { openChapter(chapterIndex + 1, 0f) }, enabled = chapterIndex < chapters.lastIndex) { Text("Next ›") }
        }
      }
    }
  }

  if (showToc && chapters != null) {
    ModalBottomSheet(onDismissRequest = { showToc = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
      Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Text("Contents", style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
          itemsIndexed(chapters) { index, chapter ->
            TextButton(onClick = {
              showToc = false
              openChapter(index, 0f)
            }) {
              Text(
                chapter.title,
                Modifier.fillMaxWidth(),
                color = if (index == chapterIndex) RavenTheme.colors.primary else RavenTheme.colors.title,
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
