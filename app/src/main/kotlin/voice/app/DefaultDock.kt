package voice.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.core.DataStore
import coil.compose.AsyncImage
import dev.zacsweers.metro.Inject
import voice.core.data.*
import voice.core.data.repo.BookRepository
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.InterfacePreferencesStore
import voice.core.playback.PlayerController
import voice.core.playback.overlay
import voice.core.playback.playstate.PlayStateManager
import voice.core.scanner.MediaScanTrigger
import voice.core.ui.DesignIcon
import voice.core.ui.RavenTheme
import voice.core.ui.formatTime
import voice.navigation.Destination
import voice.core.ui.R as UiR

@Inject
class DefaultShellModel(
    @InterfacePreferencesStore val preferences: DataStore<InterfacePreferences>,
    @CurrentBookStore val currentBook: DataStore<BookId?>,
    val books: BookRepository,
    val player: PlayerController,
    val playState: PlayStateManager,
    val scanner: MediaScanTrigger,
    @voice.core.data.store.ReaderProfileStore val readerProfile: DataStore<ReaderProfile>,
    val listeningStats: voice.core.data.repo.ListeningStatsRepo,
    val ebookPreferences: voice.features.ebook.EbookPreferences,
)

@Composable
internal fun DefaultDock(
    model: DefaultShellModel,
    selected: Destination.Compose?,
    navigate: (Destination.Compose) -> Unit,
) {
    val id by model.currentBook.data.collectAsState(null)
    val books by model.books.flow().collectAsState(emptyList())
    val state by model.playState.flow.collectAsState(PlayStateManager.PlayState.Paused)
    val live by remember(id) { model.player.livePlaybackStateFlow(id) }.collectAsState(null)
    val scanning by model.scanner.scannerActive.collectAsState(false)
    val book = books.firstOrNull { it.id == id }?.let { current -> live?.let(current::overlay) ?: current }
    Column(
        Modifier
            .fillMaxWidth()
            .background(RavenTheme.colors.bgMain)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (book != null || scanning) {
            DockPlayer(book, state == PlayStateManager.PlayState.Playing, scanning, model.player::playPause) {
                book?.let { navigate(Destination.Playback(it.id)) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            DockAction(
                "Import",
                selected == Destination.FolderPicker,
                "library_mage_file_records_fill",
                UiR.drawable.ic_mage_file_records,
            ) { navigate(Destination.FolderPicker) }
            Surface(
                modifier = Modifier.weight(1f),
                shape = CircleShape,
                color = RavenTheme.colors.bgMain,
                shadowElevation = 2.dp,
                border = BorderStroke(.5.dp, RavenTheme.colors.borderMild),
            ) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val lastLibrary by model.ebookPreferences.lastLibrary.collectAsState()
                    val libraryMode by model.ebookPreferences.libraryMode.collectAsState()
                    val homeLibrary = remember(lastLibrary, libraryMode) { model.ebookPreferences.homeLibrary() }
                    val libraryDestination = when (homeLibrary) {
                        voice.core.data.ebook.Libraries.EBOOK -> Destination.EbookLibrary
                        voice.features.ebook.TOGETHER -> Destination.CombinedLibrary
                        else -> Destination.BookOverview
                    }
                    DockTab(
                        "Library",
                        libraryDestination,
                        if (selected == Destination.BookOverview || selected == Destination.EbookLibrary || selected == Destination.CombinedLibrary) libraryDestination else selected,
                        UiR.drawable.ic_mage_book_text,
                        "library_mage_book_text_fill",
                        Modifier.weight(1f),
                        navigate,
                    )
                    DockTab(
                        "Profile",
                        Destination.Profile,
                        selected,
                        UiR.drawable.ic_mage_user_square,
                        "library_mage_user_square_fill",
                        Modifier.weight(1f),
                        navigate,
                    )
                    DockTab(
                        "Settings",
                        Destination.Settings,
                        selected,
                        UiR.drawable.ic_mage_settings,
                        "library_mage_settings_fill",
                        Modifier.weight(1f),
                        navigate,
                    )
                }
            }
            DockAction("Search", selected == Destination.LibrarySearch, "library_mage_search", UiR.drawable.ic_mage_search) { navigate(Destination.LibrarySearch) }
        }
    }
}

