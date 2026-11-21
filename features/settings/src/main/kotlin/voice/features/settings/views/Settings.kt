package voice.features.settings.views
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.core.ui.VoiceTheme
import voice.features.settings.SettingsListener
import voice.features.settings.SettingsViewEffect
import voice.features.settings.SettingsViewModel
import voice.features.settings.SettingsViewState
import voice.features.settings.profile.ProfileGraph
import voice.features.settings.profile.ProfileViewModel
import voice.features.settings.profile.ProfileViewState
import voice.features.settings.views.sleeptimer.AutoSleepTimerCard
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.core.strings.R as StringsR
import voice.core.ui.R as UiR

@Composable
@Preview
private fun SettingsPreview() {
    VoiceTheme {
        Settings(
            SettingsViewState.preview(),
            SettingsListener.noop(),
            ProfileViewState(),
        )
    }
}

@Composable
private fun Settings(
    viewState: SettingsViewState,
    listener: SettingsListener,
    profileViewState: ProfileViewState,
    profileViewModel: ProfileViewModel? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        containerColor = RavenTheme.colors.bgMain,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        topBar = {
            TopAppBar(
                colors =
                    androidx.compose.material3.TopAppBarDefaults
                        .topAppBarColors(containerColor = RavenTheme.colors.bgMain),
                title = {
                    Text(
                        text = "Settings",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.12).sp,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { listener.close() }) {
                        Icon(
                            painter = painterResource(UiR.drawable.ic_mage_arrow_left),
                            contentDescription = stringResource(StringsR.string.close),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                },
            )
        },
    ) { contentPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
        ) {
            if (profileViewModel != null && viewState.interfacePreferences.mode == voice.core.data.InterfaceMode.MINIMAL) {
                SettingsProfileHeader(profileViewState, profileViewModel)
            }

            // Appearance
            SettingsSectionHeader(stringResource(StringsR.string.settings_section_appearance), "mode_mage_layout_down_fill")
            SettingsSectionContent {
                ThemeRow(viewState.themeMode, listener::onThemeRowClick)
                SettingsRow(
                    label = "Mode",
                    value = if (viewState.interfacePreferences.mode == voice.core.data.InterfaceMode.MINIMAL) "Minimal" else "Default",
                    trailing = SettingsRowTrailing.Dots,
                    onClick = listener::onModeRowClick,
                )
                SettingsRow(
                    label = "Layout",
                    value =
                        if (viewState.interfacePreferences.mode ==
                            voice.core.data.InterfaceMode.DEFAULT
                        ) {
                            viewState.interfacePreferences.layout.label
                        } else if (viewState.useGrid) {
                            "Grid"
                        } else {
                            "List"
                        },
                    trailing = SettingsRowTrailing.Dots,
                    onClick = { listener.onLayoutRowClick() },
                )
            }

            // Playback
            SettingsSectionHeader(stringResource(StringsR.string.settings_section_playback), "library_mage_heaphone_fill")
            SettingsSectionContent {
                SeekTimeRow(viewState.seekTimeInSeconds) { listener.onSeekAmountRowClick() }
                AutoRewindRow(viewState.autoRewindInSeconds) { listener.onAutoRewindRowClick() }
            }

            SettingsSectionHeader("Reading", "library_mage_book_text_fill")
            SettingsSectionContent {
                LibraryModeRow()
                VoicesRow()
                SettingsRow(
                    label = "Book import",
                    trailing = SettingsRowTrailing.Forward,
                    onClick = { listener.openBookImport() },
                )
            }

            // Help
            SettingsSectionHeader(stringResource(StringsR.string.settings_section_help), "library_mage_file_records_fill")
            SettingsSectionContent {
                SettingsRow(
                    label = stringResource(StringsR.string.pref_report_issue),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openBugReport() },
                )
                SettingsRow(
                    label = stringResource(StringsR.string.settings_visit_website),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openWebsite() },
                )
            }

            // About
            SettingsSectionHeader(stringResource(StringsR.string.settings_section_about), "mode_mage_gem_stone_fill")
            SettingsSectionContent {
                SettingsRow(
                    label = stringResource(StringsR.string.settings_rate_raven),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openRateApp() },
                )
                SettingsRow(
                    label = stringResource(StringsR.string.settings_terms_of_service),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openTermsOfService() },
                )
                SettingsRow(
                    label = stringResource(StringsR.string.settings_privacy_policy),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openPrivacyPolicy() },
                )
                SettingsRow(
                    label = stringResource(StringsR.string.settings_open_source_licenses),
                    trailing = SettingsRowTrailing.ExternalLink,
                    onClick = { listener.openOpenSourceLicenses() },
                )
                AppVersion(
                    appVersion = viewState.appVersion,
                    onClick = listener::onAppVersionClick,
                )
            }

            if (viewState.showAnalyticSetting) {
                SettingsSectionContent {
                    AnalyticsRow(
                        analyticsEnabled = viewState.analyticsEnabled,
                        toggle = listener::toggleAnalytics,
                    )
                }
            }

            if (viewState.showDeveloperMenu) {
                SettingsSectionContent {
                    DeveloperMenuItem(onClick = listener::openDeveloperMenu)
                }
            }
        }
        Dialog(viewState, listener)
    }
}

