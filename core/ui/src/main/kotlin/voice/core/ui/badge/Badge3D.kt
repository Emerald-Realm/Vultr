package voice.core.ui.badge

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import voice.core.data.listening.ListeningAchievement
import voice.core.ui.BadgeImage

/**
 * A badge the listener can turn with a finger. The symbol is on the front and the hours are on the
 * back. After 30 seconds without a touch it turns by itself. A tap turns it over, or does [onTap].
 * A badge that is not [earned] is gray and stands still.
 */
@Composable
fun Badge3D(
  badge: ListeningAchievement,
  modifier: Modifier = Modifier,
  earned: Boolean = true,
  tapLabel: String = "Turn the badge over",
  onTap: (() -> Unit)? = null,
) {
  val spin = remember(badge, earned) { BadgeSpin(animated = earned && ValueAnimator.areAnimatorsEnabled()) }
  var touches by remember(badge) { mutableIntStateOf(0) }
  var failed by remember { mutableStateOf(false) }
  var view by remember { mutableStateOf<BadgeView?>(null) }
  val haptics = LocalHapticFeedback.current
  val tap by rememberUpdatedState {
    if (onTap != null) {
      spin.release(0f)
      onTap()
    } else {
      spin.flip()
    }
    touches += 1
  }

  LaunchedEffect(spin, view, touches, earned) {
    val target = view ?: return@LaunchedEffect
    var last = withFrameNanos { it }
    var back = spin.showsBack
    while (true) {
      target.show(badge, spin, earned)
      if (!earned) return@LaunchedEffect
      // A light tick each time another side comes to the front, but not while it turns by itself.
      if (spin.showsBack != back) {
        back = spin.showsBack
        if (!spin.spinning) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
      }
      if (spin.resting) {
        // Nothing moves, so nothing is drawn until the badge starts to turn by itself.
        if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        val wait = spin.secondsToSpin
        delay((wait * 1000).toLong())
        spin.rest(wait)
        last = withFrameNanos { it }
      }
      withFrameNanos { now ->
        spin.step((now - last) / 1e9f)
        last = now
      }
    }
  }

  Box(
    modifier
      .semantics {
        contentDescription = "${badge.title}, ${badge.hours} ${if (badge.hours == 1) "hour" else "hours"}"
        if (earned) {
          role = Role.Button
          onClick(tapLabel) {
            tap()
            true
          }
        }
      }
      .then(if (!earned && onTap != null) Modifier.clickable(onClickLabel = tapLabel, onClick = onTap) else Modifier)
      .pointerInput(spin) {
        if (!earned) return@pointerInput
        awaitEachGesture {
          val down = awaitFirstDown()
          spin.hold()
          // Wakes the drawing loop, which sleeps while the badge rests.
          touches++
          val velocity = VelocityTracker().apply { addPointerInputChange(down) }
          // One badge width is a bit more than half a turn.
          val perPixel = TURN_PER_WIDTH / size.width
          // Up and down stays with the page or sheet, so it can still scroll and close.
          val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            spin.drag(over * perPixel, 0f)
          }
          if (start == null) {
            val released = currentEvent.changes.firstOrNull { it.id == down.id }
            if (released != null && !released.pressed && !released.isConsumed) {
              released.consume()
              tap()
            } else {
              spin.release(0f)
            }
          } else {
            drag(start.id) { change ->
              velocity.addPointerInputChange(change)
              val move = change.positionChange()
              spin.drag(move.x * perPixel, move.y * perPixel)
              change.consume()
            }
            spin.release(velocity.calculateVelocity().x * perPixel)
          }
          touches++
        }
      },
  ) {
    if (failed) {
      BadgeImage(badge, Modifier.fillMaxSize(), earned = earned)
    } else {
      AndroidView(
        factory = { context -> BadgeView(context) { failed = true }.also { view = it } },
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

private const val TURN_PER_WIDTH = 4f

private class BadgeView(
  context: Context,
  private val onFailed: () -> Unit,
) : TextureView(context),
  TextureView.SurfaceTextureListener {
  private var window: BadgeRenderer.Window? = null
  private var badge: ListeningAchievement? = null
  private var pose = BadgeRenderer.Pose(0f, 0f, 1f, 1f)

  @Volatile
  private var waiting = false

  init {
    isOpaque = false
    surfaceTextureListener = this
  }

  fun show(
    badge: ListeningAchievement,
    spin: BadgeSpin,
    earned: Boolean,
  ) {
    this.badge = badge
    pose = BadgeRenderer.Pose(
      yaw = spin.yaw,
      pitch = spin.pitch,
      color = if (earned) 1f else 0f,
      opacity = if (earned) 1f else 0.6f,
      size = spin.size,
      glint = if (earned) spin.glint else 1f,
    )
    draw()
  }

  private fun draw() {
    val window = window ?: return
    val badge = badge ?: return
    // A slow phone skips frames instead of falling behind the finger.
    if (waiting) return
    waiting = true
    val pose = pose
    val width = width
    val height = height
    BadgeRenderer.handler.post {
      waiting = false
      val drawn = runCatching { BadgeRenderer.draw(window, context.assets, badge.ordinal, width, height, pose) }.getOrDefault(false)
      if (!drawn) post(onFailed)
    }
  }

  override fun onSurfaceTextureAvailable(
    surface: SurfaceTexture,
    width: Int,
    height: Int,
  ) {
    window = BadgeRenderer.Window(surface)
    draw()
  }

  override fun onSurfaceTextureSizeChanged(
    surface: SurfaceTexture,
    width: Int,
    height: Int,
  ) = draw()

  override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
    window?.let(BadgeRenderer::close)
    window = null
    return false
  }

  override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
