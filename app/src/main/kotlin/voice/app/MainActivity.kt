package voice.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.ui.NavDisplay
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Inject
import voice.app.navigation.NavEntryResolver
import voice.app.navigation.StartDestinationProvider
import voice.core.analytics.api.Analytics
import voice.core.common.rootGraphAs
import voice.core.data.listening.displayBadge
import voice.core.logging.api.Logger
import voice.core.ui.RavenTheme
import voice.core.ui.sheetBackdrop
import voice.core.ui.VoiceTheme
import voice.features.review.ReviewFeature
import voice.navigation.Destination
import voice.navigation.NavigationCommand
import voice.navigation.Navigator

@ContributesTo(AppScope::class)
interface MainActivityGraph {
    fun inject(activity: MainActivity)
}

class MainActivity : AppCompatActivity() {
    @Inject
    private lateinit var navigator: Navigator

    @Inject
    lateinit var defaultShellModel: DefaultShellModel

    @Inject
    lateinit var navEntryResolver: NavEntryResolver

    @Inject
    private lateinit var startDestinationProvider: StartDestinationProvider

    @Inject
    private lateinit var analytics: Analytics

    override fun onCreate(savedInstanceState: Bundle?) {
        rootGraphAs<MainActivityGraph>().inject(this)
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            @Suppress("UNCHECKED_CAST")
            val backStack = rememberNavBackStack(*startDestinationProvider(intent).toTypedArray()) as MutableList<Destination.Compose>
            LaunchedEffect(backStack.last()) {
                analytics.screenView(backStack.last().trackingName)
            }
            VoiceTheme {
                // The system bars stay fully transparent so the app's own background runs behind
                // them in one colour. The icon colour follows Raven's theme, which can differ from
                // the phone's, and Android's grey contrast scrim behind 3-button navigation is off.
                val darkTheme = RavenTheme.colors.isDark
                LaunchedEffect(darkTheme) {
                    val style = if (darkTheme) {
                        androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = false
                    }
                }
                AchievementCelebrations(defaultShellModel)
                val dialogStrategy = remember { DialogSceneStrategy<Destination.Compose>() }

                val interfacePrefs by defaultShellModel.preferences.data.collectAsState(initial = null)
                val dockVisible =
                    interfacePrefs?.mode == voice.core.data.InterfaceMode.DEFAULT &&
                        backStack.lastOrNull() in
                        listOf(Destination.BookOverview, Destination.EbookLibrary, Destination.CombinedLibrary, Destination.Profile, Destination.Settings, Destination.LibrarySearch)
                val look = interfacePrefs ?: voice.core.data.InterfacePreferences()
                val readerProfile by defaultShellModel.readerProfile.data.collectAsState(initial = null)
                val listeningStats by defaultShellModel.listeningStats.stats.collectAsState(initial = null)
                val readerBadge = readerProfile?.let { profile ->
                    listeningStats?.let { voice.core.ui.ReaderBadge(profile.displayBadge(it.lifetimeListenedMs), it.lifetimeListenedMs) }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    voice.core.ui.LocalInterfacePreferences provides look,
                    voice.core.ui.LocalReaderBadge provides readerBadge,
                    voice.core.ui.LocalArtworkStyle provides look.artworkStyle,
                    voice.core.ui.LocalDiscRotation provides look.rotateDisc,
                ) {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().sheetBackdrop(voice.core.ui.LocalSheetBackdrop.current).background(RavenTheme.colors.bgMain).then(if (dockVisible) Modifier.imePadding() else Modifier),
                ) {
                    // The first page waits for the saved look, or it opens in the wrong one for a moment.
                    if (interfacePrefs != null) NavDisplay(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(RavenTheme.colors.bgMain)
                                .then(if (dockVisible) Modifier.statusBarsPadding() else Modifier.safeDrawingPadding()),
                        backStack = backStack,
                        sceneStrategies = listOf(dialogStrategy),
                        transitionSpec = {
                            when {
                                targetState.key is Destination.Playback ->
                                    slideInVertically(tween(PlayerTransitionMillis, easing = EmphasizedEasing), initialOffsetY = { it }) togetherWith
                                        fadeOut(tween(ExitMillis))
                                isTopLevel(initialState.key) && isTopLevel(targetState.key) ->
                                    tabTransition(topLevelIndex(initialState.key), topLevelIndex(targetState.key))
                                else ->
                                    (slideInHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { it / 6 } + fadeIn(tween(EnterMillis, easing = EmphasizedEasing))) togetherWith
                                        (slideOutHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { -it / 12 } + fadeOut(tween(ExitMillis)))
                            }
                        },
                        popTransitionSpec = {
                            when {
                                initialState.key is Destination.Playback ->
                                    fadeIn(tween(ExitMillis)) togetherWith
                                        slideOutVertically(tween(PlayerTransitionMillis, easing = EmphasizedEasing), targetOffsetY = { it })
                                isTopLevel(initialState.key) && isTopLevel(targetState.key) ->
                                    tabTransition(topLevelIndex(initialState.key), topLevelIndex(targetState.key))
                                else ->
                                    (slideInHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { -it / 12 } + fadeIn(tween(EnterMillis))) togetherWith
                                        (slideOutHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { it / 6 } + fadeOut(tween(ExitMillis)))
                            }
                        },
                        predictivePopTransitionSpec = {
                            (slideInHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { -it / 12 } + fadeIn(tween(EnterMillis))) togetherWith
                                (slideOutHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { it / 6 } + fadeOut(tween(ExitMillis)))
                        },
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                        entryProvider = { key ->
                            navEntryResolver.create(key)
                        },
                    )

                    if (dockVisible) {
                        DefaultDock(defaultShellModel, backStack.lastOrNull()) { destination ->
                            if (destination == Destination.FolderPicker) {
                                backStack += destination
                            } else {
                                backStack.clear()
                                backStack.add(Destination.BookOverview)
                                if (destination != Destination.BookOverview) backStack.add(destination)
                            }
                        }
                    }
                }

                }

                LaunchedEffect(navigator) {
                    navigator.navigationCommands.collect { command ->
                        when (command) {
                            is NavigationCommand.GoTo -> {
                                when (val destination = command.destination) {
                                    is Destination.Compose -> {
                                        backStack += destination
                                    }

                                    is Destination.Activity -> {
                                        startActivity(destination.intent)
                                    }

                                    Destination.BatteryOptimization -> {
                                        toBatteryOptimizations()
                                    }

                                    is Destination.Website -> {
                                        try {
                                            startActivity(Intent(Intent.ACTION_VIEW, destination.url.toUri()))
                                        } catch (exception: ActivityNotFoundException) {
                                            Logger.w(exception)
                                        }
                                    }
                                }
                            }

                            NavigationCommand.GoBack -> {
                                if (backStack.size > 1) {
                                    backStack.removeLastOrNull()
                                }
                            }

                            is NavigationCommand.SetRoot -> {
                                backStack.clear()
                                backStack.add(command.root)
                            }
                        }
                    }
                }

                ReviewFeature(
                    automaticReminderAllowed = backStack.lastOrNull() is Destination.BookOverview,
                )
            }
        }
    }

    private fun toBatteryOptimizations() {
        val intent =
            Intent()
                .apply {
                    @Suppress("BatteryLife")
                    action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    data = "package:$packageName".toUri()
                }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Logger.w(e, "Can't request ignoring battery optimizations")
        }
    }

    companion object {
        const val NI_GO_TO_BOOK = "niGotoBook"
        private const val PlayerTransitionMillis = 260

        fun goToBookIntent(context: Context) =
            Intent(context, MainActivity::class.java).apply {
                putExtra(NI_GO_TO_BOOK, true)
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
    }
}

// Material 3 "emphasized" easing: a quick start that settles gently, so screens feel placed,
// not dropped. Durations follow Material's medium range.
private val EmphasizedEasing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val EnterMillis = 320
private const val ExitMillis = 180

/** Screens reached from the dock. Moving between them slides in the direction of the tab. */
private val topLevelOrder = listOf(
    Destination.LibrarySearch,
    Destination.BookOverview,
    Destination.EbookLibrary,
    Destination.CombinedLibrary,
    Destination.Profile,
    Destination.Settings,
)

private fun isTopLevel(key: Any?): Boolean = key in topLevelOrder

private fun topLevelIndex(key: Any?): Int = topLevelOrder.indexOf(key)

private fun tabTransition(
    from: Int,
    to: Int,
): androidx.compose.animation.ContentTransform {
    val direction = if (to >= from) 1 else -1
    return (
        slideInHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { direction * it / 10 } +
            fadeIn(tween(EnterMillis, easing = EmphasizedEasing))
        ) togetherWith (
        slideOutHorizontally(tween(EnterMillis, easing = EmphasizedEasing)) { -direction * it / 10 } +
            fadeOut(tween(ExitMillis))
        )
}
