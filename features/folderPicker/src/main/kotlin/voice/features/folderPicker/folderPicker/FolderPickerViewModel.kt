package voice.features.folderPicker.folderPicker

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import voice.core.data.folders.AudiobookFolders
import voice.core.documentfile.nameWithoutExtension
import voice.features.ebook.EbookPreferences
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

@Inject
class FolderPickerViewModel(
  private val audiobookFolders: AudiobookFolders,
  private val ebookPreferences: EbookPreferences,
  private val navigator: Navigator,
) {

  @Composable
  fun viewState(): FolderPickerViewState {
    val folders: List<FolderPickerViewState.Item> by remember {
      items()
    }.collectAsState(initial = emptyList())
    return FolderPickerViewState(folders)
  }

  // Generated audiobooks live in an app folder that the listener did not choose.
  private fun items(): Flow<List<FolderPickerViewState.Item>> {
    return combine(audiobookFolders.all(), ebookPreferences.importedFolderFlow) { folders, ebookFolders ->
      withContext(Dispatchers.IO) {
        val audio = folders.flatMap { (folderType, folders) ->
          folders.filter { it.uri.scheme != "file" }.map { (documentFile, uri) ->
            FolderPickerViewState.Item(
              name = documentFile.nameWithoutExtension(),
              id = uri,
              folderType = folderType,
              hasEbooks = uri.toString() in ebookFolders,
            )
          }
        }
        val known = audio.map { it.id.toString() }.toSet()
        val ebooksOnly = ebookFolders.filter { it !in known }.map { uri ->
          FolderPickerViewState.Item(name = folderName(Uri.parse(uri)), id = Uri.parse(uri), folderType = null, hasEbooks = true)
        }
        (audio + ebooksOnly).sortedDescending()
      }
    }
  }

  private fun folderName(uri: Uri): String = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
    ?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null }
    ?: "Folder"

  internal fun onCloseClick() {
    navigator.goBack()
  }

  internal fun add() {
    navigator.goTo(
      Destination.AddContent(
        Origin.Default,
      ),
    )
  }

  /** Looks through every folder again, for audiobooks and e-books that are not imported yet. */
  internal fun checkForNewBooks(items: List<FolderPickerViewState.Item>) {
    val folders = items.filter { it.folderType != voice.core.data.folders.FolderType.SingleFile }.map { it.id.toString() }
    if (folders.isEmpty()) return
    navigator.goTo(Destination.ImportBooks(folders, onlyNew = true, next = Destination.ImportNext.Library))
  }

  fun removeFolder(item: FolderPickerViewState.Item) {
    // E-books from this folder stay in the library, and Raven reads them from there.
    item.folderType?.let { audiobookFolders.remove(item.id, it, keepReadAccess = item.hasEbooks) }
    if (item.hasEbooks) ebookPreferences.removeImportedFolder(item.id.toString())
  }
}
