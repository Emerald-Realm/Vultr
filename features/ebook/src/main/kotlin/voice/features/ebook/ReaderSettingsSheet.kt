package voice.features.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.ui.RavenTheme
import kotlin.math.roundToInt

/**
 * Typography and layout controls. For a fixed-layout PDF page, Raven hides the controls that
 * cannot change the page, instead of pretending to reflow it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSettingsSheet(
  state: SettingsState,
  reflowable: Boolean,
  onChange: (ReadingSettings, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val settings = state.effective
  fun update(transform: (ReadingSettings) -> ReadingSettings) = onChange(transform(settings), state.bookOnly)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
    ) {
      Text("Reading settings", style = MaterialTheme.typography.titleLarge)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Only for this book", color = RavenTheme.colors.title)
          Text(
            if (state.bookOnly) "Other books keep your default settings." else "Changes apply to every book that has no own settings.",
            fontSize = 12.sp,
            color = RavenTheme.colors.caption,
          )
        }
        Switch(checked = state.bookOnly, onCheckedChange = { onChange(settings, it) })
      }

      Label("Theme")
      Chips(ReaderTheme.entries, settings.theme, { it.label }) { theme -> update { it.copy(theme = theme) } }

      if (reflowable) {
        Label("Font")
        Chips(ReaderFont.entries, settings.fontFamily, { it.label }) { font -> update { it.copy(fontFamily = font) } }
        SliderRow("Font size", "${settings.fontSizeSp}", settings.fontSizeSp.toFloat(), 12f..36f) { value -> update { it.copy(fontSizeSp = value.roundToInt()) } }
        SliderRow("Line height", "%.1f".format(settings.lineHeight), settings.lineHeight, 1f..2.4f) { value -> update { it.copy(lineHeight = (value * 10).roundToInt() / 10f) } }
        SliderRow("Paragraph spacing", "%.1f".format(settings.paragraphSpacingEm), settings.paragraphSpacingEm, 0f..2f) { value ->
          update { it.copy(paragraphSpacingEm = (value * 10).roundToInt() / 10f) }
        }
        SliderRow("Left margin", "${settings.marginLeftDp}", settings.marginLeftDp.toFloat(), 0f..72f) { value -> update { it.copy(marginLeftDp = value.roundToInt()) } }
        SliderRow("Right margin", "${settings.marginRightDp}", settings.marginRightDp.toFloat(), 0f..72f) { value -> update { it.copy(marginRightDp = value.roundToInt()) } }
        SliderRow("Top margin", "${settings.marginTopDp}", settings.marginTopDp.toFloat(), 0f..96f) { value -> update { it.copy(marginTopDp = value.roundToInt()) } }
        SliderRow("Bottom margin", "${settings.marginBottomDp}", settings.marginBottomDp.toFloat(), 0f..96f) { value -> update { it.copy(marginBottomDp = value.roundToInt()) } }
        Label("Alignment")
        Chips(ReaderAlignment.entries, settings.alignment, { it.label }) { alignment -> update { it.copy(alignment = alignment) } }
        Label("Layout")
        Chips(ReaderLayout.entries, settings.layout, { it.label }) { layout -> update { it.copy(layout = layout) } }
      } else {
        Text(
          "A PDF page has a fixed layout. Switch to Text mode to change the font, spacing, and margins.",
          Modifier.padding(top = 12.dp),
          fontSize = 13.sp,
          color = RavenTheme.colors.caption,
        )
      }
    }
  }
}

@Composable
private fun Label(text: String) {
  Text(text, Modifier.padding(top = 16.dp, bottom = 4.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(
  options: List<T>,
  selected: T,
  label: (T) -> String,
  onSelect: (T) -> Unit,
) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { option ->
      FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
    }
  }
}

@Composable
private fun SliderRow(
  label: String,
  value: String,
  current: Float,
  range: ClosedFloatingPointRange<Float>,
  onChange: (Float) -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), fontSize = 13.sp, color = RavenTheme.colors.caption)
    Text(value, fontSize = 13.sp, color = RavenTheme.colors.title)
  }
  Slider(value = current, onValueChange = onChange, valueRange = range)
}
