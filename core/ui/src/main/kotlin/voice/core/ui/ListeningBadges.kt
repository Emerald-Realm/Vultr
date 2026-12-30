package voice.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import voice.core.data.listening.ListeningAchievement
import voice.core.data.listening.ListeningProgress

/** The front of the 3D badge as a picture. scripts/badges/pictures.py makes it. */
fun badgeAsset(badge: ListeningAchievement): String = "badges3d/badge_${badge.ordinal}.webp"

fun badgeColor(badge: ListeningAchievement): Color = when (badge.ordinal % 3) {
    0 -> Color(0xFFD546A4)
    1 -> Color(0xFF168CC3)
    else -> Color(0xFFF5A019)
}

@Composable
fun BadgeImage(
    badge: ListeningAchievement,
    modifier: Modifier = Modifier,
    earned: Boolean = true,
) {
    AsyncImage(
        model = "file:///android_asset/${badgeAsset(badge)}",
        contentDescription = badge.title,
        modifier = modifier,
        contentScale = ContentScale.Fit,
        colorFilter = if (earned) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
        alpha = if (earned) 1f else .5f,
    )
}

/** The listener's badge and time. The app loads it once, so every page shows it from its first frame. */
data class ReaderBadge(
    val badge: ListeningAchievement,
    val listenedMs: Long,
)

/** Null only until the saved profile is read at the start of the app. */
val LocalReaderBadge = compositionLocalOf<ReaderBadge?> { null }

/** The listener's badge at the end of a library header. It opens the profile. */
@Composable
fun BadgeButton(onClick: () -> Unit) {
    val reader = LocalReaderBadge.current
    if (reader == null) {
        // The badge keeps its space, so the other icons do not move.
        Spacer(Modifier.size(40.dp))
        return
    }
    val level = ListeningProgress(reader.listenedMs).level
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp).semantics { contentDescription = "Profile, level $level" }) {
        BadgeImage(reader.badge, Modifier.size(28.dp), earned = reader.badge.isEarned(reader.listenedMs))
    }
}

@Composable
fun AchievementUnlockedSheet(
    badges: List<ListeningAchievement>,
    onDismiss: () -> Unit,
    onDisplayBadge: (ListeningAchievement) -> Unit,
) {
    val badge = badges.last()
    RavenSheet(
        onDismissRequest = onDismiss,
        containerColor = RavenTheme.colors.bgMain,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Box {
            CelebrationConfetti(Modifier.matchParentSize())
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                voice.core.ui.badge.Badge3D(badge, Modifier.size(width = 190.dp, height = 200.dp))
                Text("New achievement!", style = MaterialTheme.typography.headlineSmall)
                Text(badge.title, color = badgeColor(badge), style = MaterialTheme.typography.titleLarge)
                Text("Congratulations — ${badge.hours} ${if (badge.hours == 1) "hour" else "hours"} of reading and listening!", style = MaterialTheme.typography.bodyMedium)
                if (badges.size > 1) Text("${badges.size} badges earned", color = RavenTheme.colors.caption)
                Button(onClick = { onDisplayBadge(badge) }, modifier = Modifier.fillMaxWidth()) { Text("Use this badge") }
                TextButton(onClick = onDismiss) { Text("Keep going") }
            }
        }
    }
}

@Composable
private fun CelebrationConfetti(modifier: Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(2200)) }
    val colors = listOf(Color(0xFFF5A019), Color(0xFFD546A4), Color(0xFF168CC3))
    Canvas(modifier) {
        if (progress.value < 1f) repeat(36) { index ->
            val x = ((index * 73) % 101) / 100f * size.width
            val y = (progress.value * 1.5f - (index % 7) / 14f) * size.height
            if (y in 0f..size.height) drawCircle(colors[index % 3].copy(alpha = 1f - progress.value), 3.dp.toPx(), Offset(x, y))
        }
    }
}
