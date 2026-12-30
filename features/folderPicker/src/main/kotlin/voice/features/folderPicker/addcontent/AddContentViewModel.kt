package voice.features.folderPicker.addcontent

import android.net.Uri
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import voice.features.folderPicker.folderPicker.FileTypeSelection
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

@AssistedInject
class AddContentViewModel(
  private val navigator: Navigator,
  @Assisted
  private val origin: Origin,
) {

  internal fun add(
    uris: List<Uri>,
    type: FileTypeSelection,
  ) {
    val addresses = uris.map { it.toString() }
    navigator.goTo(
      Destination.ImportBooks(
        folders = if (type == FileTypeSelection.Folder) addresses else emptyList(),
        files = if (type == FileTypeSelection.File) addresses else emptyList(),
        onlyNew = false,
        // The scan finds audiobooks and e-books together, so onboarding needs no second folder step.
        next = if (origin == Origin.Onboarding) Destination.ImportNext.FinishOnboarding else Destination.ImportNext.Library,
      ),
    )
  }

  internal fun back() {
    navigator.goBack()
  }

  @AssistedFactory
  interface Factory {
    fun create(origin: Origin): AddContentViewModel
  }
}
