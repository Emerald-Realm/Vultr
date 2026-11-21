package voice.features.bookOverview.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import voice.core.data.*
import voice.core.ui.DesignIcon
import voice.core.ui.RavenTheme
import voice.features.bookOverview.overview.BookOverviewItemViewState
import voice.core.ui.R as UiR

@Composable
internal fun DefaultLibraryHeader(
    prefs: InterfacePreferences,
    onSort: (LibrarySort, Boolean) -> Unit,
    onProfile: () -> Unit,
    level: Int,
    badge: voice.core.data.listening.ListeningAchievement,
    badgeEarned: Boolean,
) {
    var sorting by remember { mutableStateOf(false) }
    var choosingLibrary by remember { mutableStateOf(false) }
    if (choosingLibrary) {
        voice.features.ebook.LibraryChooserSheet(voice.core.data.ebook.Libraries.AUDIOBOOK) { choosingLibrary = false }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(onClickLabel = "Choose library") { choosingLibrary = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("My Library", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(UiR.drawable.ic_mage_chevron_down), null, Modifier.size(20.dp), tint = RavenTheme.colors.title)
        }
        IconButton(onClick = { sorting = true }, modifier = Modifier.size(40.dp)) {
            DesignIcon("library_fluent_arrow_sort24_regular", "Sort", Modifier.size(24.dp), RavenTheme.colors.title)
        }
        Surface(onClick = onProfile, shape = RoundedCornerShape(20.dp), color = if (badgeEarned) voice.core.ui.badgeColor(badge) else RavenTheme.colors.support) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Lvl $level", color = Color.White, fontSize = 12.sp)
                voice.core.ui.BadgeImage(badge, Modifier.size(16.dp), earned = badgeEarned)
            }
        }
    }
    if (sorting) {
        var sort by remember { mutableStateOf(prefs.sort) }
        var descending by remember { mutableStateOf(prefs.descending) }
        ModalBottomSheet(onDismissRequest = {
            sorting = false
        }, containerColor = RavenTheme.colors.bgMain, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(
                Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Text(
                    "Sort",
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = RavenTheme.colors.title,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(false to "Ascending", true to "Descending").forEach { (value, label) ->
                        val active = descending == value
                        Surface(
                            onClick = {
                                descending = value
                            },
                            modifier =
                                Modifier.weight(
                                    1f,
                                ),
                            shape =
                                RoundedCornerShape(
                                    999.dp,
                                ),
                            color = if (active) RavenTheme.colors.primary else RavenTheme.colors.bgStyle,
                        ) {
                            Row(
                                Modifier.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            ) {
                                DesignIcon(
                                    if (value) "sort_modal_mage_caret_down_fill" else "sort_modal_mage_caret_up_fill",
                                    null,
                                    Modifier.size(20.dp),
                                    if (active) Color.White else RavenTheme.colors.title,
                                )
                                Text(label, color = if (active) Color.White else RavenTheme.colors.title, fontSize = 14.sp)
                            }
                        }
                    }
                }
                Column {
                    val options =
                        listOf(
                            Triple("Author", LibrarySort.AUTHOR, null),
                            Triple("Book title", LibrarySort.TITLE, null),
                            Triple("Recent first", LibrarySort.ADDED, true),
                            Triple("Oldest first", LibrarySort.ADDED, false),
                            Triple("Publishing date", LibrarySort.PUBLISHED, null),
                        )
                    options.forEach { (label, value, direction) ->
                        val active = sort == value && (direction == null || descending == direction)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(active, role = Role.RadioButton, onClick = {
                                    sort = value
                                    direction?.let {
                                        descending =
                                            it
                                    }
                                })
                                .heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(
                                active,
                                null,
                                colors =
                                    RadioButtonDefaults.colors(
                                        selectedColor = RavenTheme.colors.primary,
                                        unselectedColor = RavenTheme.colors.caption,
                                    ),
                            )
                            Text(label, color = if (active) RavenTheme.colors.primary else RavenTheme.colors.title, fontSize = 16.sp)
                        }
                    }
                }
                Button(onClick = {
                    onSort(sort, descending)
                    sorting = false
                }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp)) { Text("Save Settings") }
            }
        }
    }
}

