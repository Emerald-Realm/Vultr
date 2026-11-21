package voice.features.ebook

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme

/** Which document types Raven offers when importing books to read. */
@Composable
fun ImportSettingsScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val preferences = graph.ebookPreferences
  val enabled by preferences.enabledFormats.collectAsState()
  Column(
    Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    TextButton(onClick = { graph.ebookNavigator.goBack() }) { Text("‹ Back") }
    Text("Book import", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(4.dp))
    Text(
      "Choose which kinds of files Raven offers when you import a book to read. Turning a type off does not remove books you already added.",
      fontSize = 14.sp,
      color = RavenTheme.colors.caption,
    )
    Spacer(Modifier.height(16.dp))
    DocumentFormat.entries.forEach { format ->
      Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(format.label, color = if (format.supported) RavenTheme.colors.title else RavenTheme.colors.caption)
          if (!format.supported) Text("Not supported yet", fontSize = 12.sp, color = RavenTheme.colors.caption)
        }
        Switch(
          checked = format in enabled,
          enabled = format.supported,
          onCheckedChange = { preferences.setFormatEnabled(format, it) },
        )
      }
    }
  }
}
