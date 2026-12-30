package voice.features.ebook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.ui.RavenTheme
import voice.core.ui.R as UiR

/** The header used by Raven's other screens: back arrow and a title. */
@Composable
internal fun ScreenHeader(
  title: String,
  onBack: (() -> Unit)?,
  modifier: Modifier = Modifier,
  actions: @Composable () -> Unit = {},
) {
  Row(modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (onBack != null) {
      IconButton(onClick = onBack) { MageIcon(UiR.drawable.ic_mage_arrow_left, "Back") }
      Spacer(Modifier.width(8.dp))
    } else {
      Spacer(Modifier.width(8.dp))
    }
    Text(
      text = title,
      modifier = Modifier.weight(1f),
      fontSize = 24.sp,
      fontWeight = FontWeight.Medium,
      letterSpacing = (-0.12).sp,
      color = RavenTheme.colors.title,
    )
    actions()
  }
}

@Composable
internal fun MageIcon(
  @DrawableRes icon: Int,
  contentDescription: String?,
  size: Dp = 24.dp,
  tint: Color = RavenTheme.colors.title,
) {
  Icon(painterResource(icon), contentDescription, Modifier.size(size), tint = tint)
}

@Composable
internal fun IconAction(
  @DrawableRes icon: Int,
  contentDescription: String,
  enabled: Boolean = true,
  tint: Color = RavenTheme.colors.title,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
    MageIcon(icon, contentDescription, tint = if (enabled) tint else RavenTheme.colors.caption)
  }
}

internal fun formatBytes(bytes: Long): String = when {
  bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
  bytes >= 1_000_000 -> "${(bytes / 1e6).toInt()} MB"
  else -> "${(bytes / 1e3).toInt().coerceAtLeast(1)} KB"
}

/**
 * Root of every e-book screen: Raven's background and text color, so text follows light and
 * dark mode like the audiobook screens.
 */
@Composable
internal fun RavenScreen(
  modifier: Modifier = Modifier,
  content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
  androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides RavenTheme.colors.title) {
    androidx.compose.foundation.layout.Column(
      modifier.fillMaxSize().background(RavenTheme.colors.bgMain),
      content = content,
    )
  }
}
