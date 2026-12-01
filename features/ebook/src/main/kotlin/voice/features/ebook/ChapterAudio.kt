package voice.features.ebook

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.ebook.SourceDocument
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.core.ui.R as UiR

/** Opens the player at one chapter of the audiobook made from this e-book. */
internal suspend fun playChapterAudio(
  graph: EbookGraph,
  document: SourceDocument,
  index: Int,
) {
  val audio = graph.audiobookConverter.chapterAudio(document, index) ?: return
  val bookId = BookId(graph.audiobookConverter.audiobookFolderUri(document) ?: return)
  graph.ebookCurrentBook.updateData { bookId }
  graph.ebookPlayer.setPosition(0, ChapterId(Uri.fromFile(audio).toString()))
  graph.ebookNavigator.goTo(Destination.Playback(bookId))
  graph.ebookPlayer.play()
}

/**
 * The fixed slot at the end of a chapter row, the same size whether the chapter has audio or
 * not, so icons line up: headphones play the chapter's audio, waves make it.
 */
@Composable
internal fun ChapterAudioSlot(
  hasAudio: Boolean,
  onPlay: () -> Unit,
  onMake: () -> Unit,
) {
  Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
    if (hasAudio) {
      // A chapter with audio can be played, or made again with another voice.
      var menu by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
      IconAction(UiR.drawable.ic_mage_heaphone, "Chapter audio", tint = RavenTheme.colors.primary) { menu = true }
      androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        androidx.compose.material3.DropdownMenuItem(
          text = { androidx.compose.material3.Text("Play audio") },
          leadingIcon = { MageIcon(UiR.drawable.ic_mage_play_circle, null, size = 20.dp) },
          onClick = {
            menu = false
            onPlay()
          },
        )
        androidx.compose.material3.DropdownMenuItem(
          text = { androidx.compose.material3.Text("Make again") },
          leadingIcon = { MageIcon(UiR.drawable.ic_mage_refresh, null, size = 20.dp) },
          onClick = {
            menu = false
            onMake()
          },
        )
      }
    } else {
      IconAction(UiR.drawable.ic_mage_heaphone, "Make audio for this chapter", tint = RavenTheme.colors.caption.copy(alpha = 0.6f), onClick = onMake)
    }
  }
}
