package voice.features.ebook

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.data.ebook.Libraries
import voice.core.ui.RavenTheme
import voice.navigation.Destination

/** Opened from "My Library". Remembers the choice; audiobooks stay the default. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryChooserSheet(
  current: String,
  onDismiss: () -> Unit,
) {
  val graph = rootGraphAs<EbookGraph>()
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("My Library", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
      val mode by graph.ebookPreferences.libraryMode.collectAsState()
      if (mode == LibraryMode.Together) {
        LibraryOption("All books", "Audiobooks and e-books together", current == TOGETHER) {
          onDismiss()
          if (current != TOGETHER) graph.ebookNavigator.goTo(Destination.CombinedLibrary)
        }
      }
      LibraryOption("Audiobook Library", "Books you listen to", current == Libraries.AUDIOBOOK) {
        graph.ebookPreferences.setLastLibrary(Libraries.AUDIOBOOK)
        onDismiss()
        if (current != Libraries.AUDIOBOOK) graph.ebookNavigator.goTo(Destination.BookOverview)
      }
      LibraryOption("E-book Library", "Books you read", current == Libraries.EBOOK) {
        graph.ebookPreferences.setLastLibrary(Libraries.EBOOK)
        onDismiss()
        if (current != Libraries.EBOOK) graph.ebookNavigator.goTo(Destination.EbookLibrary)
      }
    }
  }
}

@Composable
private fun LibraryOption(
  title: String,
  subtitle: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    color = if (selected) RavenTheme.colors.bgStyle else RavenTheme.colors.bgMain,
    border = BorderStroke(1.dp, if (selected) RavenTheme.colors.primary else RavenTheme.colors.borderMild),
  ) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(title, fontSize = 16.sp, color = RavenTheme.colors.title)
        Text(subtitle, fontSize = 13.sp, color = RavenTheme.colors.caption)
      }
      RadioButton(selected = selected, onClick = onClick)
    }
  }
}
