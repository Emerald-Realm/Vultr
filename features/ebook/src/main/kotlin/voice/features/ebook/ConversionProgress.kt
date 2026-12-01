package voice.features.ebook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.core.ui.R as UiR

/**
 * The whole queue of one book: the chapter being made and how many remain. Progress moves only
 * when real progress arrives. Looping animations were removed, because redrawing every frame
 * took processor time from the voice.
 */
@Composable
internal fun ConversionProgress(
  state: ConversionState,
  modifier: Modifier = Modifier,
) {
  val running = state as? ConversionState.Running
  val shown by animateFloatAsState(running?.overallProgress ?: 0f, tween(400), label = "progress")
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        running?.let { statusLine(it) } ?: "Starting the voice",
        Modifier.weight(1f),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = RavenTheme.colors.title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text("${(shown * 100).toInt()}%", fontSize = 13.sp, color = RavenTheme.colors.caption)
    }
    ProgressBar(shown)
    Text(
      running?.secondsLeft?.let { timeLeftText(it) } ?: "Working out the time",
      fontSize = 12.sp,
      color = RavenTheme.colors.caption,
    )
  }
}

private fun statusLine(state: ConversionState.Running): String = when {
  state.waiting -> "Waiting for another book · ${state.total} chapters queued"
  state.current == null -> "Starting the voice"
  else -> "Chapter ${state.finished + 1} of ${state.total} · ${state.current.title}"
}

/**
 * One chapter in the queue, with its own bar and a button that stops only this chapter.
 * Waiting chapters show an empty bar.
 */
@Composable
internal fun ChapterProgressRow(
  task: ChapterTask,
  progress: Float?,
  onCancel: () -> Unit,
) {
  val shown by animateFloatAsState(progress ?: 0f, tween(400), label = "chapter")
  Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("${task.index + 1}", Modifier.width(28.dp), fontSize = 12.sp, color = RavenTheme.colors.caption)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          task.title,
          Modifier.weight(1f),
          fontSize = 14.sp,
          fontWeight = if (progress != null) FontWeight.Medium else FontWeight.Normal,
          color = RavenTheme.colors.title,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          if (progress != null) "${(shown * 100).toInt()}%" else "Waiting",
          fontSize = 12.sp,
          color = RavenTheme.colors.caption,
        )
      }
      ProgressBar(shown, height = 6.dp)
    }
    IconAction(UiR.drawable.ic_mage_multiply_circle, "Stop ${task.title}", onClick = onCancel)
  }
}

@Composable
private fun ProgressBar(
  progress: Float,
  height: Dp = 8.dp,
) {
  val track = RavenTheme.colors.bgTertiary
  val fill = RavenTheme.colors.primary
  Canvas(Modifier.fillMaxWidth().height(height)) {
    val radius = CornerRadius(size.height / 2, size.height / 2)
    drawRoundRect(track, cornerRadius = radius)
    val width = size.width * progress.coerceIn(0f, 1f)
    if (width > 0f) drawRoundRect(fill, size = Size(width, size.height), cornerRadius = radius)
  }
}

/**
 * A round pie that fills as a book's queued chapters are made, drawn over the book's cover.
 * It shows nothing when no chapters of the book are queued.
 */
@Composable
fun MakingProgressPie(
  documentId: String,
  modifier: Modifier = Modifier,
  size: Dp = 34.dp,
) {
  val converter = remember { rootGraphAs<EbookGraph>().audiobookConverter }
  val state by remember(documentId) { converter.state(documentId) }.collectAsState()
  val running = state as? ConversionState.Running ?: return
  PieProgress(running.overallProgress, modifier, size)
}

@Composable
internal fun PieProgress(
  progress: Float,
  modifier: Modifier = Modifier,
  size: Dp = 34.dp,
) {
  val shown by animateFloatAsState(progress, tween(400), label = "pie")
  val fill = RavenTheme.colors.primary
  Box(
    modifier.size(size).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(3.dp),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(Modifier.size(size - 6.dp)) {
      val stroke = 1.5.dp.toPx()
      drawCircle(Color.White.copy(alpha = 0.85f), radius = this.size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
      val inset = stroke * 2
      drawArc(
        color = fill,
        startAngle = -90f,
        sweepAngle = 360f * shown.coerceIn(0f, 1f),
        useCenter = true,
        topLeft = Offset(inset, inset),
        size = Size(this.size.width - inset * 2, this.size.height - inset * 2),
      )
    }
    Text("${(shown * 100).toInt()}", fontSize = (size.value * 0.28f).sp, fontWeight = FontWeight.Bold, color = Color.White)
  }
}
