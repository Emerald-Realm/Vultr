package voice.core.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable

/**
 * Top bars stay the page colour, also after content scrolls under them. Material's default
 * scrolled colour is surfaceContainer, which Raven uses for sheets, so it showed a grey band.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ravenTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
  containerColor = RavenTheme.colors.bgMain,
  scrolledContainerColor = RavenTheme.colors.bgMain,
)
