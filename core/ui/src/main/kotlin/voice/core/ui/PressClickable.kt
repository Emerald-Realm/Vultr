package voice.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

private val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/**
 * A click that also shrinks the item a little while the finger is down, so a tap on a cover
 * feels answered at once. 0.97 with a 160 ms ease-out is enough to notice and too small to
 * distract on a screen full of books.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressClickable(
  onClick: () -> Unit,
  onLongClick: (() -> Unit)? = null,
): Modifier = composed {
  val source = remember { MutableInteractionSource() }
  val pressed by source.collectIsPressedAsState()
  val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(160, easing = EaseOut), label = "press")
  graphicsLayer {
    scaleX = scale
    scaleY = scale
  }.combinedClickable(interactionSource = source, indication = ripple(), onClick = onClick, onLongClick = onLongClick)
}
