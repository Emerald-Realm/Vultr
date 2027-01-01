package voice.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A short message in the app's own colors. A swipe to the side or the X closes it. */
@Composable
fun RavenSnackbarHost(
  state: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  SnackbarHost(state, modifier) { data ->
    // A new message must not start where the last one was swiped to.
    key(data) { RavenSnackbar(data) }
  }
}

@Composable
private fun RavenSnackbar(data: SnackbarData) {
  val colors = RavenTheme.colors
  SwipeToDismissBox(
    state = rememberSwipeToDismissBoxState(),
    backgroundContent = {},
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    onDismiss = { data.dismiss() },
  ) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = colors.bgModal,
      contentColor = colors.title,
      border = BorderStroke(1.dp, colors.borderAvg),
      shadowElevation = 6.dp,
    ) {
      Row(Modifier.heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp, lineHeight = 19.sp)
        data.visuals.actionLabel?.let { label ->
          TextButton(onClick = data::performAction) { Text(label, color = colors.primary, fontSize = 14.sp) }
        }
        IconButton(onClick = data::dismiss) {
          Icon(painterResource(R.drawable.ic_mage_multiply), "Close", Modifier.size(20.dp), tint = colors.caption)
        }
      }
    }
  }
}
