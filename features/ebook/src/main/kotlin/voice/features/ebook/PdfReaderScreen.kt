package voice.features.ebook

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.collection.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import voice.core.common.rootGraphAs
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.core.ui.R as UiR

private const val MODE_ORIGINAL = "original"
private const val MODE_TEXT = "text"

/** One renderer per open PDF. PdfRenderer allows one open page at a time, so access is serialized. */
private class PdfDocumentHandle(
  private val descriptor: ParcelFileDescriptor,
) {
  private val renderer = PdfRenderer(descriptor)
  private val lock = Mutex()

  @Volatile
  private var closed = false
  private val cache = LruCache<Int, Bitmap>(12)
  val pageCount: Int get() = renderer.pageCount

  suspend fun render(
    index: Int,
    widthPx: Int,
  ): Bitmap = cache[index] ?: lock.withLock {
    withContext(Dispatchers.IO) {
      openPage(index).use { page ->
        val height = (widthPx * page.height / page.width.toFloat()).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888).also { bitmap ->
          bitmap.eraseColor(Color.WHITE)
          page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
          cache.put(index, bitmap)
        }
      }
    }
  }

  suspend fun aspect(index: Int): Float = lock.withLock {
    withContext(Dispatchers.IO) { openPage(index).use { it.width / it.height.toFloat() } }
  }

  /** Text extraction from PdfRenderer exists from Android 15. */
  suspend fun text(index: Int): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    return lock.withLock { withContext(Dispatchers.IO) { openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } } } }
  }

  /** Waits for the page being drawn, because closing the document during a render crashes the app. */
  @OptIn(DelicateCoroutinesApi::class)
  fun close() {
    GlobalScope.launch(Dispatchers.IO) {
      lock.withLock {
        closed = true
        renderer.close()
        descriptor.close()
      }
    }
  }

  private fun openPage(index: Int): PdfRenderer.Page {
    if (closed) throw CancellationException("The PDF is closed")
    return renderer.openPage(index)
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PdfReaderScreen(document: SourceDocument) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val scope = rememberCoroutineScope()
  val handle by produceState<PdfDocumentHandle?>(null, document.id) {
    value = withContext(Dispatchers.IO) { repository.openPdf(document)?.let { runCatching { PdfDocumentHandle(it) }.getOrNull() } }
  }
  // Keep the value: `handle` read inside onDispose is already the next document, which must stay open.
  val opened = handle
  DisposableEffect(opened) { onDispose { opened?.close() } }
  var mode by remember { mutableStateOf(MODE_ORIGINAL) }
  var page by remember { mutableStateOf<Int?>(null) }
  val listState = rememberLazyListState()
  var scale by remember { mutableFloatStateOf(1f) }
  val (settingsState, updateSettings) = rememberReadingSettings(document.id)
  var showSettings by remember { mutableStateOf(false) }
  // Counts jumps from the history, so the page view goes there.
  var jumps by remember { mutableIntStateOf(0) }
  var showHistory by remember { mutableStateOf(false) }
  val dark = RavenTheme.colors.isDark

  LaunchedEffect(document.id) {
    val saved = repository.readingProgress(document.id)
    mode = saved?.pdfMode?.takeIf { it == MODE_TEXT } ?: MODE_ORIGINAL
    page = saved?.pdfPage ?: 0
    graph.readingHistory.add(document.id, ReadingPlace(System.currentTimeMillis(), ReadingAction.Opened, saved?.pdfPage ?: 0))
  }

  val pageCount = handle?.pageCount ?: 0
  // The saved page is shown first; only then do page turns count.
  LaunchedEffect(handle, mode, page != null, jumps) {
    val start = page ?: return@LaunchedEffect
    if (pageCount == 0 || mode != MODE_ORIGINAL) return@LaunchedEffect
    listState.scrollToItem(start.coerceIn(0, pageCount - 1))
    snapshotFlow {
      val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
      if (last == pageCount - 1 && !listState.canScrollForward) last else listState.firstVisibleItemIndex
    }.collect { page = it }
  }
  LaunchedEffect(handle, mode, page) {
    val current = page ?: return@LaunchedEffect
    if (pageCount == 0) return@LaunchedEffect
    repository.saveProgressNow(
      ReadingProgress(document.id, 0, 0f, current, mode, ((current + 1f) / pageCount).coerceIn(0f, 1f), System.currentTimeMillis()),
    )
  }

  val leaving by rememberUpdatedState(page)
  DisposableEffect(document.id) {
    onDispose { leaving?.let { graph.readingHistory.add(document.id, ReadingPlace(System.currentTimeMillis(), ReadingAction.Stopped, it)) } }
  }

  Column(Modifier.fillMaxSize().background(RavenTheme.colors.bgMain).then(rememberReadingTimeModifier(document.id))) {
    Surface(color = RavenTheme.colors.bgMain) {
      Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(UiR.drawable.ic_mage_arrow_left, "Back") { graph.ebookNavigator.goBack() }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(selected = mode == MODE_ORIGINAL, onClick = { mode = MODE_ORIGINAL }, label = { Text("Original") })
          FilterChip(selected = mode == MODE_TEXT, onClick = { mode = MODE_TEXT }, label = { Text("Text") })
        }
        IconAction(UiR.drawable.ic_mage_clock, "History") { showHistory = true }
        if (mode == MODE_TEXT) IconAction(UiR.drawable.ic_mage_settings, "Reading settings") { showSettings = true }
      }
    }
    val current = handle
    when {
      current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
      mode == MODE_ORIGINAL -> {
        val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
        val transform = rememberTransformableState { _: androidx.compose.ui.geometry.Offset, zoom: Float, _: androidx.compose.ui.geometry.Offset, _: Float -> scale = (scale * zoom).coerceIn(1f, 4f) }
        LazyColumn(
          state = listState,
          modifier = Modifier
            .weight(1f)
            .transformable(transform)
            .graphicsLayer(scaleX = scale, scaleY = scale),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(pageCount) { index ->
            val aspect by produceState(0.707f, index) { value = current.aspect(index) }
            val bitmap by produceState<Bitmap?>(null, index) { value = current.render(index, widthPx) }
            Box(Modifier.fillMaxWidth().aspectRatio(aspect).background(androidx.compose.ui.graphics.Color.White)) {
              bitmap?.let { Image(it.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
          }
        }
      }
      else -> androidx.compose.runtime.key(jumps) { PdfTextMode(current, page ?: 0, settingsState?.effective, dark, Modifier.weight(1f)) { page = it } }
    }
    Text(
      "Page ${(page ?: 0) + 1} of $pageCount",
      Modifier.fillMaxWidth().padding(8.dp),
      fontSize = 12.sp,
      color = RavenTheme.colors.caption,
    )
  }

  if (showHistory) {
    PageHistorySheet(document.id, onReturn = { place ->
      showHistory = false
      page?.let {
        graph.readingHistory.add(document.id, ReadingPlace(System.currentTimeMillis(), ReadingAction.Jumped, it, target = "page ${place.chapter + 1}"))
      }
      page = place.chapter
      jumps++
    }, onDismiss = { showHistory = false })
  }

  if (showSettings && settingsState != null) {
    ReaderSettingsSheet(settingsState, reflowable = true, onChange = { settings, bookOnly ->
      scope.launch { updateSettings(settings, bookOnly) }
    }, onDismiss = { showSettings = false })
  }
}

/**
 * Extracted text with Raven's typography. Each page keeps a marker, so the reader stays aligned
 * with the original page numbers. The PDF itself is not replaced.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PdfTextMode(
  handle: PdfDocumentHandle,
  startPage: Int,
  settings: ReadingSettings?,
  dark: Boolean,
  modifier: Modifier,
  onPage: (Int) -> Unit,
) {
  val html by produceState<String?>(null, handle) {
    val pages = (0 until handle.pageCount).map { index -> handle.text(index) }
    value = if (pages.all { it == null }) {
      null
    } else {
      pages.mapIndexed { index, text ->
        val paragraphs = text.orEmpty().split(Regex("\n\\s*\n")).joinToString("") { "<p>${DocumentConverter.escape(it.replace('\n', ' ').trim())}</p>" }
        "<h4 id=\"page-${index + 1}\">Page ${index + 1}</h4>$paragraphs"
      }.joinToString("")
    }
  }
  val effective = settings ?: ReadingSettings()
  when (val body = html) {
    null -> Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
      Text(
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
          "Text mode for PDF files needs Android 15 or newer. Original mode still works."
        } else {
          "Reading the text of this PDF…"
        },
        color = RavenTheme.colors.caption,
      )
    }
    else -> AndroidView(
      modifier = modifier.fillMaxSize(),
      factory = { context ->
        WebView(context).apply {
          this.settings.javaScriptEnabled = true
          this.settings.blockNetworkLoads = true
          setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
      },
      update = { webView ->
        val key = "$effective|$dark"
        if (webView.tag != key) {
          webView.tag = key
          val page = DocumentConverter.htmlPage("PDF text", body)
          val wrapped = ReaderHtml.wrap(page, effective.copy(layout = ReaderLayout.Scroll), dark, 0f)
            .replace("</body>", "${ReaderHtml.pdfPageScript(startPage)}</body>")
          webView.addJavascriptInterface(ReaderBridge({ _, _ -> }, {}, {}, {}, onPage = onPage), "Raven")
          webView.loadDataWithBaseURL(null, wrapped, "text/html", "utf-8", null)
        }
      },
    )
  }
}
