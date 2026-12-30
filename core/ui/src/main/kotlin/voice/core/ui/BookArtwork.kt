package voice.core.ui

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import voice.core.data.ArtworkStyle
import voice.core.data.InterfacePreferences
import kotlin.math.exp

/**
 * The saved look of the app. The app loads it once and draws nothing before that, so a page never
 * shows the minimal header for a moment while it reads the setting again.
 */
val LocalInterfacePreferences = compositionLocalOf { InterfacePreferences() }

/** The listener's artwork style. */
val LocalArtworkStyle = compositionLocalOf { ArtworkStyle.DEFAULT }

/** True when a disc turns while its book plays. */
val LocalDiscRotation = compositionLocalOf { true }

val ArtworkStyle.isRound: Boolean get() = this == ArtworkStyle.DISC

/** Discs are always as wide as they are high. */
@Composable
fun artworkRatio(cover: Float): Float = if (LocalArtworkStyle.current.isRound) 1f else cover

/**
 * Draws [cover] as a plain card, a book or a disc. The caller gives the size through [modifier].
 * A disc turns while [playing], and its shine stays in place like real light.
 */
@Composable
fun BookArtwork(
  modifier: Modifier = Modifier,
  corner: Dp = 4.dp,
  elevation: Dp = 0.dp,
  style: ArtworkStyle = LocalArtworkStyle.current,
  playing: Boolean = false,
  cover: @Composable (Modifier) -> Unit,
) {
  val outline = when (style) {
    ArtworkStyle.DEFAULT -> RoundedCornerShape(corner)
    ArtworkStyle.BOOK_SPINE -> RoundedCornerShape(topStart = corner * 0.45f, bottomStart = corner * 0.45f, topEnd = corner, bottomEnd = corner)
    ArtworkStyle.DISC -> CircleShape
  }
  val lift = if (style == ArtworkStyle.DEFAULT) maxOf(elevation, CARD_ELEVATION) else elevation
  val angle = discAngle(style == ArtworkStyle.DISC && playing && LocalDiscRotation.current)
  Box(
    modifier
      .then(if (lift > 0.dp) Modifier.shadow(lift, outline, clip = false) else Modifier)
      .clip(if (style == ArtworkStyle.DISC) DiscShape else outline)
      .drawWithContent {
        drawContent()
        when (style) {
          ArtworkStyle.DEFAULT -> Unit
          ArtworkStyle.BOOK_SPINE -> drawSpine()
          ArtworkStyle.DISC -> drawDisc()
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    cover(Modifier.fillMaxSize().then(if (style == ArtworkStyle.DISC) Modifier.graphicsLayer { rotationZ = angle.floatValue } else Modifier))
  }
}

/** The disc gains and loses speed slowly, and it stops where it is when the book pauses. */
@Composable
private fun discAngle(turning: Boolean): FloatState {
  val angle = remember { mutableFloatStateOf(0f) }
  val speed = remember { mutableFloatStateOf(0f) }
  LaunchedEffect(turning) {
    if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
    val goal = if (turning) DISC_DEGREES_PER_SECOND else 0f
    var last = withFrameNanos { it }
    while (turning || speed.floatValue > 0.5f) {
      withFrameNanos { now ->
        val seconds = ((now - last) / 1e9f).coerceAtMost(0.1f)
        last = now
        speed.floatValue += (goal - speed.floatValue) * (1f - exp(-3f * seconds))
        angle.floatValue = (angle.floatValue + speed.floatValue * seconds) % 360f
      }
    }
    speed.floatValue = 0f
  }
  return angle
}

private val CARD_ELEVATION = 2.dp
private const val DISC_DEGREES_PER_SECOND = 45f
private const val DISC_HOLE = 0.1f
private const val DISC_HUB = 0.24f

/** A circle with a real hole, so the shelf or page shows through it. */
private object DiscShape : Shape {
  override fun createOutline(
    size: Size,
    layoutDirection: LayoutDirection,
    density: Density,
  ): Outline {
    val center = Offset(size.width / 2, size.height / 2)
    val radius = size.minDimension / 2
    return Outline.Generic(
      Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(center, radius))
        addOval(Rect(center, radius * DISC_HOLE))
      },
    )
  }
}

private fun DrawScope.drawSpine() {
  // Eight units of roll with a two-unit highlight at seven, on a cover 160 units wide.
  val unit = (size.width / 160.dp.toPx()).coerceIn(0.35f, 2.25f).dp.toPx()
  drawRect(Color.White.copy(alpha = 0.35f), Offset(7 * unit, 0f), Size(2 * unit, size.height))
  drawRect(
    Brush.horizontalGradient(
      listOf(Color.Black.copy(alpha = 0.3f), Color.White.copy(alpha = 0.4f), Color.Black.copy(alpha = 0.15f), Color.Transparent),
      endX = 8 * unit,
    ),
    size = Size(8 * unit, size.height),
  )
}

private fun DrawScope.drawSheen(strength: Float) {
  val light = Color.White.copy(alpha = strength)
  val clear = Color.White.copy(alpha = 0f)
  drawCircle(Brush.sweepGradient(listOf(clear, clear, light, clear, clear, clear, light, clear, clear)))
}

private fun DrawScope.drawDisc() {
  val radius = size.minDimension / 2
  val line = (radius * 0.012f).coerceAtLeast(1f)
  drawSheen(0.38f)
  drawCircle(Color.White.copy(alpha = 0.55f), radius * DISC_HUB)
  drawCircle(Color.Black.copy(alpha = 0.25f), radius * DISC_HUB, style = Stroke(line))
  drawCircle(Color.Black.copy(alpha = 0.3f), radius * DISC_HOLE, style = Stroke(line * 2))
  drawCircle(Color.White.copy(alpha = 0.5f), radius - line, style = Stroke(line * 2))
}