@Composable
private fun SettingsProfileHeader(
    viewState: ProfileViewState,
    viewModel: ProfileViewModel,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        voice.core.ui.BadgeImage(
            viewState.badge,
            Modifier.size(92.dp).clickable(onClickLabel = "Open profile achievements") { viewModel.openProfile() },
            earned = viewState.badge.isEarned(viewState.lifetimeListenedMs),
        )
        Row(
            modifier = Modifier.padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(UiR.drawable.ic_mage_star_square_fill),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = Color.Unspecified,
            )
            Spacer(Modifier.width(5.dp))
            Text("Lvl ${viewState.level} Reader", fontSize = 13.sp, color = RavenTheme.colors.caption)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Exp", fontSize = 12.sp, color = RavenTheme.colors.caption)
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(RavenTheme.colors.bgTertiary),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(viewState.barFraction)
                            .height(6.dp)
                            .background(RavenTheme.colors.primary),
                )
            }
            Text("${viewState.level}/1000", fontSize = 12.sp, color = RavenTheme.colors.caption)
        }
        Text(
            text = if (viewState.isMaxLevel) "Maximum level reached" else "${viewState.level} of 1,000 listening hours",
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            fontSize = 11.sp,
            color = RavenTheme.colors.caption,
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsStatTile(
                modifier = Modifier.weight(1f),
                icon = UiR.drawable.ic_mage_book_text_fill,
                label = "Books Read",
                value = viewState.completedBooks.toString(),
                tint = RavenTheme.colors.successBase,
            )
            SettingsStatTile(
                modifier = Modifier.weight(1f),
                icon = UiR.drawable.ic_mage_clock_fill,
                label = "Hours Listened",
                value = viewState.listenedHours.toString(),
                tint = Color(0xFFEE46BC),
            )
        }
    }
}

@Composable
private fun SettingsStatTile(
    modifier: Modifier = Modifier,
    icon: Int,
    label: String,
    value: String,
    tint: Color,
) {
    Column(
        modifier =
            modifier
                .height(88.dp)
                .background(RavenTheme.colors.bgSecondary, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.Unspecified)
            Spacer(Modifier.width(8.dp))
            Text(label, fontSize = 12.sp, color = RavenTheme.colors.caption)
        }
        Text(value, fontSize = 30.sp, color = RavenTheme.colors.title)
    }
}

@Composable
private fun SettingsSectionHeader(
    text: String,
    icon: String,
) {
    Row(
        modifier = Modifier.padding(top = 28.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        voice.core.ui.DesignIcon(icon, null, Modifier.size(20.dp), RavenTheme.colors.primary)
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.08).sp,
            color = RavenTheme.colors.title,
        )
    }
}

@Composable
private fun SettingsSectionContent(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        content()
    }
}

@Composable
private fun AnalyticsRow(
    analyticsEnabled: Boolean,
    toggle: () -> Unit,
) {
    SettingsRow(
        label = stringResource(StringsR.string.settings_analytics_consent_title),
        onClick = toggle,
    )
}

@ContributesTo(AppScope::class)
interface SettingsGraph {
    val settingsViewModel: SettingsViewModel
}

@ContributesTo(AppScope::class)
interface SettingsProvider {
    @Provides
    @IntoSet
    fun settingsNavEntryProvider(): NavEntryProvider<*> =
        NavEntryProvider<Destination.Settings> { key ->
            NavEntry(key) {
                Settings()
            }
        }
}

