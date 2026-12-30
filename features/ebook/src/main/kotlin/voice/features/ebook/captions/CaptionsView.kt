package voice.features.ebook.captions

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import voice.core.common.rootGraphAs
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.markForPosition
import voice.core.playback.LivePlaybackState
import voice.core.ui.BookArtwork
import voice.core.ui.RavenTheme
import voice.features.ebook.EbookGraph
import voice.features.ebook.voices.ModelState
import java.io.File
import voice.core.ui.R as UiR

/**
 * The narrator's words, line by line, while the audiobook plays. The words are written on the
 * phone while this view is on the screen, and only then. [onClose] goes back to the artwork.
 */
@Composable
fun CaptionsView(
  bookId: BookId,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val book = remember(bookId) { graph.ebookBookRepository.flow(bookId) }.collectAsState(null).value ?: return
  val states by graph.modelInstaller.states.collectAsState()
  val state = states[CaptionModel.id] ?: ModelState.NotInstalled

  if (state == ModelState.Installed) {
    Captions(graph, book, onClose, modifier)
  } else {
    Column(modifier) {
      CaptionsHeader(book, book.currentMark.name, playing = false, onClose)
      CaptionsSetup(
        state = state,
        onInstall = { graph.modelInstaller.install(CaptionModel) },
        onCancel = { graph.modelInstaller.cancel(CaptionModel.id) },
        modifier = Modifier.fillMaxWidth().weight(1f),
      )
    }
  }
}

