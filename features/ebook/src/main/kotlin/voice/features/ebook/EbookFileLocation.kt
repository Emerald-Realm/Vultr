package voice.features.ebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import voice.core.common.rootGraphAs
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme

/** Where the listener's own file is. Raven reads it there and never moves it. */
internal data class EbookFileLocation(
  val path: String,
  val readable: Boolean,
)

/** A path that the listener can follow in a file manager, or null when the provider hides it. */
internal fun readablePath(
  authority: String?,
  documentId: String?,
): String? {
  if (documentId == null) return null
  if (documentId.startsWith("raw:")) return documentId.removePrefix("raw:").replace("/storage/emulated/0/", "Internal storage/")
  if (authority != "com.android.externalstorage.documents") return null
  val path = documentId.substringAfter(':', "").ifEmpty { return null }
  return when (val volume = documentId.substringBefore(':')) {
    "primary" -> "Internal storage/$path"
    "home" -> "Internal storage/Documents/$path"
    else -> "SD card ($volume)/$path"
  }
}

@Composable
internal fun EbookFileLocationDialog(
  document: SourceDocument,
  onDismiss: () -> Unit,
) {
  val repository = remember { rootGraphAs<EbookGraph>() }.ebookRepository
  val location by produceState<EbookFileLocation?>(null, document.id) { value = repository.fileLocation(document) }
  val found = location ?: return
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgModal,
    title = { Text("Book location", color = RavenTheme.colors.title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectionContainer { Text(found.path, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title) }
        Text(
          if (found.readable) {
            "The file is here. Raven reads it from this place."
          } else {
            "Raven cannot open the file here. Put it back in this place, or add its folder again."
          },
          color = RavenTheme.colors.caption,
        )
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}

/** The original name. An EPUB that had another ending, such as "book.zip", gets its true one. */
internal fun epubName(
  original: String?,
  title: String,
): String {
  if (original != null && original.endsWith(".epub", ignoreCase = true)) return original
  val name = original?.substringBeforeLast('.') ?: title
  return name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(100).ifEmpty { "Book" } + ".epub"
}
