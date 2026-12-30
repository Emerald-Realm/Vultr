package voice.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class BookAction(
  val title: String,
  @DrawableRes val icon: Int,
  val destructive: Boolean = false,
  val onClick: () -> Unit,
)

/** Standard book actions, in the order every library's long-press menu uses. */
object BookActions {
  fun read(
    started: Boolean,
    onClick: () -> Unit,
  ) = BookAction(if (started) "Continue Reading" else "Start Reading", R.drawable.ic_mage_book_text, onClick = onClick)

  fun listen(onClick: () -> Unit) = BookAction("Open Audiobook", R.drawable.ic_mage_heaphone, onClick = onClick)

  fun makeAudio(
    hasAudio: Boolean,
    onClick: () -> Unit,
  ) = BookAction(if (hasAudio) "Add Audio Chapters" else "Make Audiobook", R.drawable.ic_mage_sound_waves, onClick = onClick)

  fun markNotStarted(onClick: () -> Unit) = BookAction("Mark as Not Started", R.drawable.ic_mage_book, onClick = onClick)

  fun markCompleted(onClick: () -> Unit) = BookAction("Mark as Completed", R.drawable.ic_mage_check_circle, onClick = onClick)

  fun edit(onClick: () -> Unit) = BookAction("Edit Book", R.drawable.ic_mage_edit, onClick = onClick)

  fun fileLocation(onClick: () -> Unit) = BookAction("View Location", R.drawable.ic_mage_folder, onClick = onClick)

  fun remove(
    title: String,
    onClick: () -> Unit,
  ) = BookAction(title, R.drawable.ic_mage_minus, destructive = true, onClick = onClick)
}

/** The long-press sheet for a book, the same in every library. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookActionsSheet(
  title: String?,
  actions: List<BookAction>,
  onDismiss: () -> Unit,
) {
  RavenSheet(
    onDismissRequest = onDismiss,
    containerColor = RavenTheme.colors.bgModal,
    contentColor = RavenTheme.colors.title,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.navigationBarsPadding()) {
      title?.let {
        Text(
          it,
          Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
          fontWeight = FontWeight.Medium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          color = RavenTheme.colors.title,
        )
      }
      actions.forEach { action ->
        val tint = if (action.destructive) RavenTheme.colors.errorBase else RavenTheme.colors.title
        ListItem(
          colors = ListItemDefaults.colors(containerColor = RavenTheme.colors.bgModal),
          modifier = Modifier.clickable {
            onDismiss()
            action.onClick()
          },
          headlineContent = { Text(action.title, color = tint) },
          leadingContent = { BookActionIcon(action.icon, action.title, action.destructive) },
        )
      }
      Spacer(Modifier.size(24.dp))
    }
  }
}

/** A book action's icon. Destructive actions show a white mark on a red disc, visible in both themes. */
@Composable
fun BookActionIcon(
  @DrawableRes icon: Int,
  contentDescription: String,
  destructive: Boolean,
) {
  if (destructive) {
    Box(Modifier.size(24.dp).background(RavenTheme.colors.errorBase, CircleShape), contentAlignment = Alignment.Center) {
      Icon(painterResource(icon), contentDescription, Modifier.size(16.dp), tint = Color.White)
    }
  } else {
    Icon(painterResource(icon), contentDescription, tint = RavenTheme.colors.title)
  }
}
