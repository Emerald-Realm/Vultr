package voice.features.ebook

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme

/** The two guide pages, shared by onboarding and the one-time "What's new" sheet. */
enum class LibrariesGuidePage { ListenAndRead, SwitchLibraries }

@Composable
fun LibrariesGuideContent(
  page: LibrariesGuidePage,
  modifier: Modifier = Modifier,
) {
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    when (page) {
      LibrariesGuidePage.ListenAndRead -> {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          IllustrationCard("🎧", "Audiobooks", "Listen", Modifier.weight(1f))
          IllustrationCard("📖", "E-books", "Read", Modifier.weight(1f))
        }
        GuideTitle("Listen and read")
        GuideText(
          "Raven now has an E-book Library next to your audiobooks. Import EPUB, PDF, Word, text, and Markdown books, read them with your own font and spacing, or let a voice on your phone turn them into audiobooks.",
        )
      }
      LibrariesGuidePage.SwitchLibraries -> {
        SwitchIllustration()
        GuideTitle("Switch libraries")
        GuideText("Tap the library name at the top to switch between audiobooks, e-books, or all books.")
        GuideText("To choose which library opens first, or to keep both together, go to Settings › Libraries.")
      }
    }
  }
}

@Composable
private fun GuideTitle(text: String) {
  Text(text, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground)
}

@Composable
private fun GuideText(text: String) {
  Text(text, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun IllustrationCard(
  emoji: String,
  title: String,
  action: String,
  modifier: Modifier,
) {
  Surface(
    modifier = modifier.height(150.dp),
    shape = RoundedCornerShape(16.dp),
    color = RavenTheme.colors.bgStyle,
    border = BorderStroke(1.dp, RavenTheme.colors.borderMild),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
      Text(emoji, fontSize = 40.sp)
      Column {
        Text(title, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
        Text(action, fontSize = 13.sp, color = RavenTheme.colors.caption)
      }
    }
  }
}

/** A small drawing of the "My Library" header and the chooser it opens. */
@Composable
private fun SwitchIllustration() {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = RavenTheme.colors.bgSecondary,
    border = BorderStroke(1.dp, RavenTheme.colors.borderMild),
  ) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Audiobook Library", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
        MageIcon(voice.core.ui.R.drawable.ic_mage_chevron_down, null, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(10.dp).clip(CircleShape).background(RavenTheme.colors.primary))
        Text("  tap here", fontSize = 12.sp, color = RavenTheme.colors.primary)
      }
      ChoiceRow("Audiobook Library", selected = true)
      ChoiceRow("E-book Library", selected = false)
    }
  }
}

@Composable
private fun ChoiceRow(
  label: String,
  selected: Boolean,
) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = if (selected) RavenTheme.colors.bgStyle else RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, if (selected) RavenTheme.colors.primary else RavenTheme.colors.borderMild),
  ) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(label, Modifier.weight(1f), fontSize = 14.sp, color = RavenTheme.colors.title)
      Box(
        Modifier
          .size(14.dp)
          .clip(CircleShape)
          .background(if (selected) RavenTheme.colors.primary else RavenTheme.colors.borderAvg),
      )
    }
  }
}

/** Shown once to people who used Raven before e-books existed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibrariesWhatsNewSheet() {
  val preferences = remember { rootGraphAs<EbookGraph>().ebookPreferences }
  val seen by preferences.librariesGuideSeen.collectAsState()
  if (seen) return
  val pager = rememberPagerState { LibrariesGuidePage.entries.size }
  val scope = rememberCoroutineScope()
  ModalBottomSheet(
    onDismissRequest = { preferences.markLibrariesGuideSeen() },
    containerColor = RavenTheme.colors.bgMain,
    contentColor = RavenTheme.colors.title,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
      Text("What's new", fontSize = 13.sp, color = RavenTheme.colors.primary)
      HorizontalPager(pager) { page -> LibrariesGuideContent(LibrariesGuidePage.entries[page], Modifier.padding(vertical = 12.dp)) }
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { preferences.markLibrariesGuideSeen() }) { Text("Skip") }
        Spacer(Modifier.weight(1f))
        val last = pager.currentPage == LibrariesGuidePage.entries.lastIndex
        Button(onClick = {
          if (last) preferences.markLibrariesGuideSeen() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }) { Text(if (last) "Got it" else "Next") }
      }
    }
  }
}
