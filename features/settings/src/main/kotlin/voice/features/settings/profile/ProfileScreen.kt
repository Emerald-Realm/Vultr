package voice.features.settings.profile

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import java.time.LocalDate
import voice.core.ui.R as UiR

@Composable
private fun ProfileScreen(
    viewState: ProfileViewState,
    viewModel: ProfileViewModel,
) {
    val context = LocalContext.current
    var selectedPeriod by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf(ListeningPeriod.WEEK) }
    val summary = periodSummary(viewState.dailyListenedMs, selectedPeriod, LocalDate.now())
    var showShare by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportPath by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val saveImage =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            val file = exportPath?.let { java.io.File(it) }
            if (uri != null && file != null) {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                                file.inputStream().use { it.copyTo(output) }
                            }
                        }
                        snackbar.showSnackbar("Image saved")
                    } catch (error: Exception) {
                        snackbar.showSnackbar("Couldn't save the image. Please try again.")
                    }
                }
            }
        }

    fun export(save: Boolean) {
        if (exporting) return
        exporting = true
        showShare = false
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { createProfileImage(context, viewState, summary) }
                exportPath = file.absolutePath
                if (save) {
                    saveImage.launch("Raven-${selectedPeriod.label}.png")
                } else {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.coverprovider", file)
                    val intent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = android.content.ClipData.newRawUri("Listening statistics", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(Intent.createChooser(intent, "Share listening statistics"))
                }
            } catch (error: Exception) {
                snackbar.showSnackbar("Couldn't export the image. Please try again.")
            } finally {
                exporting = false
            }
        }
    }
    var showAchievements by remember { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = RavenTheme.colors.bgMain,
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        topBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (viewState.interfaceMode == voice.core.data.InterfaceMode.MINIMAL) {
                    IconButton(onClick = viewModel::close) { Icon(painterResource(UiR.drawable.ic_mage_arrow_left), "Back") }
                }
                Text("Profile", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                IconButton(onClick = { showShare = true }, enabled = !exporting, modifier = Modifier.size(40.dp)) {
                    Icon(painterResource(UiR.drawable.ic_mage_share), "Share or save listening statistics", tint = RavenTheme.colors.title)
                }
            }
        },
    ) { padding ->
        DefaultProfileContent(viewState, summary, selectedPeriod, { selectedPeriod = it }, { showAchievements = true }, Modifier.padding(padding))
    }
    if (showAchievements) {
        AchievementsSheet(viewState, onSave = {
            viewModel.selectBadge(it)
            showAchievements = false
        }, onDismiss = { showAchievements = false })
    }

    if (showShare) {
        AlertDialog(onDismissRequest = {
            showShare = false
        }, title = {
            Text("Share your listening")
        }, text = {
            Text("Create an image of ${summary.title.lowercase()}, with your lifetime level progress.")
        }, confirmButton = {
            TextButton(onClick = {
                export(false)
            }) { Text("Share image") }
        }, dismissButton = { TextButton(onClick = { export(true) }) { Text("Save image") } })
    }
}

@ContributesTo(AppScope::class)
interface ProfileGraph {
    val profileViewModel: ProfileViewModel
}

@ContributesTo(AppScope::class)
interface ProfileProvider {
    @Provides
    @IntoSet
    fun profileNavEntryProvider(): NavEntryProvider<*> =
        NavEntryProvider<Destination.Profile> { key ->
            NavEntry(key) { Profile() }
        }
}

@Composable
fun Profile() {
    val viewModel = retain<ProfileViewModel> { rootGraphAs<ProfileGraph>().profileViewModel }
    ProfileScreen(viewModel.viewState(), viewModel)
}
