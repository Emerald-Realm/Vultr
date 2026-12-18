package voice.features.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.ui.RavenTheme
import kotlin.math.roundToInt

/**
 * Reading settings, simple first: theme, text size, font, layout and read-along. Fine spacing
 * and margins sit under "More options". For a fixed-layout PDF page, Raven hides the controls
 * that cannot change the page, instead of pretending to reflow it.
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
  var more by rememberSaveable { mutableStateOf(false) }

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
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Display", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (settings != ReadingSettings()) {
          TextButton(onClick = { onChange(ReadingSettings(), state.bookOnly) }) { Text("Reset") }
        }
      }

      ThemeSwatches(settings.theme) { theme -> update { it.copy(theme = theme) } }

      if (reflowable) {
        Label("Text size")
        TextSizeStepper(settings.fontSizeSp) { size -> update { it.copy(fontSizeSp = size) } }
        Label("Font")
        FontSamples(settings.fontFamily) { font -> update { it.copy(fontFamily = font) } }
        Label("Page turning")
        Segmented(ReaderLayout.entries, settings.layout, { if (it == ReaderLayout.Scroll) "Scroll" else "Pages" }) { layout -> update { it.copy(layout = layout) } }

        Label("Read-along")
        Segmented(ReadAlongHighlight.entries, settings.highlight, { "Mark by ${it.label.lowercase()}" }) { mark -> update { it.copy(highlight = mark) } }
        SwitchRow(
          "Audio follows my page turns",
          "When you turn to another chapter, the audio goes there too.",
          settings.audioFollowsPages,
        ) { follow -> update { it.copy(audioFollowsPages = follow) } }

        Row(
          Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(10.dp)).clickable { more = !more }.padding(vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("More options", Modifier.weight(1f), color = RavenTheme.colors.title)
          MageIcon(if (more) voice.core.ui.R.drawable.ic_mage_chevron_up else voice.core.ui.R.drawable.ic_mage_chevron_down, null, size = 20.dp)
        }
        AnimatedVisibility(more) {
          Column {
            SliderRow("Line height", "%.1f".format(settings.lineHeight), settings.lineHeight, 1f..2.4f) { value -> update { it.copy(lineHeight = (value * 10).roundToInt() / 10f) } }
            SliderRow("Paragraph spacing", "%.1f".format(settings.paragraphSpacingEm), settings.paragraphSpacingEm, 0f..2f) { value ->
              update { it.copy(paragraphSpacingEm = (value * 10).roundToInt() / 10f) }
            }
            SliderRow("Side margins", "${settings.horizontalPaddingDp}", settings.horizontalPaddingDp.toFloat(), 0f..72f) { value ->
              update { it.copy(horizontalPaddingDp = value.roundToInt()) }
            }
            SliderRow("Top and bottom margins", "${settings.verticalPaddingDp}", settings.verticalPaddingDp.toFloat(), 0f..96f) { value ->
              update { it.copy(verticalPaddingDp = value.roundToInt()) }
            }
            Label("Alignment")
            Segmented(ReaderAlignment.entries, settings.alignment, { it.label }) { alignment -> update { it.copy(alignment = alignment) } }
            SwitchRow("Only for this book", "Other books keep your usual settings.", state.bookOnly) { onChange(settings, it) }
          }
        }
      } else {
        SwitchRow("Only for this book", "Other books keep your usual settings.", state.bookOnly) { onChange(settings, it) }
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
private fun TextSizeStepper(
  size: Int,
  onChange: (Int) -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(RavenTheme.colors.bgSecondary),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.weight(1f).clickable(enabled = size > 12) { onChange((size - 1).coerceAtLeast(12)) }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
      Text("A", fontSize = 14.sp, fontFamily = FontFamily.Serif, color = if (size > 12) RavenTheme.colors.title else RavenTheme.colors.caption)
    }
    Text("$size", Modifier.padding(horizontal = 12.dp), fontSize = 15.sp, color = RavenTheme.colors.caption)
    Box(Modifier.weight(1f).clickable(enabled = size < 36) { onChange((size + 1).coerceAtMost(36)) }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
      Text("A", fontSize = 22.sp, fontFamily = FontFamily.Serif, color = if (size < 36) RavenTheme.colors.title else RavenTheme.colors.caption)
    }
  }
}

/** One row of equal buttons, the chosen one filled. */
@Composable
private fun <T> Segmented(
  options: List<T>,
  selected: T,
  label: (T) -> String,
  onSelect: (T) -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(RavenTheme.colors.bgSecondary).padding(4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    options.forEach { option ->
      val active = option == selected
      Box(
        Modifier
          .weight(1f)
          .clip(RoundedCornerShape(9.dp))
          .background(if (active) RavenTheme.colors.bgMain else Color.Transparent)
          .clickable { onSelect(option) }
          .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(label(option), fontSize = 13.sp, color = if (active) RavenTheme.colors.title else RavenTheme.colors.caption, maxLines = 1)
      }
    }
  }
}

@Composable
private fun SwitchRow(
  title: String,
  detail: String,
  checked: Boolean,
  onChange: (Boolean) -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, fontSize = 14.sp, color = RavenTheme.colors.title)
      Text(detail, fontSize = 12.sp, color = RavenTheme.colors.caption)
    }
    Switch(checked = checked, onCheckedChange = onChange)
  }
}

@Composable
private fun Label(text: String) {
  Text(text, Modifier.padding(top = 16.dp, bottom = 4.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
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