@Composable
private fun DockPlayer(
    book: Book?,
    playing: Boolean,
    scanning: Boolean,
    playPause: () -> Unit,
    open: () -> Unit,
) {
    val scanPhase =
        if (scanning) {
            rememberInfiniteTransition(
                label = "Scanner border",
            ).animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "Scanner border position").value
        } else {
            0f
        }
    val primary = RavenTheme.colors.primary
    val progress = book?.let { if (it.duration > 0) (it.position.toFloat() / it.duration).coerceIn(0f, 1f) else 0f } ?: 0f
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(
                    50.dp,
                ).semantics { if (scanning) stateDescription = "Library scan in progress" }
                .drawWithContent {
                    drawContent()
                    if (scanning) {
                        val inset = 1.dp.toPx()
                        val path =
                            Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        Rect(inset, inset, size.width - inset, size.height - inset),
                                        CornerRadius(size.height / 2),
                                    ),
                                )
                            }
                        val measure = PathMeasure().apply { setPath(path, true) }
                        val segment = Path()
                        val start = scanPhase * measure.length
                        val end = start + measure.length * .24f
                        measure.getSegment(start, end.coerceAtMost(measure.length), segment)
                        if (end > measure.length) measure.getSegment(0f, end - measure.length, segment)
                        drawPath(segment, primary, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                },
        shape = CircleShape,
        color = RavenTheme.colors.bgMain,
        border = BorderStroke(.5.dp, RavenTheme.colors.borderMild),
        shadowElevation = 2.dp,
        onClick = open,
    ) {
        Box {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(primary.copy(alpha = .32f)))
            Row(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AsyncImage(
                    book?.content?.cover?.let {
                        java.io.File(it)
                    },
                    null,
                    Modifier
                        .size(
                            32.dp,
                        ).clip(
                            RoundedCornerShape(3.dp),
                        ),
                    contentScale = ContentScale.Crop,
                    error =
                        painterResource(
                            UiR.drawable.album_art,
                        ),
                    placeholder = painterResource(UiR.drawable.album_art),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        book?.currentMark?.name ?: book?.content?.name ?: "Raven",
                        color = RavenTheme.colors.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                        lineHeight = 17.sp,
                    )
                    if (book !=
                        null
                    ) {
                        Text(
                            "${formatTime(book.position)} / ${formatTime(book.duration)}${book.content.author?.let { " · $it" }.orEmpty()}",
                            color = RavenTheme.colors.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                        )
                    }
                }
                if (book != null) {
                    IconButton(onClick = playPause, modifier = Modifier.size(36.dp)) {
                        if (playing) {
                            Box(Modifier.size(30.dp).background(primary, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(UiR.drawable.ic_pause_filled), "Pause", Modifier.size(19.dp), tint = Color.White)
                            }
                        } else {
                            DesignIcon("library_frame23", "Play", Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockAction(
    label: String,
    active: Boolean,
    asset: String,
    outline: Int,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(54.dp),
        shape = CircleShape,
        color = RavenTheme.colors.bgMain,
        shadowElevation = 2.dp,
        border = BorderStroke(.5.dp, RavenTheme.colors.borderMild),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (active) {
                DesignIcon(asset, label, Modifier.size(28.dp), RavenTheme.colors.primary)
            } else {
                Icon(painterResource(outline), label, Modifier.size(28.dp), tint = RavenTheme.colors.title)
            }
        }
    }
}

@Composable
private fun DockTab(
    label: String,
    destination: Destination.Compose,
    selected: Destination.Compose?,
    outline: Int,
    filled: String,
    modifier: Modifier = Modifier,
    navigate: (Destination.Compose) -> Unit,
) {
    val active = destination == selected
    val tint = if (active) RavenTheme.colors.primary else RavenTheme.colors.title
    Column(
        modifier
            .clip(
                CircleShape,
            ).background(if (active) RavenTheme.colors.bgStyle else Color.Transparent)
            .selectable(active, role = Role.Tab, onClick = {
                navigate(destination)
            })
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (active) {
            DesignIcon(
                filled,
                null,
                Modifier.size(26.dp),
                tint,
            )
        } else {
            Icon(painterResource(outline), null, Modifier.size(26.dp), tint = tint)
        }
        Text(label, color = if (active) tint else RavenTheme.colors.caption, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
    }
}
