package voice.features.settings.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.listening.LISTENING_HOUR_MS
import voice.core.data.listening.ListeningAchievement
import voice.core.ui.BadgeImage
import voice.core.ui.RavenTheme
import voice.core.ui.badgeColor

/**
 * A tall sheet that shows one badge large. The listener swipes left or right to see the other
 * badges. Locked badges stay in color and say how many hours they need.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BadgeDetailSheet(
  initial: ListeningAchievement,
  listenedMs: Long,
  currentBadge: ListeningAchievement,
  onSetBadge: (ListeningAchievement) -> Unit,
  onDismiss: () -> Unit,
) {
  val badges = ListeningAchievement.entries
  val pagerState = rememberPagerState(initialPage = initial.ordinal) { badges.size }
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(bottom = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
        BadgePage(
          badge = badges[page],
          listenedMs = listenedMs,
          isCurrent = badges[page] == currentBadge,
          onSetBadge = onSetBadge,
        )
      }
      Spacer(Modifier.height(16.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        badges.indices.forEach { index ->
          val selected = index == pagerState.currentPage
          Box(
            Modifier
              .size(if (selected) 8.dp else 6.dp)
              .clip(CircleShape)
              .background(if (selected) RavenTheme.colors.primary else RavenTheme.colors.borderAvg),
          )
        }
      }
      Spacer(Modifier.height(8.dp))
      Text("Swipe to see other badges", fontSize = 12.sp, color = RavenTheme.colors.caption)
    }
  }
}

@Composable
private fun BadgePage(
  badge: ListeningAchievement,
  listenedMs: Long,
  isCurrent: Boolean,
  onSetBadge: (ListeningAchievement) -> Unit,
) {
  val earned = badge.isEarned(listenedMs)
  Column(
    Modifier
      .fillMaxWidth()
      .padding(horizontal = 28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Spacer(Modifier.height(12.dp))
    BadgeImage(badge, Modifier.width(200.dp).height(248.dp), withHours = false, earned = true)
    Spacer(Modifier.height(24.dp))
    Text(
      text = badge.title,
      color = badgeColor(badge),
      fontSize = 28.sp,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(4.dp))
    Text(
      text = if (badge.hours == 1) "1 hour of listening" else "${badge.hours} hours of listening",
      fontSize = 16.sp,
      color = RavenTheme.colors.subTitle,
    )
    Spacer(Modifier.height(20.dp))
    if (earned) {
      Text(
        text = "Congratulations! You unlocked this badge.",
        style = MaterialTheme.typography.bodyMedium,
        color = RavenTheme.colors.title,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(20.dp))
      Button(
        onClick = { onSetBadge(badge) },
        enabled = !isCurrent,
        modifier = Modifier.fillMaxWidth().height(48.dp),
      ) {
        Text(if (isCurrent) "This is your badge" else "Set as my badge")
      }
    } else {
      val listenedHours = listenedMs.coerceAtLeast(0) / LISTENING_HOUR_MS.toFloat()
      val remaining = (badge.hours - listenedHours).coerceAtLeast(0f)
      Text(
        text = "Reach ${badge.hours} hours of listening to unlock this badge.",
        style = MaterialTheme.typography.bodyMedium,
        color = RavenTheme.colors.title,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(16.dp))
      LinearProgressIndicator(
        progress = { (listenedHours / badge.hours).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
        color = badgeColor(badge),
      )
      Spacer(Modifier.height(8.dp))
      Text(
        text = "%.1f hours to go".format(remaining),
        fontSize = 13.sp,
        color = RavenTheme.colors.caption,
      )
      Spacer(Modifier.height(20.dp))
      TextButton(onClick = {}, enabled = false, modifier = Modifier.height(48.dp)) {
        Text("Locked")
      }
    }
  }
}
