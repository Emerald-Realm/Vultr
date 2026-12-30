package voice.features.settings.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.ui.RavenTheme
import voice.core.ui.R as UiR

@Composable
internal fun DefaultProfileContent(
    state: ProfileViewState,
    summary: PeriodSummary,
    selectedPeriod: ListeningPeriod,
    selectPeriod: (ListeningPeriod) -> Unit,
    chooseBadge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        voice.core.ui.badge.Badge3D(
            state.badge,
            Modifier.size(width = 148.dp, height = 156.dp),
            earned = state.badge.isEarned(state.lifetimeListenedMs),
            tapLabel = "Choose display badge",
            onTap = chooseBadge,
        )
        Text(
            if (state.badge.isEarned(state.lifetimeListenedMs)) state.badge.title else "Your reading journey starts here",
            Modifier.padding(top = 12.dp).clickable(onClick = chooseBadge),
            color = if (state.badge.isEarned(state.lifetimeListenedMs)) voice.core.ui.badgeColor(state.badge) else RavenTheme.colors.caption,
            style = MaterialTheme.typography.titleSmall,
        )
        Text("Lvl ${state.level} Reader", Modifier.padding(top = 4.dp), fontSize = 12.sp, color = RavenTheme.colors.caption)
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Exp", fontSize = 10.sp, lineHeight = 12.sp, color = RavenTheme.colors.title)
            LinearProgressIndicator(
                progress = { state.barFraction },
                modifier =
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Experience progress" },
                color = RavenTheme.colors.primary,
                trackColor = RavenTheme.colors.bgTertiary,
                gapSize = 2.dp,
                drawStopIndicator = {},
            )
            Text("${state.level}/${state.nextLevel}", fontSize = 10.sp, color = RavenTheme.colors.caption)
        }
        Row(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileStatistic(
                "Books Read",
                state.completedBooks.toString(),
                UiR.drawable.ic_mage_book_text_fill,
                Color(0xFF83DA2F),
                Modifier.weight(1f),
            )
            ProfileStatistic(
                "Hours Spent",
                state.listenedHours.toString(),
                UiR.drawable.ic_mage_clock_fill,
                Color(0xFFF43CB6),
                Modifier.weight(1f),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 32.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(RavenTheme.colors.bgStyle)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ListeningPeriod.entries.forEach { period ->
                val active = selectedPeriod == period
                Text(
                    period.label,
                    modifier =
                        Modifier
                            .weight(
                                1f,
                            ).clip(
                                RoundedCornerShape(9.dp),
                            ).background(if (active) RavenTheme.colors.bgSecondary else Color.Transparent)
                            .selectable(active, role = Role.Tab, onClick = {
                                selectPeriod(period)
                            })
                            .padding(
                                vertical = 9.dp,
                            ),
                    color = if (active) RavenTheme.colors.title else RavenTheme.colors.support,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ProfileChart(summary)
    }
}

@Composable
private fun ProfileStatistic(
    label: String,
    value: String,
    icon: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.background(RavenTheme.colors.bgStyle, RoundedCornerShape(8.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = tint)
            Text(label, color = RavenTheme.colors.caption, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Text(value, color = RavenTheme.colors.title, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ProfileChart(summary: PeriodSummary) {
    var selected by androidx.compose.runtime.saveable.rememberSaveable(summary.title, summary.values) { androidx.compose.runtime.mutableIntStateOf(-1) }
    val maxMs = summary.values.maxOfOrNull { it.second } ?: 0L
    val useHours = maxMs >= 7_200_000L
    val unitMs = if (useHours) 3_600_000L else 60_000L
    val upper = chartUpperBound(maxMs.toDouble() / unitMs)
    val unit = if (useHours) "hours" else "minutes"
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).background(RavenTheme.colors.bgStyle, RoundedCornerShape(12.dp)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(summary.title, color = RavenTheme.colors.caption, fontSize = 12.sp)
                Text(formatListeningDuration(summary.totalMs), style = MaterialTheme.typography.headlineSmall, color = RavenTheme.colors.title)
            }
            Text(unit, fontSize = 11.sp, color = RavenTheme.colors.caption)
        }
        Spacer(Modifier.height(16.dp))
        val selectedValue = summary.values.getOrNull(selected)
        Text(
            selectedValue?.let { "${it.first}: ${formatListeningDuration(it.second)}" } ?: "Tap a bar for details",
            color = RavenTheme.colors.caption, fontSize = 11.sp, modifier = Modifier.heightIn(min = 24.dp),
        )
        Row(Modifier.fillMaxWidth().height(180.dp)) {
            Column(Modifier.width(36.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                for (step in 4 downTo 0) Text(formatChartTick(upper * step / 4), fontSize = 10.sp, color = RavenTheme.colors.caption)
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val gridColor = RavenTheme.colors.borderMild
                Canvas(Modifier.matchParentSize()) {
                    repeat(5) { step ->
                        val y = size.height * step / 4f
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y))
                    }
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (summary.values.size > 12) 3.dp else 8.dp)) {
                    summary.values.forEachIndexed { index, (label, value) ->
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clickable(
                                onClickLabel = "$label, ${formatListeningDuration(value)}", onClick = { selected = index },
                            ),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            if (value > 0L) Box(
                                Modifier.fillMaxWidth(if (summary.values.size == 1) .35f else .8f)
                                    .fillMaxHeight((value.toDouble() / unitMs / upper).toFloat().coerceIn(.005f, 1f))
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(RavenTheme.colors.primary.copy(alpha = if (selected == -1 || selected == index) 1f else .35f)),
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 36.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(if (summary.values.size > 12) 3.dp else 8.dp)) {
            summary.values.forEachIndexed { index, (label, _) ->
                Text(
                    if (summary.values.size <= 12 || index == 0 || index == summary.values.lastIndex || (index + 1) % 5 == 0) label else "",
                    Modifier.weight(1f), color = RavenTheme.colors.caption,
                    fontSize = if (summary.values.size > 12) 9.sp else 10.sp,
                    maxLines = 1, textAlign = TextAlign.Center,
                )
            }
        }
        if (summary.totalMs == 0L) Text("Nothing recorded yet", Modifier.padding(top = 12.dp), fontSize = 12.sp, color = RavenTheme.colors.caption)
    }
}

internal fun chartUpperBound(largest: Double): Double {
    val step = when {
        largest <= 4 -> 1.0
        largest <= 8 -> 2.0
        largest <= 12 -> 3.0
        largest <= 20 -> 5.0
        largest <= 40 -> 10.0
        largest <= 60 -> 15.0
        largest <= 80 -> 20.0
        largest <= 120 -> 30.0
        else -> Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(largest / 4))) * 5
    }
    return (kotlin.math.ceil(largest / (4 * step)).coerceAtLeast(1.0) * 4 * step)
}

internal fun formatChartTick(value: Double): String = if (value == value.toLong().toDouble()) value.toLong().toString() else String.format(java.util.Locale.getDefault(), "%.1f", value)
internal fun formatListeningDuration(ms: Long): String {
    val minutes = ms.coerceAtLeast(0L) / 60_000L
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}
