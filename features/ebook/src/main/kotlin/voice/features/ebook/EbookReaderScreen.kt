package voice.features.ebook

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import voice.core.ui.RavenSheet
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.flowOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import voice.core.common.rootGraphAs
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenSnackbarHost
import voice.core.ui.RavenTheme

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
@Composable
private fun ReflowableReader(document: SourceDocument) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val converter = graph.audiobookConverter
  val player = graph.ebookPlayer
  val scope = rememberCoroutineScope()
  var manifest by remember { mutableStateOf<DocumentManifest?>(null) }
  var book by remember { mutableStateOf<OpenBook?>(null) }
  var failed by remember { mutableStateOf(false) }
  var opened by remember { mutableStateOf(false) }
  var showLocation by remember { mutableStateOf(false) }
  var chapterIndex by remember { mutableIntStateOf(-1) }
  var fraction by remember { mutableFloatStateOf(0f) }
  // True at the end of the chapter, where the line at the top is still short of the last one.
  var atEnd by remember { mutableStateOf(false) }
  // Counts requests to show a place, so the same place can be asked for twice.
  var pageRequest by remember { mutableIntStateOf(0) }
  var controls by remember { mutableStateOf(true) }
  var recordedOpen by remember { mutableStateOf(false) }
  var showToc by remember { mutableStateOf(false) }
  var showSettings by remember { mutableStateOf(false) }
  var convertChapter by rememberSaveable { mutableStateOf<Int?>(null) }
  // True while the page follows the audio: the spoken sentence is marked and chapters turn with it.
  var readAlong by remember { mutableStateOf(false) }
  // The chapter the audio is being moved to; until the player reports it, the old chapter is ignored.
  var switchingTo by remember { mutableStateOf<Int?>(null) }
  var syncedOnOpen by remember { mutableStateOf(false) }
  var pager by remember { mutableStateOf<ChapterPager?>(null) }
  var highlighted by remember { mutableStateOf<String?>(null) }
  val snackbar = remember { SnackbarHostState() }
  val accessibility = LocalAccessibilityManager.current
  val (settingsState, updateSettings) = rememberReadingSettings(document.id)
  val dark = RavenTheme.colors.isDark
  val conversionState by remember(document.id) { converter.state(document.id) }.collectAsState()
  val audioBookId = remember(document.id, conversionState.milestone) { converter.audiobookFolderUri(document)?.let { BookId(it) } }
  // Without audio for this book, the player's state belongs to some other audiobook.
  val live by remember(audioBookId) { audioBookId?.let { player.livePlaybackStateFlow(it) } ?: flowOf(null) }.collectAsState(initial = null)
  val playingIndex = live?.let { spokenChapterIndex(it.chapterId) }
  val converted = remember(conversionState.milestone, audioBookId) { converter.convertedChapters(document) }

  LaunchedEffect(document.id) {
    Timing.mark("reader.open")
    book = runCatching { repository.openBook(document) }.getOrNull()
    manifest = runCatching { repository.manifest(document) }.getOrNull()
    failed = manifest == null || book == null
    Timing.mark("reader.book")
    val saved = repository.readingProgress(document.id)
    chapterIndex = (saved?.chapterIndex ?: 0).coerceIn(0, ((manifest?.chapters?.size ?: 1) - 1).coerceAtLeast(0))
    fraction = saved?.chapterFraction ?: 0f
    atEnd = fraction >= 1f
  }

  suspend fun render(
    index: Int,
    at: Float,
    look: ReaderLook,
  ): ReaderPage? = withContext(Dispatchers.Default) {
    val open = book ?: return@withContext null
    val chapters = manifest?.chapters ?: return@withContext null
    val path = chapters[index].file
    val text = runCatching { open.chapterHtml(path) }.getOrNull() ?: return@withContext null
    ReaderPage(BookPageClient.baseUrl(path), ReaderHtml.wrap(text, look.settings, look.dark, at, chapters.getOrNull(index + 1)?.title))
  }

  fun save() {
    val count = manifest?.chapters?.size ?: return
    if (chapterIndex < 0) return
    repository.saveProgressNow(
      ReadingProgress(
        documentId = document.id,
        chapterIndex = chapterIndex,
        chapterFraction = fraction,
        pdfPage = 0,
        pdfMode = "",
        progress = ((chapterIndex + if (atEnd) 1f else fraction) / count).coerceIn(0f, 1f),
        lastOpenedAt = System.currentTimeMillis(),
      ),
    )
  }

  fun record(
    action: ReadingAction,
    target: String? = null,
  ) {
    if (chapterIndex < 0) return
    graph.readingHistory.add(
      document.id,
      ReadingPlace(System.currentTimeMillis(), action, chapterIndex, if (atEnd) 1f else fraction, target),
    )
  }

  LaunchedEffect(chapterIndex >= 0, manifest) {
    if (chapterIndex >= 0 && manifest != null && !recordedOpen) {
      recordedOpen = true
      record(ReadingAction.Opened)
    }
  }

  /** Plays [index] from [atMs] and follows it. False when that chapter has no audio yet. */
  fun startAudio(
    index: Int,
    atMs: Long,
  ): Boolean {
    val audio = converter.chapterAudio(document, index) ?: return false
    val bookId = audioBookId ?: return false
    switchingTo = index
    readAlong = true
    highlighted = null
    scope.launch {
      graph.ebookCurrentBook.updateData { bookId }
      player.setPosition(atMs, ChapterId(android.net.Uri.fromFile(audio).toString()))
      player.play()
    }
    return true
  }

  /** Starts the chapter's audio at the sentence nearest to where the reader is. */
  fun listenFromHere(index: Int, at: Float) {
    val sentences = ReadAlong.sentences(converter.segments(document, index))
    val startMs = if (at <= 0.02f) 0L else sentences.getOrNull((sentences.size * at).toInt().coerceAtMost(sentences.lastIndex))?.startMs ?: 0L
    if (startAudio(index, startMs)) record(ReadingAction.Listened) else convertChapter = index
  }

  /**
   * Opens a chapter. When the listener turns to another chapter during read-along, the audio
   * moves there too, unless they turned that off. A chapter without audio pauses it.
   */
  fun openChapter(
    index: Int,
    at: Float,
    byListener: Boolean = true,
    onScreen: Boolean = false,
  ) {
    val count = manifest?.chapters?.size ?: return
    if (index !in 0 until count) return
    if (byListener && index != chapterIndex) {
      val following = readAlong && live?.isPlaying == true
      when {
        !following -> readAlong = false
        settingsState?.effective?.audioFollowsPages == false -> readAlong = false
        !startAudio(index, 0L) -> {
          player.pause()
          readAlong = false
          scope.launch { snackbar.showSnackbar("This chapter has no audio yet. Audio paused.") }
        }
      }
    }
    val turned = index != chapterIndex
    chapterIndex = index
    fraction = at
    atEnd = at >= 1f
    if (!onScreen) pageRequest++
    highlighted = null
    save()
    if (turned && at == 0f) record(ReadingAction.NewChapter)
  }

  /** Goes far away in the book. The place left goes to the history, and a tap on "Go back" returns to it. */
  fun jump(
    index: Int,
    at: Float,
  ) {
    val titles = manifest?.chapters ?: return
    val from = chapterIndex
    val fromFraction = fraction
    if (index !in titles.indices) return
    record(ReadingAction.Jumped, titles[index].title)
    openChapter(index, at)
    scope.launch {
      snackbar.currentSnackbarData?.dismiss()
      val time = accessibility?.calculateRecommendedTimeoutMillis(GO_BACK_MS, containsText = true, containsControls = true) ?: GO_BACK_MS
      val result = withTimeoutOrNull(time) {
        snackbar.showSnackbar("You were in ${titles[from].title}", actionLabel = "Go back", duration = SnackbarDuration.Indefinite)
      }
      if (result == SnackbarResult.ActionPerformed) openChapter(from, fromFraction)
    }
  }

  val segments = remember(chapterIndex, conversionState.milestone) { if (chapterIndex >= 0) converter.segments(document, chapterIndex) else emptyList() }
  val sentences = remember(segments) { ReadAlong.sentences(segments) }
  val settings = settingsState?.effective

  LaunchedEffect(switchingTo) {
    if (switchingTo != null) {
      delay(4000)
      switchingTo = null
    }
  }

  // Opening a book whose audio is playing joins it at the spoken chapter.
  LaunchedEffect(live != null, manifest, chapterIndex >= 0) {
    val state = live ?: return@LaunchedEffect
    if (syncedOnOpen || manifest == null || chapterIndex < 0) return@LaunchedEffect
    syncedOnOpen = true
    if (state.isPlaying && playingIndex != null) readAlong = true
  }

  // Read-along: follow the audio, mark the spoken sentence, and turn the chapter with it.
  LaunchedEffect(readAlong, live, chapterIndex, settings?.highlight) {
    val state = live ?: return@LaunchedEffect
    switchingTo?.let { target ->
      if (playingIndex == target) switchingTo = null else return@LaunchedEffect
    }
    if (!readAlong) {
      if (state.isPlaying && playingIndex == chapterIndex) readAlong = true
      return@LaunchedEffect
    }
    if (playingIndex != null && playingIndex != chapterIndex) {
      openChapter(playingIndex, 0f, byListener = false)
      return@LaunchedEffect
    }
    val spoken = if (settings?.highlight == ReadAlongHighlight.Passage) {
      segments.lastOrNull { it.startMs <= state.positionMs }?.text
    } else {
      sentences.getOrNull(ReadAlong.indexAt(sentences, state.positionMs))?.text
    }
    val text = spoken?.trim() ?: return@LaunchedEffect
    if (text != highlighted) {
      highlighted = text
      // The page may still be loading; then nothing is marked and the next tick tries again.
      pager?.evaluate(chapterIndex, "!!(window.ravenHighlight && ravenHighlight(${org.json.JSONObject.quote(text)}))") { marked ->
        if (marked != "true" && highlighted == text) highlighted = null
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      save()
      record(ReadingAction.Stopped)
    }
  }

  val latestOpen by rememberUpdatedState(::openChapter)
  val latestPosition by rememberUpdatedState { value: Float, end: Boolean ->
    fraction = value
    atEnd = end
    save()
  }
  val latestReadFromHere by rememberUpdatedState { text: String ->
    val index = chapterIndex
    val startMs = if (index in converted) ReadAlong.startOf(sentences, text) else null
    startMs?.let { { if (!startAudio(index, it)) convertChapter = index } }
  }
  val latestRender by rememberUpdatedState(::render)
  val listener = remember {
    object : ChapterPagerListener {
      override fun onPosition(
        fraction: Float,
        atEnd: Boolean,
      ) = latestPosition(fraction, atEnd)

      override fun onTurned(
        chapter: Int,
        at: Float,
      ) = latestOpen(chapter, at, true, true)

      override fun onNext() = latestOpen(chapterIndex + 1, 0f, true, false)

      override fun onPrevious() = latestOpen(chapterIndex - 1, 1f, true, false)

      override fun onToggle() {
        controls = !controls
      }

      override fun onReadFromHere(text: String) = latestReadFromHere(text)

      override fun onShown() {
        highlighted = null
        opened = true
      }

      override fun onFailed() {
        failed = true
      }
    }
  }

  val chapters = manifest?.chapters
  val chapterHasAudio = chapterIndex in converted
  val barMode = when {
    chapters == null || chapterIndex < 0 -> null
    playingIndex == chapterIndex || switchingTo == chapterIndex -> BarMode.Following
    live?.isPlaying == true && playingIndex != null -> BarMode.Elsewhere
    chapterHasAudio -> BarMode.Ready
    else -> null
  }
  Box(Modifier.fillMaxSize().background(RavenTheme.colors.bgMain).then(rememberReadingTimeModifier(document.id))) {
    when {
      failed -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          "Raven could not open this book. Its file was deleted, moved or changed, or Raven lost access to it.",
          textAlign = TextAlign.Center,
          color = RavenTheme.colors.title,
        )
        TextButton(onClick = { showLocation = true }) { Text("View location") }
      }
      chapters == null || settings == null || chapterIndex < 0 -> Unit
      else -> {
        val look = ReaderLook(settings.pageLook(), dark)
        AndroidView(
          // The player bar stays on screen, so the page ends above it.
          modifier = Modifier.fillMaxSize().padding(bottom = if (barMode != null) PLAYER_BAR_HEIGHT else 0.dp).clipToBounds(),
          factory = { context ->
            ChapterPager(
              context = context,
              scope = scope,
              client = BookPageClient(checkNotNull(book)),
              chapterCount = chapters.size,
              render = { index, at, chapterLook -> latestRender(index, at, chapterLook) },
              listener = listener,
            ).also { pager = it }
          },
          onRelease = {
            pager = null
            it.release()
          },
          update = {
            // A new font or theme keeps the place, so the place itself is not a reason to update.
            it.show(PagerPlace(chapterIndex, Snapshot.withoutReadObservation { fraction }, look, pageRequest))
          },
        )
      }
    }
    if (!opened && !failed) SlowOpening(Modifier.align(Alignment.Center))
    if (showLocation) EbookFileLocationDialog(document, onDismiss = { showLocation = false })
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
          IconAction(UiR.drawable.ic_mage_playlist, "Contents and history") { showToc = true }
          if (!chapterHasAudio) {
            IconAction(UiR.drawable.ic_mage_heaphone, "Make audio for this chapter") { convertChapter = chapterIndex }
          }
          IconAction(UiR.drawable.ic_mage_settings, "Reading settings") { showSettings = true }
        }
      }
    }
    Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
      RavenSnackbarHost(snackbar)
      if (controls && chapters != null && chapterIndex >= 0) {
        Surface(Modifier.fillMaxWidth(), color = RavenTheme.colors.bgMain) {
          Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { openChapter(chapterIndex - 1, 0f) }, enabled = chapterIndex > 0) {
              Text("Previous", color = if (chapterIndex > 0) RavenTheme.colors.title else RavenTheme.colors.caption)
            }
            Text(
              "${chapterIndex + 1} of ${chapters.size} · ${((if (atEnd) 1f else fraction) * 100).toInt()}%",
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
      if (barMode != null && chapters != null) {
        val state = live
        ReadAlongBar(
          mode = barMode,
          title = when (barMode) {
            BarMode.Elsewhere -> "Playing: ${playingIndex?.let { chapters.getOrNull(it)?.title } ?: "another chapter"}"
            BarMode.Ready -> "Listen to this chapter"
            BarMode.Following -> chapters[chapterIndex].title
          },
          positionMs = if (barMode == BarMode.Following) state?.positionMs ?: 0L else 0L,
          durationMs = segments.lastOrNull()?.endMs ?: 0L,
          isPlaying = state?.isPlaying == true,
          onPlayPause = {
            when {
              barMode == BarMode.Ready -> listenFromHere(chapterIndex, fraction)
              state?.isPlaying == true -> player.pause()
              else -> {
                readAlong = true
                player.play()
              }
            }
          },
          onRewind = { player.rewind() },
          onForward = { player.fastForward() },
          onGoToSpoken = {
            readAlong = true
            playingIndex?.let { openChapter(it, 0f, byListener = false) }
          },
          onRemake = { convertChapter = chapterIndex },
          onOpenPlayer = { audioBookId?.let { graph.ebookNavigator.goTo(voice.navigation.Destination.Playback(it)) } },
        )
      }
    }
  }

  convertChapter?.let { index ->
    ConvertToAudiobookSheet(document, onDismiss = { convertChapter = null }, initialChapter = index)
  }

  if (showToc && chapters != null) {
    ContentsSheet(
      documentId = document.id,
      chapters = remember(chapters) { chapters.map { it.title } },
      current = chapterIndex,
      converted = converted,
      onOpen = { index ->
        showToc = false
        if (index != chapterIndex) jump(index, 0f)
      },
      onPlay = { index ->
        // Read-along stays in the reader: open the chapter and play it here.
        showToc = false
        if (index != chapterIndex) record(ReadingAction.Jumped, chapters[index].title)
        openChapter(index, 0f, byListener = false)
        if (!startAudio(index, 0L)) convertChapter = index
      },
      onMake = { index ->
        showToc = false
        convertChapter = index
      },
      onReturn = { place ->
        showToc = false
        jump(place.chapter, place.fraction)
      },
      onDismiss = { showToc = false },
    )
  }

  if (showSettings && settingsState != null) {
    ReaderSettingsSheet(
      state = settingsState,
      reflowable = true,
      onChange = { newSettings, bookOnly ->
        updateSettings(newSettings, bookOnly)
      },
      onDismiss = { showSettings = false },
    )
  }
}

