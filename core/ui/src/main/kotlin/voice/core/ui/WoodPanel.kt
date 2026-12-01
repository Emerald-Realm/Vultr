package voice.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** The wooden shelf used by the libraries' Wood Shelf layout. */
@Composable
fun WoodPanel(
    modifier: Modifier = Modifier,
    ledge: Boolean = false,
    top: Boolean = false,
) {
    val wood = ImageBitmap.imageResource(R.drawable.figma_wood_reference)
    Canvas(modifier) {
        fun sample(
            x: Float,
            y: Float,
            width: Float,
            height: Float,
            left: Float,
            top: Float,
            targetWidth: Float,
            targetHeight: Float,
        ) {
            drawImage(
                wood,
                srcOffset = IntOffset((wood.width * x).toInt(), (wood.height * y).toInt()),
                srcSize =
                    IntSize(
                        (
                            wood.width *
                                width
                        ).toInt().coerceAtLeast(1),
                        (wood.height * height).toInt().coerceAtLeast(1),
                    ),
                dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize(targetWidth.toInt().coerceAtLeast(1), targetHeight.toInt().coerceAtLeast(1)),
            )
        }
        if (ledge) {
            sample(.021f, if (top) .001f else .339f, .958f, if (top) .014f else .025f, 0f, 0f, size.width, size.height)
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent, Color.Black.copy(alpha = .2f))))
        } else {
            sample(.04f, .021f, .92f, .03f, 0f, 0f, size.width, size.height)
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .2f), Color.Transparent, Color.Black.copy(alpha = .1f))))
        }
        if (!top) {
            val side = 8.dp.toPx()
            sample(.002f, .065f, .014f, .25f, 0f, 0f, side, size.height)
            sample(.984f, .065f, .014f, .25f, size.width - side, 0f, side, size.height)
        }
    }
}
