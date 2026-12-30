package voice.features.settings.profile

import voice.core.ui.RavenSheet
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.listening.ListeningAchievement
import voice.core.ui.BadgeImage
import voice.core.ui.RavenTheme
import voice.core.ui.badge.Badge3D
import voice.core.ui.badgeColor

@Composable
internal fun AchievementsSheet(state: ProfileViewState, onSave: (ListeningAchievement) -> Unit, onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(state.badge) }
    var detailBadge by remember { mutableStateOf<ListeningAchievement?>(null) }
    detailBadge?.let { badge ->
        BadgeDetailSheet(
            initial = badge,
            listenedMs = state.lifetimeListenedMs,
            currentBadge = state.badge,
            onSetBadge = {
                detailBadge = null
                onSave(it)
            },
            onDismiss = { detailBadge = null },
        )
    }
    RavenSheet(
        onDismissRequest = onDismiss,
        tall = true,
        containerColor = RavenTheme.colors.bgMain,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Achievements", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // The chosen badge takes the space that the others leave. On a small phone it keeps a
            // good size, and the page scrolls.
            val rows = (ListeningAchievement.entries.size + 2) / 3
            val hero = (maxHeight - ROW_HEIGHT * rows).coerceIn(220.dp, minOf(maxWidth, 360.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                    ActiveBadge(selected, selected.isEarned(state.lifetimeListenedMs), hero - 16.dp)
                }
                items(ListeningAchievement.entries, key = { it.name }) { badge ->
                    val earned = badge.isEarned(state.lifetimeListenedMs)
                    val active = earned && selected == badge
                    Column(
                        Modifier.selectable(active, role = Role.Button, onClick = {
                            // The first tap puts a badge at the top. The next one opens it.
                            if (earned && selected != badge) selected = badge else detailBadge = badge
                        })
                            .semantics { stateDescription = if (earned) "Unlocked" else "Locked" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) RavenTheme.colors.primary else RavenTheme.colors.borderMild),
                            color = if (active) RavenTheme.colors.bgStyle else RavenTheme.colors.bgMain,
                            modifier = Modifier.size(80.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                BadgeImage(badge, Modifier.width(52.dp).height(58.dp), earned = earned)
                            }
                        }
                        Text(badge.title, fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                            color = if (active) RavenTheme.colors.primary else if (earned) RavenTheme.colors.title else RavenTheme.colors.caption)
                    }
                }
            }
            }
            Button(
                onClick = { onSave(selected) },
                enabled = selected.isEarned(state.lifetimeListenedMs),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) { Text("Save Settings") }
        }
    }
}

/** The chosen badge, large. It swings in each time the listener chooses another one. */
@Composable
private fun ActiveBadge(badge: ListeningAchievement, earned: Boolean, height: Dp) {
    val badgeHeight = height - 40.dp
    Column(Modifier.fillMaxWidth().height(height), horizontalAlignment = Alignment.CenterHorizontally) {
        Badge3D(badge, Modifier.size(width = badgeHeight * 0.95f, height = badgeHeight), earned = earned)
        Text(
            badge.title,
            Modifier.padding(top = 8.dp),
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (earned) badgeColor(badge) else RavenTheme.colors.support,
        )
    }
}

/** A badge with its name and the space below it. */
private val ROW_HEIGHT = 118.dp
