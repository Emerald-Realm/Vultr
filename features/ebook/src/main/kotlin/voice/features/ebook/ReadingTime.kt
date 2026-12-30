package voice.features.ebook

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import voice.core.common.rootGraphAs
import voice.core.data.listening.addListened
import voice.core.data.listening.attributeListening
import voice.core.data.repo.ListeningStatsRepo
import voice.core.playback.playstate.PlayStateManager
import kotlin.time.Duration.Companion.milliseconds

/** Counts the time in which somebody reads. An open book that nobody touches stops counting. */
internal class ReadingTimer(
  private val idleLimitMs: Long = 5 * 60_000L,
) {
  private var lastTouch = 0L
  private var countedTo = 0L

  fun start(now: Long) {
    lastTouch = now
    countedTo = now
  }

  /** The time since the listener came back counts again from this touch. */
  fun touch(now: Long) {
    if (now - lastTouch > idleLimitMs) countedTo = maxOf(countedTo, now)
    lastTouch = now
  }

  /** The reading time since the last call. [listening] time is dropped, because the player counts it. */
  fun take(
    now: Long,
    listening: Boolean,
  ): Long {
    val end = minOf(now, lastTouch + idleLimitMs)
    val read = (end - countedTo).coerceAtLeast(0L)
    countedTo = maxOf(countedTo, now)
    return if (listening) 0L else read
  }
}

/** Adds time in e-books to the hours that listening fills, so both raise the same level and badges. */
@SingleIn(AppScope::class)
@Inject
class ReadingTime(
  private val statsRepo: ListeningStatsRepo,
  private val playState: PlayStateManager,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  internal val listening: Boolean get() = playState.playState == PlayStateManager.PlayState.Playing

  internal fun add(elapsedMs: Long) {
    if (elapsedMs <= 0L) return
    val now = Clock.System.now()
    val days = attributeListening(elapsedMs, now - elapsedMs.milliseconds, now, TimeZone.currentSystemDefault()).mapKeys { it.key.toString() }
    scope.launch {
      val _ = statsRepo.update { it.addListened(elapsedMs, days) }
    }
  }
}

/** Counts reading time while the reader is on screen. Put the result on the reader's root. */
@Composable
internal fun rememberReadingTimeModifier(documentId: String): Modifier {
  val readingTime = remember { rootGraphAs<EbookGraph>().readingTime }
  val timer = remember(documentId) { ReadingTimer() }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(timer, lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      timer.start(SystemClock.elapsedRealtime())
      try {
        while (true) {
          delay(SAVE_EVERY_MS)
          readingTime.add(timer.take(SystemClock.elapsedRealtime(), readingTime.listening))
        }
      } finally {
        readingTime.add(timer.take(SystemClock.elapsedRealtime(), readingTime.listening))
      }
    }
  }
  return Modifier.pointerInput(timer) {
    awaitPointerEventScope {
      while (true) {
        // Only looks at touches; the page still gets them.
        awaitPointerEvent(PointerEventPass.Initial)
        timer.touch(SystemClock.elapsedRealtime())
      }
    }
  }
}

private const val SAVE_EVERY_MS = 15_000L
