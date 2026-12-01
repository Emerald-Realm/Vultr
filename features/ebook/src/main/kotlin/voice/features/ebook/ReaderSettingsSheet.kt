package voice.features.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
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
    contentColor = RavenTheme.colors.title,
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
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Only for this book", color = RavenTheme.colors.title)
        }
        Switch(checked = state.bookOnly, onCheckedChange = { onChange(settings, it) })
      }

      Label("Theme")
      ThemeSwatches(settings.theme) { theme -> update { it.copy(theme = theme) } }

      if (reflowable) {
        Label("Font")
        FontSamples(settings.fontFamily) { font -> update { it.copy(fontFamily = font) } }
        SliderRow("Font size", "${settings.fontSizeSp}", settings.fontSizeSp.toFloat(), 12f..36f) { value -> update { it.copy(fontSizeSp = value.roundToInt()) } }
        SliderRow("Line height", "%.1f".format(settings.lineHeight), settings.lineHeight, 1f..2.4f) { value -> update { it.copy(lineHeight = (value * 10).roundToInt() / 10f) } }
        SliderRow("Paragraph spacing", "%.1f".format(settings.paragraphSpacingEm), settings.paragraphSpacingEm, 0f..2f) { value ->
          update { it.copy(paragraphSpacingEm = (value * 10).roundToInt() / 10f) }
        }
        SliderRow("Horizontal padding", "${settings.horizontalPaddingDp}", settings.horizontalPaddingDp.toFloat(), 0f..72f) { value ->
          update { it.copy(horizontalPaddingDp = value.roundToInt()) }
        }
        SliderRow("Vertical padding", "${settings.verticalPaddingDp}", settings.verticalPaddingDp.toFloat(), 0f..96f) { value ->
          update { it.copy(verticalPaddingDp = value.roundToInt()) }
        }
        Label("Alignment")
        Chips(ReaderAlignment.entries, settings.alignment, { it.label }) { alignment -> update { it.copy(alignment = alignment) } }
        Label("Layout")
        Chips(ReaderLayout.entries, settings.layout, { it.label }) { layout -> update { it.copy(layout = layout) } }
      } else {
        Text(
          "Switch to Text mode to change type and spacing.",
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

/** Each theme as it looks: its page color with "Aa" in its text color. */
@Composable
private fun ThemeSwatches(
  selected: ReaderTheme,
  onSelect: (ReaderTheme) -> Unit,
) {
  val dark = RavenTheme.colors.isDark
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    ReaderTheme.entries.forEach { theme ->
      val shown = if (theme == ReaderTheme.System) (if (dark) ReaderTheme.Dark else ReaderTheme.Light) else theme
      val active = theme == selected
      Column(
        Modifier.weight(1f).clickable { onSelect(theme) },
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        androidx.compose.foundation.layout.Box(
          Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .background(Color(android.graphics.Color.parseColor(shown.background)))
            .border(
              if (active) 2.dp else 1.dp,
              if (active) RavenTheme.colors.primary else RavenTheme.colors.borderAvg,
              androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            ),
          contentAlignment = Alignment.Center,
        ) {
          Text("Aa", color = Color(android.graphics.Color.parseColor(shown.text)), fontSize = 16.sp, fontFamily = FontFamily.Serif)
        }
        Text(theme.label, Modifier.padding(top = 4.dp), fontSize = 11.sp, color = if (active) RavenTheme.colors.primary else RavenTheme.colors.caption)
      }
    }
  }
}

/** Each font written in itself. */
@Composable
private fun FontSamples(
  selected: ReaderFont,
  onSelect: (ReaderFont) -> Unit,
) {
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    ReaderFont.entries.forEach { font ->
      val active = font == selected
      Column(
        Modifier
          .weight(1f)
          .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
          .border(
            if (active) 2.dp else 1.dp,
            if (active) RavenTheme.colors.primary else RavenTheme.colors.borderAvg,
            androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
          )
          .clickable { onSelect(font) }
          .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        val family = when (font) {
          ReaderFont.Serif -> FontFamily.Serif
          ReaderFont.Sans -> FontFamily.SansSerif
          ReaderFont.Mono -> FontFamily.Monospace
          ReaderFont.Original -> FontFamily.Default
        }
        Text("Aa", fontFamily = family, fontSize = 20.sp, color = RavenTheme.colors.title)
        Text(font.label, fontFamily = family, fontSize = 11.sp, color = if (active) RavenTheme.colors.primary else RavenTheme.colors.caption, maxLines = 1)
      }
    }
  }
}
