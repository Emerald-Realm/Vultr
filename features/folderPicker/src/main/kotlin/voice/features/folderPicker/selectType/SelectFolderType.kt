package voice.features.folderPicker.selectType

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.navigation.Origin
import voice.core.strings.R as StringsR

@ContributesTo(AppScope::class)
interface SelectFolderTypeGraph {
  val selectFolderTypeViewModelFactory: SelectFolderTypeViewModel.Factory
}

@ContributesTo(AppScope::class)
interface SelectFolderTypeProvider {

  @Provides
  @IntoSet
  fun selectFolderTypeNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.SelectFolderType> { key ->
    NavEntry(key) {
      SelectFolderType(
        uri = key.uri,
        origin = key.origin,
      )
    }
  }
}

@Composable
fun SelectFolderType(
  uri: Uri,
  origin: Origin,
) {
  val context = LocalContext.current
  val viewModel = retain(uri.toString(), origin.name) {
    rootGraphAs<SelectFolderTypeGraph>().selectFolderTypeViewModelFactory
      .create(
        uri = uri,
        origin = origin,
        documentFile = DocumentFile.fromTreeUri(context, uri)!!,
      )
  }
  SelectFolderType(
    viewState = viewModel.viewState(),
    onFolderModeSelect = viewModel::setFolderMode,
    onAddClick = viewModel::add,
    onBackClick = viewModel::onCloseClick,
  )
}

@Composable
private fun SelectFolderType(
  viewState: SelectFolderTypeViewState,
  onFolderModeSelect: (FolderMode) -> Unit,
  onAddClick: () -> Unit,
  onBackClick: () -> Unit,
) {
  val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    bottomBar = {
      if (viewState.addButtonVisible) {
        Button(
          onClick = onAddClick,
          modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .height(48.dp),
          shape = RoundedCornerShape(12.dp),
        ) {
          Text(text = stringResource(id = StringsR.string.add))
        }
      }
    },
    topBar = {
      AppBar(scrollBehavior, onBackClick)
    },
  ) { contentPadding ->
    Content(
      contentPadding = contentPadding,
      onFolderModeSelect = onFolderModeSelect,
      viewState = viewState,
    )
  }
}

@Composable
private fun Content(
  contentPadding: PaddingValues,
  viewState: SelectFolderTypeViewState,
  onFolderModeSelect: (FolderMode) -> Unit,
) {
  LazyVerticalGrid(
    columns = GridCells.Adaptive(150.dp),
    contentPadding = contentPadding,
    modifier = Modifier.fillMaxSize(),
  ) {
    item(
      key = "ravenLogo",
      span = { GridItemSpan(maxLineSpan) },
    ) {
      // Grid items get exact full-width constraints; wrap so the circle stays 44×44 and left-aligned.
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 16.dp, top = 8.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        Surface(
          modifier = Modifier.size(44.dp),
          shape = CircleShape,
          color = RavenTheme.colors.primaryFaint,
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              // Preserve the logo's 154:185 portrait aspect ratio so it isn't squashed into a square.
              modifier = Modifier.size(width = 20.dp, height = 24.dp),
              painter = painterResource(id = voice.core.ui.R.drawable.ic_raven_logo),
              contentDescription = null,
              tint = RavenTheme.colors.primary,
            )
          }
        }
      }
    }
    item(
      key = "header",
      span = { GridItemSpan(maxLineSpan) },
    ) {
      Column {
        Text(
          modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 36.dp),
          text = stringResource(id = StringsR.string.folder_type_title),
          style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.size(36.dp))
        FolderModeSelectionCard(
          onFolderModeSelect = onFolderModeSelect,
          selectedFolderMode = viewState.selectedFolderMode,
        )
      }
    }
    item(
      key = "folderStructureExplanation",
      span = { GridItemSpan(maxLineSpan) },
    ) {
      Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Text(
          modifier = Modifier.padding(top = 24.dp),
          text = stringResource(id = StringsR.string.folder_type_book_example_header),
          style = MaterialTheme.typography.titleMedium,
        )
      }
    }
    if (viewState.loading) {
      item(
        key = "loading",
        span = { GridItemSpan(maxLineSpan) },
      ) {
        Box(Modifier.padding(top = 24.dp)) {
          CircularProgressIndicator(
            Modifier
              .size(48.dp)
              .align(Alignment.Center),
          )
        }
      }
    } else {
      if (viewState.noBooksDetected) {
        item(
          key = "noBooksDetected",
          span = { GridItemSpan(maxLineSpan) },
        ) {
          Text(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            text = stringResource(
              id = StringsR.string.folder_type_no_books,
              viewState.folderName,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
        }
      } else {
        item(span = { GridItemSpan(maxLineSpan) }) {
          Spacer(modifier = Modifier.size(16.dp))
        }
        // Detected books are shown one per row (full-width list), not a grid.
        items(
          items = viewState.books,
          span = { GridItemSpan(maxLineSpan) },
        ) { book ->
          FolderModeBook(
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, end = 8.dp, start = 8.dp),
            book = book,
          )
        }
        item { Spacer(modifier = Modifier.size(24.dp)) }
      }
    }
  }
}

@Composable
private fun AppBar(
  scrollBehavior: TopAppBarScrollBehavior,
  onBackClick: () -> Unit,
) {
  TopAppBar(
    colors = voice.core.ui.ravenTopAppBarColors(),
    scrollBehavior = scrollBehavior,
    navigationIcon = {
      IconButton(onClick = onBackClick) {
        Icon(
          painter = painterResource(id = voice.core.ui.R.drawable.ic_mage_arrow_left),
          contentDescription = stringResource(id = StringsR.string.close),
        )
      }
    },
    title = {},
  )
}

@Preview
@Composable
private fun SelectFolderTypePreview() {
  SelectFolderType(
    onBackClick = {},
    onFolderModeSelect = {},
    viewState = SelectFolderTypeViewState(
      folderName = "Audiobooks",
      books = listOf(
        SelectFolderTypeViewState.Book("Cats", 42),
        SelectFolderTypeViewState.Book("Dogs", 12),
      ),
      selectedFolderMode = FolderMode.SingleBook,
      noBooksDetected = false,
      loading = false,
      addButtonVisible = true,
    ),
    onAddClick = {},
  )
}