@Composable
fun Settings() {
    val viewModel = retain<SettingsViewModel> { rootGraphAs<SettingsGraph>().settingsViewModel }
    val profileViewModel = retain<ProfileViewModel> { rootGraphAs<ProfileGraph>().profileViewModel }
    val snackbarHostState = remember { SnackbarHostState() }
    val viewState = viewModel.viewState()
    val currentDeveloperMenuUnlockedMessage = rememberUpdatedState("Developer Menu unlocked")
    val currentStoreUnavailableMessage = rememberUpdatedState(stringResource(StringsR.string.settings_store_unavailable))
    LaunchedEffect(viewModel) {
        viewModel.viewEffects.collect { viewEffect ->
            when (viewEffect) {
                SettingsViewEffect.DeveloperMenuUnlocked -> {
                    snackbarHostState.showSnackbar(currentDeveloperMenuUnlockedMessage.value)
                }

                SettingsViewEffect.StoreUnavailable -> {
                    snackbarHostState.showSnackbar(currentStoreUnavailableMessage.value)
                }
            }
        }
    }
    Settings(viewState, viewModel, profileViewModel.viewState(), profileViewModel, snackbarHostState)
}

@Composable
private fun Dialog(
    viewState: SettingsViewState,
    listener: SettingsListener,
) {
    val dialog = viewState.dialog ?: return
    when (dialog) {
        SettingsViewState.Dialog.AutoRewindAmount -> {
            AutoRewindAmountDialog(
                currentSeconds = viewState.autoRewindInSeconds,
                onSecondsConfirm = listener::autoRewindAmountChang,
                onDismiss = listener::dismissDialog,
            )
        }

        SettingsViewState.Dialog.SeekTime -> {
            SeekAmountDialog(
                currentSeconds = viewState.seekTimeInSeconds,
                onSecondsConfirm = listener::seekAmountChanged,
                onDismiss = listener::dismissDialog,
            )
        }

        SettingsViewState.Dialog.Theme -> {
            ThemePickerDialog(
                selected = viewState.themeMode,
                onSelect = listener::setThemeMode,
                onDismiss = listener::dismissDialog,
            )
        }

        SettingsViewState.Dialog.Mode -> {
            InterfaceModeDialog(viewState.interfacePreferences.mode, listener::setInterfaceMode, listener::dismissDialog)
        }

        SettingsViewState.Dialog.Layout -> {
            if (viewState.interfacePreferences.mode == voice.core.data.InterfaceMode.DEFAULT) {
                NewLayoutDialog(viewState.interfacePreferences.layout, listener::setLibraryLayout, listener::dismissDialog)
            } else {
                LayoutPickerDialog(
                    selected = viewState.gridMode,
                    onSelect = listener::setGridMode,
                    onDismiss = listener::dismissDialog,
                )
            }
        }
    }
}

@Composable
private fun LibraryModeRow() {
    val preferences = androidx.compose.runtime.remember { voice.core.common.rootGraphAs<voice.features.ebook.EbookGraph>().ebookPreferences }
    val mode by preferences.libraryMode.collectAsState()
    var choosing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SettingsRow(
        label = "Libraries",
        value = mode.label,
        trailing = SettingsRowTrailing.Forward,
        onClick = { choosing = true },
    )
    if (choosing) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("How should your libraries work?") },
            text = {
                Column {
                    voice.features.ebook.LibraryMode.entries.forEach { option ->
                        androidx.compose.foundation.layout.Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    preferences.setLibraryMode(option)
                                    choosing = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = option == mode, onClick = {
                                preferences.setLibraryMode(option)
                                choosing = false
                            })
                            Column {
                                Text(option.label)
                                Text(option.detail, fontSize = 12.sp, color = RavenTheme.colors.caption)
                            }
                        }
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { choosing = false }) { Text("Done") } },
        )
    }
}

@Composable
private fun VoicesRow() {
    val graph = androidx.compose.runtime.remember { voice.core.common.rootGraphAs<voice.features.ebook.EbookGraph>() }
    val saved by graph.savedVoices.voices.collectAsState()
    SettingsRow(
        label = "Voices",
        value = "${saved.size} of ${voice.features.ebook.voices.SavedVoices.MAX_SAVED}",
        trailing = SettingsRowTrailing.Forward,
        onClick = { graph.ebookNavigator.goTo(voice.navigation.Destination.Voices) },
    )
}
