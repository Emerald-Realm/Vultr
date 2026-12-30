package voice.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** How far the page behind a tall sheet has moved back: 0 is not at all and 1 is fully. */
@Stable
class SheetBackdrop {
  private val sheets = mutableStateMapOf<Any, Float>()
  val depth: Float get() = sheets.values.maxOrNull() ?: 0f

  internal fun set(
    sheet: Any,
    depth: Float,
  ) {
    sheets[sheet] = depth
  }

  internal fun remove(sheet: Any) {
    sheets.remove(sheet)
  }
}

val LocalSheetBackdrop = staticCompositionLocalOf { SheetBackdrop() }

/** The page and the sheet have the same corners, so their edges run side by side. */
private val SheetCorner = 20.dp

/** The part of the page behind that shows above a tall sheet, as on iPhone. */
private val SheetGap = 10.dp
private const val TALL = 0.72f

/** The page behind a tall sheet: it becomes a smaller card, and its top edge shows above the sheet. */
@Composable
fun Modifier.sheetBackdrop(backdrop: SheetBackdrop): Modifier {
  val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
  // Lighter than the page in dark mode and darker in light mode, so the edge is always visible.
  val tint = if (RavenTheme.colors.isDark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.1f)
  return background(if (backdrop.depth > 0f) Color.Black else RavenTheme.colors.bgMain)
    .graphicsLayer {
      val depth = backdrop.depth
      if (depth > 0f) {
        val scale = 1f - 0.08f * depth
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0.5f, 0f)
        translationY = top.toPx() * depth
        shape = RoundedCornerShape(topStart = SheetCorner * depth, topEnd = SheetCorner * depth)
        clip = true
      }
    }
    .drawWithContent {
      drawContent()
      if (backdrop.depth > 0f) drawRect(tint, alpha = backdrop.depth)
    }
}

/**
 * Raven's bottom sheet. It never reaches the top of the screen. When it is tall, the page behind
 * moves back and stays visible above it, like a sheet on iPhone. [tall] opens it at full height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RavenSheet(
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  tall: Boolean = false,
  containerColor: Color = RavenTheme.colors.bgMain,
  contentColor: Color = RavenTheme.colors.title,
  content: @Composable ColumnScope.() -> Unit,
) {
  val backdrop = LocalSheetBackdrop.current
  val sheet = remember { Any() }
  val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + SheetGap
  val topPx = with(LocalDensity.current) { top.toPx() }
  val screen = LocalWindowInfo.current.containerSize.height
  var height by remember { mutableIntStateOf(0) }
  val covers = height > screen * TALL

  DisposableEffect(sheet) { onDispose { backdrop.remove(sheet) } }
  LaunchedEffect(sheetState, covers, screen) {
    // The page follows the sheet, also while a finger drags the sheet down.
    snapshotFlow {
      val offset = runCatching { sheetState.requireOffset() }.getOrNull()
      if (!covers || offset == null) 0f else ((screen - topPx - offset) / height).coerceIn(0f, 1f)
    }.collect { backdrop.set(sheet, it) }
  }

  ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    modifier = modifier.padding(top = top),
    sheetState = sheetState,
    shape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner),
    containerColor = if (covers && RavenTheme.colors.isDark && containerColor == RavenTheme.colors.bgMain) RavenTheme.colors.bgInactive else containerColor,
    contentColor = contentColor,
    // The sheet already starts below the status bar.
    contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) },
    scrimColor = Color.Black.copy(alpha = if (covers) 0.12f else 0.36f),
    dragHandle = {
      Box(Modifier.padding(top = 6.dp, bottom = 14.dp).size(width = 36.dp, height = 5.dp).background(RavenTheme.colors.borderStrong, CircleShape))
    },
    properties = ModalBottomSheetProperties(
      isAppearanceLightStatusBars = !RavenTheme.colors.isDark,
      isAppearanceLightNavigationBars = !RavenTheme.colors.isDark,
    ),
  ) {
    val pageBack by remember(backdrop) { derivedStateOf { backdrop.depth > 0.5f } }
    // The area above a tall sheet is black, so the clock must be white there. The sheet's own
    // properties apply only when it opens, before its height is known.
    val view = LocalView.current
    val darkClock = !pageBack && !RavenTheme.colors.isDark
    SideEffect {
      generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window?.let {
        WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = darkClock
      }
    }
    Column(Modifier.then(if (tall) Modifier.fillMaxHeight() else Modifier).onSizeChanged { height = it.height }, content = content)
  }
}
