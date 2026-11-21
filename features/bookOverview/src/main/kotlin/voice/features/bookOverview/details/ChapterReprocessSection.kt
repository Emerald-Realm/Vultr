package voice.features.bookOverview.details

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import voice.core.scanner.ChapterReprocessState
import voice.core.scanner.ChapterSource
import voice.core.ui.RavenTheme
import voice.core.ui.formatTime

@Composable
internal fun ChapterReprocessSection(
  summary: ChapterSummary,
  state: ChapterReprocessState,
  onReprocess: () -> Unit,
  onFindFromLongPauses: () -> Unit,
  onCancel: () -> Unit,
  onUseLongPauses: (Boolean) -> Unit,
) {
  Column {
    Text(
      text = "Chapters",
      fontSize = 12.sp,
      letterSpacing = (-0.06).sp,
      color = RavenTheme.colors.caption,
    )
    Spacer(Modifier.height(4.dp))
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(12.dp),
      color = RavenTheme.colors.bgMain,
      border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
    ) {
      Column(
        Modifier
          .animateContentSize(androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
          .padding(16.dp),
      ) {
        Text(
          text = buildString {
            append(if (summary.count == 1) "1 chapter" else "${summary.count} chapters")
            append(if (summary.usesLongPauses) " · found from long pauses" else " · from the book file")
          },
          fontSize = 14.sp,
          color = RavenTheme.colors.subTitle,
        )
        if (summary.hasLongPauseChapters) {
          Spacer(Modifier.height(8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              text = "Use chapters found from long pauses",
              modifier = Modifier.weight(1f),
              fontSize = 14.sp,
              color = RavenTheme.colors.title,
            )
            Switch(checked = summary.usesLongPauses, onCheckedChange = onUseLongPauses)
          }
        }
        Spacer(Modifier.height(12.dp))
        ReprocessStatus(state, onFindFromLongPauses, onCancel)
        if (state !is ChapterReprocessState.ReadingFile && state !is ChapterReprocessState.FindingPauses) {
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip("Reprocess chapters", onReprocess)
            if (state !is ChapterReprocessState.NoNewMarkers) {
              ActionChip("Find from long pauses", onFindFromLongPauses)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReprocessStatus(
  state: ChapterReprocessState,
  onFindFromLongPauses: () -> Unit,
  onCancel: () -> Unit,
) {
  when (state) {
    ChapterReprocessState.Idle, is ChapterReprocessState.Preview -> Unit
    ChapterReprocessState.ReadingFile -> Row(verticalAlignment = Alignment.CenterVertically) {
      CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
      Spacer(Modifier.width(8.dp))
      StatusText("Reading chapter markers in the book file…")
    }
    is ChapterReprocessState.FindingPauses -> Column {
      StatusText("Listening for long pauses… ${(state.progress * 100).toInt()}%")
      Spacer(Modifier.height(6.dp))
      LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
      Spacer(Modifier.height(6.dp))
      StatusText("You can leave this screen. The book file is not changed.")
      Spacer(Modifier.height(8.dp))
      ActionChip("Cancel", onCancel)
    }
    is ChapterReprocessState.NoNewMarkers -> Column {
      StatusText("The book file has no other chapter markers. Raven can look for the long pauses between chapters instead.")
      Spacer(Modifier.height(8.dp))
      ActionChip("Find chapters from long pauses", onFindFromLongPauses)
    }
    ChapterReprocessState.NoClearBreaks -> StatusText("Raven found no clear chapter breaks in this book. Your chapters are unchanged.")
    is ChapterReprocessState.Failed -> StatusText("Raven could not read this book: ${state.message}")
  }
}

@Composable
internal fun ChapterPreviewDialog(
  preview: ChapterReprocessState.Preview,
  onSave: () -> Unit,
  onDiscard: () -> Unit,
) {
  Dialog(onDismissRequest = onDiscard) {
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = RavenTheme.colors.bgModal,
      border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
    ) {
      Column(Modifier.padding(20.dp)) {
        Text(
          text = "${preview.sections.size} new chapters",
          fontSize = 20.sp,
          fontWeight = FontWeight.Medium,
          color = RavenTheme.colors.title,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = when (preview.source) {
            ChapterSource.BookFile -> "Read from the chapter markers in the book file."
            ChapterSource.LongPauses -> "Found from long pauses. Your original chapters stay available."
          },
          fontSize = 13.sp,
          color = RavenTheme.colors.caption,
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
          itemsIndexed(preview.sections) { index, section ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${index + 1}",
                modifier = Modifier.width(32.dp),
                fontSize = 13.sp,
                color = RavenTheme.colors.caption,
              )
              Text(
                text = section.title,
                modifier = Modifier.weight(1f),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = RavenTheme.colors.title,
              )
              Text(
                text = "${formatTime(section.startMs)} · ${formatTime(section.durationMs)}",
                fontSize = 12.sp,
                color = RavenTheme.colors.caption,
              )
            }
          }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Surface(
            modifier = Modifier
              .weight(1f)
              .height(44.dp)
              .clickable(onClick = onDiscard),
            shape = RoundedCornerShape(12.dp),
            color = RavenTheme.colors.bgMain,
            border = BorderStroke(1.dp, RavenTheme.colors.borderAvg),
          ) {
            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
              Text("Discard", color = RavenTheme.colors.title, fontWeight = FontWeight.Medium)
            }
          }
          Surface(
            modifier = Modifier
              .weight(1f)
              .height(44.dp)
              .clickable(onClick = onSave),
            shape = RoundedCornerShape(12.dp),
            color = RavenTheme.colors.primary,
          ) {
            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
              Text("Save", color = Color.White, fontWeight = FontWeight.Medium)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StatusText(text: String) {
  Text(text = text, fontSize = 13.sp, lineHeight = 18.sp, color = RavenTheme.colors.caption)
}

@Composable
private fun ActionChip(
  label: String,
  onClick: () -> Unit,
) {
  Text(
    text = label,
    modifier = Modifier
      .clickable(onClick = onClick)
      .padding(vertical = 6.dp),
    fontSize = 13.sp,
    fontWeight = FontWeight.Medium,
    color = RavenTheme.colors.primary,
  )
}