/** Says which book this is. The whole row goes back to the artwork. */
@Composable
private fun CaptionsHeader(
  book: Book,
  chapterName: String?,
  playing: Boolean,
  onClose: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClickLabel = "Show the artwork", onClick = onClose)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    BookArtwork(Modifier.size(48.dp), corner = 6.dp, playing = playing) { artwork ->
      AsyncImage(
        model = book.content.cover?.let(::File),
        contentDescription = null,
        modifier = artwork.background(RavenTheme.colors.bgSecondary),
        contentScale = ContentScale.Crop,
        placeholder = painterResource(UiR.drawable.album_art),
        error = painterResource(UiR.drawable.album_art),
      )
    }
    Column(Modifier.weight(1f)) {
      Text(
        book.content.name,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
        color = RavenTheme.colors.title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      (chapterName ?: book.content.author)?.takeIf { it.isNotBlank() }?.let {
        Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = RavenTheme.colors.support, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

/** Where the listener is, also between the reports that the player sends four times a second. */
private class Playhead {
  private var state: LivePlaybackState? = null
  private var at = 0L

  fun report(next: LivePlaybackState) {
    state = next
    at = SystemClock.elapsedRealtime()
  }

  fun place(book: Book): CaptionPlace? {
    val now = state
      ?: return CaptionPlace(book.currentChapter, book.content.positionInChapter, playing = false, book.content.playbackSpeed)
    val chapter = book.chapters.firstOrNull { it.id == now.chapterId } ?: return null
    val since = if (now.isPlaying) ((SystemClock.elapsedRealtime() - at) * now.playbackSpeed).toLong() else 0L
    return CaptionPlace(chapter, now.positionMs + since, now.isPlaying, now.playbackSpeed)
  }
}

private data class LineKey(
  val chapterId: ChapterId?,
  val fromMs: Long,
  val toMs: Long,
)

@Composable
private fun Captions(
  graph: EbookGraph,
  book: Book,
  onClose: () -> Unit,
  modifier: Modifier,
) {
  val session = graph.captionSession
  val state by session.state.collectAsState()
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val playhead = remember(book.id) { Playhead() }
  val live = remember(book.id) { graph.ebookPlayer.livePlaybackStateFlow(book.id) }.collectAsState(null).value
  if (live != null) remember(live) { playhead.report(live) }
  val currentBook by rememberUpdatedState(book)
  val playing = live?.isPlaying == true
  var retry by remember { mutableIntStateOf(0) }

  // RESUMED ends when the screen goes off, when another app opens and when this view closes.
  LaunchedEffect(book.id, retry, lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      session.run(book) { playhead.place(currentBook) }
    }
  }
  LaunchedEffect(Unit) { graph.captionStore.tidyUp(graph.ebookBookRepository.all().map { it.id }) }

  var position by remember { mutableLongStateOf(playhead.place(book)?.positionMs ?: 0L) }
  LaunchedEffect(live, playing) {
    do {
      playhead.place(currentBook)?.let { position = it.positionMs }
      delay(80)
    } while (playing)
  }

  val chapter = playhead.place(book)?.chapter ?: book.currentChapter
  val key by remember(chapter) {
    derivedStateOf { chapter.markForPosition(position).let { LineKey(chapter.id, it.startMs, it.endMs) } }
  }
  val chunks = if (state.chapterId == chapter.id) state.chunks else emptyList()
  val lines by produceState(emptyList<CaptionLine>(), chunks, key) {
    value = withContext(Dispatchers.Default) { CaptionText.lines(chunks, key.fromMs, key.toMs) }
  }

  // Text shows only when it is ahead of the voice. Until then, the wave says that Raven works on it.
  var inSync by remember(chapter.id) { mutableStateOf(false) }
  LaunchedEffect(chunks, chapter.id) {
    val needed = (READY_MS * (live?.playbackSpeed ?: book.content.playbackSpeed)).toLong()
    snapshotFlow { position / 250 }.collect {
      inSync = CaptionText.inSync(inSync, chunks, position, chapter.duration, needed)
    }
  }
  val problem = when (state.status) {
    CaptionStatus.Resting, CaptionStatus.Starting, CaptionStatus.Writing -> null
    else -> state.status
  }
  val content = when {
    inSync && lines.isNotEmpty() -> CaptionsContent.Words
    inSync -> CaptionsContent.Silence
    problem != null -> CaptionsContent.Problem
    else -> CaptionsContent.CatchingUp
  }

  Column(modifier.keepScreenOn(playing)) {
    val chapterName = remember(key) { chapter.markForPosition(key.fromMs).name }
    CaptionsHeader(book, chapterName, playing, onClose)
    Crossfade(content, Modifier.fillMaxWidth().weight(1f), tween(300), label = "captions") { shown ->
      when (shown) {
        CaptionsContent.CatchingUp -> CatchingUp("Catching up with the narrator")
        CaptionsContent.Silence -> CatchingUp("Waiting for the narrator")
        CaptionsContent.Problem -> Problem(problem ?: state.status, onRetry = { retry++ })
        CaptionsContent.Words -> Lines(
          lines = lines,
          position = { position },
          onSeek = { line ->
            position = line.startMs
            graph.ebookPlayer.setPosition(line.startMs, chapter.id)
          },
        )
      }
    }
  }
}

private enum class CaptionsContent { CatchingUp, Silence, Problem, Words }

@Composable
private fun Lines(
  lines: List<CaptionLine>,
  position: () -> Long,
  onSeek: (CaptionLine) -> Unit,
) {
  val list = rememberLazyListState()
  val active by remember(lines) { derivedStateOf { CaptionText.activeLine(lines, position()) } }
  var following by remember { mutableStateOf(true) }
  var placed by remember { mutableStateOf(false) }
  val dragged by list.interactionSource.collectIsDraggedAsState()
  LaunchedEffect(dragged) { if (dragged) following = false }
  LaunchedEffect(active, following) {
    if (!following) return@LaunchedEffect
    val target = active.coerceAtLeast(0)
    // The first time and after a long jump, the list goes there at once.
    val near = kotlin.math.abs(list.firstVisibleItemIndex - target) < 8
    if (placed && near) list.animateScrollToItem(target) else list.scrollToItem(target)
    placed = true
  }

  BoxWithConstraints(Modifier.fillMaxSize()) {
    LazyColumn(
      state = list,
      modifier = Modifier.fillMaxSize().fadeEdges(),
      contentPadding = PaddingValues(top = maxHeight * 0.24f, bottom = maxHeight * 0.6f),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      itemsIndexed(lines) { index, line ->
        Line(
          line = line,
          place = index.compareTo(active),
          position = position,
          onClick = {
            following = true
            onSeek(line)
          },
        )
      }
    }
    AnimatedVisibility(
      visible = !following,
      modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
      enter = fadeIn(tween(150)),
      exit = fadeOut(tween(150)),
    ) {
      Surface(onClick = { following = true }, shape = CircleShape, color = RavenTheme.colors.title) {
        Text(
          "Back to now",
          Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
          fontSize = 14.sp,
          fontWeight = FontWeight.Medium,
          color = RavenTheme.colors.bgMain,
        )
      }
    }
  }
}

/** [place] is below 0 for a line that was read, 0 for the line that is read now, and above 0 for the next lines. */
@Composable
private fun Line(
  line: CaptionLine,
  place: Int,
  position: () -> Long,
  onClick: () -> Unit,
) {
  val colors = RavenTheme.colors
  val color by animateColorAsState(
    when {
      place == 0 -> colors.title
      place < 0 -> colors.title.copy(alpha = 0.5f)
      else -> colors.title.copy(alpha = 0.32f)
    },
    tween(220),
    label = "line",
  )
  val text = if (place == 0) {
    val said by remember(line) { derivedStateOf { line.words.count { it.startMs <= position() } } }
    remember(line, said, colors) {
      buildAnnotatedString {
        append(line.words.take(said).joinToString(" ") { it.text })
        if (said < line.words.size) {
          withStyle(SpanStyle(color = colors.title.copy(alpha = 0.42f))) {
            append(line.words.drop(said).joinToString(" ", prefix = if (said > 0) " " else "") { it.text })
          }
        }
      }
    }
  } else {
    remember(line) { buildAnnotatedString { append(line.text) } }
  }
  Column(
    Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick)
      .semantics { selected = place == 0 }
      .padding(horizontal = 12.dp, vertical = 6.dp),
  ) {
    if (line.afterGap) Text("· · ·", Modifier.padding(bottom = 8.dp), fontSize = 18.sp, color = colors.caption)
    Text(
      text = text,
      fontSize = 24.sp,
      lineHeight = 32.sp,
      letterSpacing = (-0.24).sp,
      fontWeight = FontWeight.Medium,
      color = color,
    )
  }
}

@Composable
private fun Problem(
  status: CaptionStatus,
  onRetry: () -> Unit,
) {
  val message = when (status) {
    CaptionStatus.TooHot -> "Your phone is warm. The words come back when it cools down."
    CaptionStatus.TooSlow -> "This phone cannot keep up with the narrator right now."
    CaptionStatus.LowMemory -> "Your phone needs a little more free memory. Close some apps and try again."
    CaptionStatus.Failed -> "Raven could not hear the narrator this time."
    else -> return
  }
  Column(
    Modifier.fillMaxSize().padding(horizontal = 40.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(message, fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, color = RavenTheme.colors.subTitle)
    if (status != CaptionStatus.TooHot) TextButton(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text("Try again") }
  }
}

/**
 * Keeps the screen on for a listener who reads along. After ten minutes without a touch, the
 * phone's own screen time applies again, and captions stop when the screen goes off.
 */
@Composable
private fun Modifier.keepScreenOn(playing: Boolean): Modifier {
  val view = LocalView.current
  var touches by remember { mutableIntStateOf(0) }
  LaunchedEffect(playing, touches) {
    view.keepScreenOn = playing
    delay(SCREEN_ON_MS)
    view.keepScreenOn = false
  }
  DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
  return pointerInput(Unit) {
    awaitEachGesture {
      val _ = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      touches++
    }
  }
}

/** The first and last lines fade out, so no line looks cut off. */
private fun Modifier.fadeEdges(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
  .drawWithContent {
    drawContent()
    drawRect(
      Brush.verticalGradient(0f to Color.Transparent, 0.1f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
      blendMode = BlendMode.DstIn,
    )
  }

/** So much text must be ready before the first line shows. */
private const val READY_MS = 4_000L
private const val SCREEN_ON_MS = 10 * 60 * 1000L
