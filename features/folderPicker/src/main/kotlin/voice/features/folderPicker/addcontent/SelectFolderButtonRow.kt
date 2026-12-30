package voice.features.folderPicker.addcontent

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.logging.api.Logger
import voice.core.strings.R
import voice.core.ui.R as UiR
import voice.features.folderPicker.folderPicker.FileTypeSelection

// Android's file picker chooses either files or one folder, never both, so there is a button for each.
// The next page lists every book, and each one can be unticked.
@Composable
internal fun SelectFolderButtonRow(onAdd: (FileTypeSelection, List<Uri>) -> Unit) {
  val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) onAdd(FileTypeSelection.Folder, listOf(uri))
  }
  val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
    if (uris.isNotEmpty()) onAdd(FileTypeSelection.File, uris)
  }
  Column(
    Modifier
      .fillMaxWidth()
      .padding(horizontal = 20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    SelectFolderButton(
      modifier = Modifier.fillMaxWidth(),
      icon = UiR.drawable.ic_mage_folder,
      text = stringResource(id = R.string.select_folder_scan_folder),
      onClick = {
        try {
          folderLauncher.launch(null)
        } catch (e: ActivityNotFoundException) {
          Logger.w(e, "Could not add folder")
        }
      },
    )
    SelectFolderButton(
      modifier = Modifier.fillMaxWidth(),
      icon = UiR.drawable.ic_mage_file,
      text = stringResource(id = R.string.select_folder_add_file),
      onClick = {
        try {
          // Many phones give M4B and Markdown files no useful type, so a filter would grey them out.
          fileLauncher.launch(arrayOf("*/*"))
        } catch (e: ActivityNotFoundException) {
          Logger.w(e, "Could not add files")
        }
      },
    )
  }
}
