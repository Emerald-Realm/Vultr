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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import voice.core.ui.RavenSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import voice.core.ui.R as UiR
import androidx.compose.ui.unit.sp
import voice.core.data.listening.LISTENING_HOUR_MS
import voice.core.data.listening.ListeningAchievement
import voice.core.ui.badge.Badge3D
import voice.core.ui.RavenTheme
import voice.core.ui.badgeColor

/**
 * A tall sheet that shows one badge large. The listener swipes left or right to see the other
 * badges. A locked badge is gray and does not turn. Its color is the reward.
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
  val scope = rememberCoroutineScope()
  val pagerState = rememberPagerState(initialPage = initial.ordinal) { badges.size }
  RavenSheet(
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
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        // A drag on the badge turns it, so these arrows also go to the other badges.
        PageArrow(UiR.drawable.ic_mage_chevron_left, "Previous badge", pagerState.currentPage > 0) {
          scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        }
        badges.indices.forEach { index ->
          val selected = index == pagerState.currentPage
          Box(
            Modifier
              .size(if (selected) 8.dp else 6.dp)
              .clip(CircleShape)
              .background(if (selected) RavenTheme.colors.primary else RavenTheme.colors.borderAvg),
          )
        }
        PageArrow(UiR.drawable.ic_mage_chevron_right, "Next badge", pagerState.currentPage < badges.lastIndex) {
          scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
        }
      }
    }
  }
}

@Composable
private fun PageArrow(
  icon: Int,
  description: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  IconButton(onClick = onClick, enabled = enabled) {
    Icon(
      painterResource(icon),
      description,
      Modifier.size(20.dp),
      tint = if (enabled) RavenTheme.colors.title else RavenTheme.colors.borderStrong,
    )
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
    Badge3D(badge, Modifier.width(250.dp).height(264.dp), earned = earned)
    Spacer(Modifier.height(24.dp))
    Text(
      text = badge.title,
      color = if (earned) badgeColor(badge) else RavenTheme.colors.support,
      fontSize = 28.sp,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(16.dp))
    // Both states have the same parts, so the sheet keeps its height from badge to badge.
    val hours = if (badge.hours == 1) "1 hour" else "${badge.hours} hours"
    Text(
      text = "${if (earned) "Unlocked" else "Unlocks"} at $hours of reading and listening.",
      style = MaterialTheme.typography.bodyMedium,
      color = RavenTheme.colors.title,
      textAlign = TextAlign.Center,
      // One line on every badge. On a narrow phone or with large text, the letters get smaller.
      maxLines = 1,
      autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
    )
    Spacer(Modifier.height(16.dp))
    LinearProgressIndicator(
      progress = { (listenedMs.coerceAtLeast(0) / (badge.hours * LISTENING_HOUR_MS).toFloat()).coerceAtMost(1f) },
      modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
      color = badgeColor(badge),
      trackColor = RavenTheme.colors.borderAvg,
      drawStopIndicator = {},
    )
    Spacer(Modifier.height(20.dp))
    Button(
      onClick = { onSetBadge(badge) },
      enabled = earned && !isCurrent,
      modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
      if (!earned) Icon(painterResource(UiR.drawable.ic_mage_lock), null, Modifier.padding(end = 6.dp).size(16.dp))
      Text(
        when {
          !earned -> "Locked"
          isCurrent -> "This is your badge"
          else -> "Set as my badge"
        },
      )
    }
  }
}
