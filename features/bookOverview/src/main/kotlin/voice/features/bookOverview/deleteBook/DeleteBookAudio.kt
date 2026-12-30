package voice.features.bookOverview.deleteBook

import androidx.documentfile.provider.DocumentFile
import voice.core.data.isAudioFileName

/**
 * Deletes the audio of a book, and each folder that is empty afterwards. A book folder can also
 * hold e-books and other files of the listener (a loose audio file makes all of "Download" one
 * book), so a folder with anything else in it always stays.
 *
 * @return true when the book's file or folder is gone
 */
internal fun DocumentFile.deleteBookAudio(): Boolean {
  if (!isDirectory) return delete()
  val children = listFiles()
  if (children.isEmpty()) return false
  val left = children.count { child ->
    val belongsToBook = child.isDirectory || child.hasAudio()
    !belongsToBook || !child.deleteBookAudio()
  }
  // Listed again, because a file can arrive while the others are deleted.
  return left == 0 && listFiles().isEmpty() && delete()
}

internal fun DocumentFile.hasAudio(): Boolean =
  if (isDirectory) listFiles().any { it.hasAudio() } else name?.let(::isAudioFileName) == true
