package voice.core.ui.badge

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** How a badge turns: it follows the finger, keeps its speed, then settles on its front or back. */
internal class BadgeSpin(
  private val animated: Boolean = true,
) {
  /** Turn around the upright axis. 0 is the front and half a turn is the back. */
  var yaw = if (animated) ENTRANCE else 0f
    private set
  var pitch = 0f
    private set

  /** The badge gives way a little under a finger and springs back. */
  var size = 1f
    private set
  private var sizeSpeed = 0f

  /** How far a band of light went across the face, from 0 to 1. */
  var glint = if (animated) 0f else 1f
    private set
  private var speed = 0f
  private var pitchSpeed = 0f
  private var target: Float? = 0f
  private var idle = 0f
  private var held = false

  /** The light goes across the face each time the badge comes to rest after a turn. */
  private var moved = false

  val spinning: Boolean get() = animated && !held && idle >= IDLE_SECONDS
  val resting: Boolean get() = !held && !spinning && target == yaw && speed == 0f && pitch == 0f && pitchSpeed == 0f &&
    size == 1f && glint == 1f
  val secondsToSpin: Float get() = (IDLE_SECONDS - idle).coerceAtLeast(0f)
  val showsBack: Boolean get() = abs((yaw / HALF_TURN).roundToInt()) % 2 == 1

  fun hold() {
    held = true
    idle = 0f
    speed = 0f
    target = null
  }

  fun drag(
    x: Float,
    y: Float,
  ) {
    yaw += x
    moved = true
    pitch = (pitch + y).coerceIn(-MAX_PITCH, MAX_PITCH)
  }

  fun release(velocity: Float) {
    held = false
    idle = 0f
    speed = velocity.coerceIn(-MAX_SPEED, MAX_SPEED)
    target = null
  }

  fun flip() {
    held = false
    idle = 0f
    moved = true
    target = (nearestFace() + 1) * HALF_TURN
    if (!animated) yaw = target!!
  }

  /** Time that passes while nothing moves. */
  fun rest(seconds: Float) {
    idle += seconds
  }

  fun step(seconds: Float) {
    val time = seconds.coerceIn(0f, 0.05f)
    val goalSize = if (held && animated) PRESSED_SIZE else 1f
    sizeSpeed += ((goalSize - size) * SIZE_STIFFNESS - sizeSpeed * SIZE_DAMPING) * time
    size += sizeSpeed * time
    if (abs(goalSize - size) < 0.0005f && abs(sizeSpeed) < 0.005f) {
      size = goalSize
      sizeSpeed = 0f
    }
    if (glint < 1f) glint = (glint + time / GLINT_SECONDS).coerceAtMost(1f)
    if (held) return
    idle += time
    if (spinning) {
      target = null
      speed += (IDLE_SPEED - speed) * (1 - exp(-2f * time))
      yaw += speed * time
    } else {
      if (target == null) {
        speed *= exp(-FRICTION * time)
        yaw += speed * time
        if (abs(speed) < SETTLE_SPEED) target = nearestFace() * HALF_TURN
      }
      target?.let { goal ->
        speed += ((goal - yaw) * STIFFNESS - speed * DAMPING) * time
        yaw += speed * time
        if (abs(goal - yaw) < 0.001f && abs(speed) < 0.01f) {
          // Whole turns are dropped, so that days of spinning never cost precision.
          yaw = (nearestFace() and 1) * HALF_TURN
          target = yaw
          speed = 0f
          if (moved && animated) glint = 0f
          moved = false
        }
      }
    }
    pitchSpeed += (-pitch * STIFFNESS - pitchSpeed * DAMPING) * time
    pitch += pitchSpeed * time
    if (abs(pitch) < 0.001f && abs(pitchSpeed) < 0.01f) {
      pitch = 0f
      pitchSpeed = 0f
    }
  }

  private fun nearestFace(): Int = (yaw / HALF_TURN).roundToInt()

  companion object {
    const val IDLE_SECONDS = 30f
    private const val HALF_TURN = PI.toFloat()
    private const val ENTRANCE = -1.1f
    private const val PRESSED_SIZE = 0.94f
    private const val SIZE_STIFFNESS = 320f
    private const val SIZE_DAMPING = 16f
    private const val GLINT_SECONDS = 0.9f
    private const val MAX_PITCH = 0.7f
    private const val MAX_SPEED = 22f
    private const val IDLE_SPEED = 0.9f
    private const val SETTLE_SPEED = 2.4f
    private const val FRICTION = 1.6f
    private const val STIFFNESS = 60f
    private const val DAMPING = 11f
  }
}
