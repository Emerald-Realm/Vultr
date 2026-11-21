package voice.features.ebook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.data.ebook.Libraries
import voice.core.ui.RavenTheme
import voice.navigation.Destination

/** In "Together" mode, the audiobook home shows the reading shelf above the audiobooks. */
@Composable
fun EbookShelfIfTogether() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val mode by graph.ebookPreferences.libraryMode.collectAsState()
  if (mode != LibraryMode.Together) return
  val documents by remember { graph.ebookRepository.documents(Libraries.EBOOK) }.collectAsState(initial = emptyList())
  if (documents.isEmpty()) return
  Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("E-books", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      TextButton(onClick = { graph.ebookNavigator.goTo(Destination.EbookLibrary) }) { Text("See all") }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      items(documents, key = { it.id }) { document ->
        Column(Modifier.width(84.dp).clickable { graph.ebookNavigator.goTo(Destination.EbookReader(document.id)) }) {
          EbookCover(document, Modifier.fillMaxWidth())
          Text(document.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = RavenTheme.colors.title)
        }
      }
    }
  }
}
