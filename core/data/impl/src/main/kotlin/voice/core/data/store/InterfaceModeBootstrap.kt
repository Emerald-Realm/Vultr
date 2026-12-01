package voice.core.data.store

import android.content.Context
import java.io.File
import voice.core.data.InterfaceMode

// Capture legacy data before startup scanners can create an empty database on a fresh install.
public fun initializeInterfaceMode(context: Context) {
    val marker = context.getSharedPreferences("interfaceModeBootstrap", Context.MODE_PRIVATE)
    if (marker.contains("legacyInstall")) return
    val existing = listOf("gridMode", "currentBook", "onboardingCompleted").any {
        File(context.filesDir, "datastore/$it").exists()
    } || context.getDatabasePath("autoBookDB").exists()
    check(marker.edit().putBoolean("legacyInstall", existing).commit()) { "Unable to persist interface migration" }
}

internal fun initialInterfaceMode(context: Context): InterfaceMode =
    if (context.getSharedPreferences("interfaceModeBootstrap", Context.MODE_PRIVATE).getBoolean("legacyInstall", true)) {
        InterfaceMode.MINIMAL
    } else {
        InterfaceMode.DEFAULT
    }