@Composable
internal fun DefaultLibraryBooks(
    entries: List<Pair<BookId, State<BookOverviewItemViewState>>>,
    prefs: InterfacePreferences,
    currentBookId: BookId?,
    isPlaying: Boolean,
    onBook: (BookId) -> Unit,
    onLongClick: (BookId) -> Unit,
    onPlay: (BookId) -> Unit,
) {
    val columns =
        if (prefs.layout == LibraryLayout.ROW) {
            1
        } else if (prefs.layout == LibraryLayout.GRID_3) {
            3
        } else {
            2
        }
    val groups =
        if (prefs.sort ==
            LibrarySort.ADDED
        ) {
            entries.groupBy { monthLabel(it.second.value) }.toList()
        } else {
            listOf(prefs.sort.label to entries)
        }
    val wooden = prefs.layout == LibraryLayout.WOOD_SHELF
    val titleLines = rememberRowTitleLines()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(if (wooden) 0.dp else 16.dp)) {
        groups.forEach { (label, books) ->
            item(key = "heading-$label") {
                Text(label, modifier = if (wooden) Modifier.padding(top = 16.dp, bottom = 16.dp) else Modifier, color = RavenTheme.colors.caption, style = MaterialTheme.typography.titleMedium)
            }
            if (wooden) {
                item(key = "top-$label") { WoodPanel(Modifier.fillMaxWidth().height(18.dp), ledge = true, top = true) }
            }
            books.chunked(columns).forEach { row ->
                item(key = row.first().first.value) {
                    val rowTitleLines = titleLines.minLines(row.map { it.first })
                    val shelf = prefs.layout == LibraryLayout.WOOD_SHELF || prefs.layout == LibraryLayout.ADAPTIVE_SHELF
                    Column {
                        Box {
                            if (prefs.layout == LibraryLayout.WOOD_SHELF) WoodPanel(Modifier.matchParentSize())
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = if (wooden) 12.dp else if (shelf) 5.dp else 0.dp).padding(
                                    top =
                                        if (prefs.layout ==
                                            LibraryLayout.WOOD_SHELF
                                        ) {
                                            16.dp
                                        } else {
                                            0.dp
                                        },
                                ),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = if (shelf) Alignment.Bottom else Alignment.Top,
                            ) {
                                row.forEach { (_, state) ->
                                    Box(Modifier.weight(1f)) {
                                        if (prefs.layout == LibraryLayout.GRID_2 || prefs.layout == LibraryLayout.GRID_3) {
                                            GridBook(
                                                book = state.value,
                                                onBookClick = onBook,
                                                onBookLongClick = onLongClick,
                                                playing = state.value.id == currentBookId && isPlaying,
                                                onPlayClick = onPlay,
                                                titleMinLines = rowTitleLines,
                                                onTitleWraps = { titleLines.report(state.value.id, it) },
                                            )
                                        } else {
                                            DefaultBook(
                                                state.value,
                                                prefs.layout,
                                                onBook,
                                                onLongClick,
                                                onPlay,
                                                titleMinLines = rowTitleLines,
                                                onTitleWraps = { titleLines.report(state.value.id, it) },
                                            )
                                        }
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        if (shelf) {
                            if (prefs.layout == LibraryLayout.WOOD_SHELF) {
                                WoodPanel(Modifier.fillMaxWidth().height(18.dp), ledge = true)
                            } else {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(
                                            12.dp,
                                        ).shadow(3.dp, RoundedCornerShape(3.dp))
                                        .background(RavenTheme.colors.bgTertiary, RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultBook(
    book: BookOverviewItemViewState,
    layout: LibraryLayout,
    onBook: (BookId) -> Unit,
    onLongClick: (BookId) -> Unit,
    onPlay: (BookId) -> Unit,
    titleMinLines: Int = 1,
    onTitleWraps: (Boolean) -> Unit = {},
) {
    val row = layout == LibraryLayout.ROW
    var coverAspect by remember(book.cover?.file) { mutableFloatStateOf(1f) }
    val card = layout == LibraryLayout.CARD
    val shape = RoundedCornerShape(if (card) 14.dp else 4.dp)
    val click = Modifier.combinedClickable(onClick = { onBook(book.id) }, onLongClick = { onLongClick(book.id) })
    val title: @Composable () -> Unit = {
        Column(Modifier.padding(top = 8.dp)) {
            Text(
                book.name,
                minLines = if (card) titleMinLines else 1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (card) onTitleWraps(it.lineCount > 1) },
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyLarge.copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
            )
            book.author?.let {
                Text(
                    it,
                    color = RavenTheme.colors.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (row && book.progress.isFinite() && book.progress > 0f) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LinearProgressIndicator(
                        progress = { book.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(4.dp).clip(MaterialTheme.shapes.small),
                        drawStopIndicator = {},
                    )
                    Text(
                        book.remainingTime,
                        style = MaterialTheme.typography.labelMedium,
                        color = RavenTheme.colors.caption,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    val cover: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.shadow(5.dp, shape).clip(shape)) {
            AsyncImage(
                book.cover?.file,
                book.name,
                Modifier.fillMaxSize(),
                placeholder = painterResource(UiR.drawable.album_art),
                error = painterResource(UiR.drawable.album_art),
                contentScale = ContentScale.Crop,
                onSuccess = { result ->
                    val image = result.result.drawable
                    if (image.intrinsicWidth > 0 && image.intrinsicHeight > 0) {
                        coverAspect = (image.intrinsicWidth.toFloat() / image.intrinsicHeight).coerceIn(.6f, 1.2f)
                    }
                },
            )
            if (layout == LibraryLayout.WOOD_SHELF || layout == LibraryLayout.ADAPTIVE_SHELF) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .padding(start = 7.dp)
                        .width(2.dp)
                        .background(Color.White.copy(alpha = .35f)),
                )
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(
                            8.dp,
                        ).background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Black.copy(alpha = .3f),
                                    Color.White.copy(alpha = .4f),
                                    Color.Black.copy(alpha = .15f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(32.dp).semantics {
                        contentDescription = "Play ${book.name}"
                        role = Role.Button
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = .65f),
                    onClick = { onPlay(book.id) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        DesignIcon("library_mage_heaphone_fill", null, Modifier.size(22.dp), Color.White)
                    }
                }
                if (!row && book.progress.isFinite() && book.progress > 0f) {
                    Surface(
                        Modifier.height(32.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = .7f),
                    ) {
                        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "${(book.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
    if (row) {
        Row(click.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            cover(Modifier.size(80.dp))
            Box(Modifier.weight(1f).padding(start = 16.dp)) { title() }
        }
    } else {
        Column(click.then(if (card) Modifier.background(RavenTheme.colors.bgSecondary, shape).padding(12.dp) else Modifier)) {
            cover(Modifier.fillMaxWidth().aspectRatio(if (layout == LibraryLayout.WOOD_SHELF) coverAspect else 1f))
            if (card) title()
        }
    }
}

@Composable
private fun WoodPanel(
    modifier: Modifier = Modifier,
    ledge: Boolean = false,
    top: Boolean = false,
) {
    val wood = ImageBitmap.imageResource(UiR.drawable.figma_wood_reference)
    Canvas(modifier) {
        fun sample(
            x: Float,
            y: Float,
            width: Float,
            height: Float,
            left: Float,
            top: Float,
            targetWidth: Float,
            targetHeight: Float,
        ) {
            drawImage(
                wood,
                srcOffset = IntOffset((wood.width * x).toInt(), (wood.height * y).toInt()),
                srcSize =
                    IntSize(
                        (
                            wood.width *
                                width
                        ).toInt().coerceAtLeast(1),
                        (wood.height * height).toInt().coerceAtLeast(1),
                    ),
                dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize(targetWidth.toInt().coerceAtLeast(1), targetHeight.toInt().coerceAtLeast(1)),
            )
        }
        if (ledge) {
            sample(.021f, if (top) .001f else .339f, .958f, if (top) .014f else .025f, 0f, 0f, size.width, size.height)
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent, Color.Black.copy(alpha = .2f))))
        } else {
            sample(.04f, .021f, .92f, .03f, 0f, 0f, size.width, size.height)
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .2f), Color.Transparent, Color.Black.copy(alpha = .1f))))
        }
        if (!top) {
            val side = 8.dp.toPx()
            sample(.002f, .065f, .014f, .25f, 0f, 0f, side, size.height)
            sample(.984f, .065f, .014f, .25f, size.width - side, 0f, side, size.height)
        }
    }
}
