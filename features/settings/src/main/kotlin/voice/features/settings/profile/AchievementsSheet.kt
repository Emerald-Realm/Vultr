package voice.features.settings.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.listening.ListeningAchievement
import voice.core.ui.BadgeImage
import voice.core.ui.RavenTheme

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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = RavenTheme.colors.bgMain,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Achievements", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ListeningAchievement.entries, key = { it.name }) { badge ->
                    val earned = badge.isEarned(state.lifetimeListenedMs)
                    val active = earned && selected == badge
                    Column(
                        Modifier.selectable(active, role = Role.Button, onClick = {
                            if (earned) selected = badge
                            detailBadge = badge
                        })
                            .semantics { stateDescription = if (earned) "Unlocked" else "Locked. Requires ${badge.hours} listening hours" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) RavenTheme.colors.primary else RavenTheme.colors.borderMild),
                            color = if (active) RavenTheme.colors.bgStyle else RavenTheme.colors.bgMain,
                            modifier = Modifier.size(84.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                BadgeImage(badge, Modifier.width(43.dp).height(54.dp), withHours = true, earned = earned)
                            }
                        }
                        Text(badge.title, fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                            color = if (active) RavenTheme.colors.primary else if (earned) RavenTheme.colors.title else RavenTheme.colors.caption)
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = { onSave(selected) },
                enabled = selected.isEarned(state.lifetimeListenedMs),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) { Text("Save Settings") }
        }
    }
}
