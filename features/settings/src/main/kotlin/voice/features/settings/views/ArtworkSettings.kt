package voice.features.settings.views

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import voice.core.ui.RavenSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.ArtworkStyle
import voice.core.ui.BookArtwork
import voice.core.ui.RavenTheme
import voice.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArtworkStyleDialog(
  selected: ArtworkStyle,
  rotateDisc: Boolean,
  onSave: (ArtworkStyle, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var choice by remember { mutableStateOf(selected) }
  var rotate by remember { mutableStateOf(rotateDisc) }
  RavenSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
      Text("Artwork", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 18.sp, color = RavenTheme.colors.title)
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ArtworkStyle.entries.forEach { style ->
          val active = style == choice
          val tint = if (active) RavenTheme.colors.primary else RavenTheme.colors.title
          Column(
            Modifier.weight(1f).selectable(active, role = Role.RadioButton, onClick = { choice = style }),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              modifier = Modifier.fillMaxWidth().height(104.dp),
              shape = RoundedCornerShape(8.dp),
              color = RavenTheme.colors.bgMain,
              border = BorderStroke(if (active) 1.5.dp else .5.dp, if (active) tint else RavenTheme.colors.borderMild),
            ) {
              Box(contentAlignment = Alignment.Center) {
                BookArtwork(Modifier.size(76.dp), style = style, playing = active && rotate) { artwork ->
                  Image(painterResource(UiR.drawable.album_art), null, artwork, contentScale = ContentScale.Crop)
                }
              }
            }
            Text(style.label, color = tint, fontSize = 13.sp)
          }
        }
      }
      // Only a disc can turn, so the switch shows with it.
      AnimatedVisibility(choice == ArtworkStyle.DISC) { RotateRow(rotate) { rotate = it } }
      Button(
        onClick = { onSave(choice, rotate) },
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(12.dp),
      ) { Text("Save Settings") }
    }
  }
}

@Composable
private fun RotateRow(
  enabled: Boolean,
  onToggle: (Boolean) -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = onToggle),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
      Text("Rotate while playing", fontSize = 15.sp, letterSpacing = (-0.075).sp, color = RavenTheme.colors.title)
      Text("The disc spins in the player and stops on pause", fontSize = 12.sp, color = RavenTheme.colors.caption)
    }
    Switch(checked = enabled, onCheckedChange = null)
  }
}