/** A book opens in a moment. Only a slow one, for example from cloud storage, shows that it is on its way. */
@Composable
private fun SlowOpening(modifier: Modifier) {
  var slow by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    delay(500)
    slow = true
  }
  if (slow) CircularProgressIndicator(modifier.size(28.dp), color = RavenTheme.colors.primary, strokeWidth = 3.dp)
}

private val PLAYER_BAR_HEIGHT = 84.dp
private const val GO_BACK_MS = 5_000L

/** The chapter number in an audio file name such as "004 Chapter 4.m4a", counted from 0. */
private fun spokenChapterIndex(id: ChapterId): Int? =
  android.net.Uri.decode(id.value.substringAfterLast('/')).take(3).toIntOrNull()?.minus(1)

private enum class BarMode {
  /** The audio is on the chapter on screen. */
  Following,

  /** The audio plays another chapter of this book. */
  Elsewhere,

  /** The chapter has audio and nothing of this book plays. */
  Ready,
}

/** The player that stays at the bottom of the reader while a chapter has audio. */
@Composable
private fun ReadAlongBar(
  mode: BarMode,
  title: String,
  positionMs: Long,
  durationMs: Long,
  isPlaying: Boolean,
  onPlayPause: () -> Unit,
  onRewind: () -> Unit,
  onForward: () -> Unit,
  onGoToSpoken: () -> Unit,
  onRemake: () -> Unit,
  onOpenPlayer: () -> Unit,
) {
  Surface(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = PLAYER_BAR_HEIGHT - 12.dp),
    shape = RoundedCornerShape(16.dp),
    color = RavenTheme.colors.bgSecondary,
    contentColor = RavenTheme.colors.title,
  ) {
    Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
      if (mode == BarMode.Following) {
        IconAction(UiR.drawable.ic_mage_previous, "Back a little", onClick = onRewind)
      }
      Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = RavenTheme.colors.title)
        when (mode) {
          BarMode.Following -> {
            val done = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(RavenTheme.colors.borderMild)) {
              Box(Modifier.fillMaxWidth(done).height(3.dp).background(RavenTheme.colors.primary))
            }
            Text("${clock(positionMs)} / ${clock(durationMs)}", fontSize = 11.sp, color = RavenTheme.colors.caption)
          }
          BarMode.Elsewhere -> TextButton(onClick = onGoToSpoken, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("Go to the spoken chapter", fontSize = 12.sp, color = RavenTheme.colors.primary)
          }
          BarMode.Ready -> Text("Starts where you are reading. Double-tap a sentence to start there.", fontSize = 11.sp, color = RavenTheme.colors.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
      if (mode == BarMode.Following) {
        IconAction(UiR.drawable.ic_mage_next, "Forward a little", onClick = onForward)
      }
      IconAction(
        if (isPlaying && mode != BarMode.Ready) UiR.drawable.ic_mage_pause else UiR.drawable.ic_mage_play,
        if (isPlaying && mode != BarMode.Ready) "Pause" else "Play",
        tint = RavenTheme.colors.primary,
        onClick = onPlayPause,
      )
      var menu by remember { mutableStateOf(false) }
      Box {
        IconAction(UiR.drawable.ic_mage_dots, "More") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
          DropdownMenuItem(
            text = { Text("Open the full player") },
            onClick = {
              menu = false
              onOpenPlayer()
            },
          )
          DropdownMenuItem(
            text = { Text("Make this chapter again") },
            onClick = {
              menu = false
              onRemake()
            },
          )
        }
      }
    }
  }
}

private fun clock(ms: Long): String {
  val seconds = ms / 1000
  return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
}

internal class ReaderBridge(
  private val onPosition: (Float, Boolean) -> Unit,
  private val onNext: () -> Unit,
  private val onPrevious: () -> Unit,
  private val onToggle: () -> Unit,
  private val onReadFromHere: (String) -> (() -> Unit)? = { null },
  private val onPage: (Int) -> Unit = {},
  private val onReady: () -> Unit = {},
) {
  private val main = Handler(Looper.getMainLooper())

  @JavascriptInterface
  fun onPosition(
    value: Float,
    atEnd: Boolean,
  ) {
    main.post { onPosition.invoke(value.coerceIn(0f, 1f), atEnd) }
  }

  /** A page of a PDF in text mode, counted from 0. */
  @JavascriptInterface
  fun onPage(index: Int) {
    main.post { onPage.invoke(index) }
  }

  /** The page is laid out and shows its place. */
  @JavascriptInterface
  fun onReady() {
    main.post { onReady.invoke() }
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

  /** Called on the page's thread; true when the chapter's audio will start at that text. */
  @JavascriptInterface
  fun readFromHere(text: String): Boolean {
    val action = onReadFromHere(text) ?: return false
    main.post(action)
    return true
  }
}
