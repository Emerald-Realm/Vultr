package voice.features.settings

import voice.core.data.GridMode
import voice.core.data.ThemeMode
import java.time.LocalTime

interface SettingsListener {
    fun onModeRowClick()

    fun setInterfaceMode(mode: voice.core.data.InterfaceMode)

    fun setLibraryLayout(layout: voice.core.data.LibraryLayout)

    fun onArtworkStyleRowClick()

    fun setArtwork(
        style: voice.core.data.ArtworkStyle,
        rotateDisc: Boolean,
    )

    fun close()

    fun onThemeRowClick()

    fun setThemeMode(themeMode: ThemeMode)

    fun openWebsite()

    fun openTermsOfService()

    fun openPrivacyPolicy()

    fun openOpenSourceLicenses()

    fun openRateApp()

    fun toggleGrid()

    fun onLayoutRowClick()

    fun setGridMode(gridMode: GridMode)

    fun seekAmountChanged(seconds: Int)

    fun onSeekAmountRowClick()

    fun autoRewindAmountChang(seconds: Int)

    fun onAutoRewindRowClick()

    fun dismissDialog()

    fun getSupport()

    fun suggestIdea()

    fun openBugReport()

    fun openTranslations()

    fun openFaq()

    fun setAutoSleepTimer(checked: Boolean)

    fun setAutoSleepTimerStart(time: LocalTime)

    fun setAutoSleepTimerEnd(time: LocalTime)

    fun toggleAnalytics()

    fun openFolderPicker()

    fun onAppVersionClick()

    fun openProfile()

    fun openDeveloperMenu()

    fun openBookImport()

    companion object {
        fun noop() =
            object : SettingsListener {
                override fun onModeRowClick() {}

                override fun setInterfaceMode(mode: voice.core.data.InterfaceMode) {}

                override fun setLibraryLayout(layout: voice.core.data.LibraryLayout) {}

                override fun onArtworkStyleRowClick() {}

                override fun setArtwork(
                    style: voice.core.data.ArtworkStyle,
                    rotateDisc: Boolean,
                ) {}

                override fun close() {}

                override fun onThemeRowClick() {}

                override fun setThemeMode(themeMode: ThemeMode) {}

                override fun openWebsite() {}

                override fun openTermsOfService() {}

                override fun openPrivacyPolicy() {}

                override fun openOpenSourceLicenses() {}

                override fun openRateApp() {}

                override fun toggleGrid() {}

                override fun onLayoutRowClick() {}

                override fun setGridMode(gridMode: GridMode) {}

                override fun seekAmountChanged(seconds: Int) {}

                override fun onSeekAmountRowClick() {}

                override fun autoRewindAmountChang(seconds: Int) {}

                override fun onAutoRewindRowClick() {}

                override fun dismissDialog() {}

                override fun getSupport() {}

                override fun suggestIdea() {}

                override fun openBugReport() {}

                override fun openTranslations() {}

                override fun openFaq() {}

                override fun setAutoSleepTimer(checked: Boolean) {}

                override fun setAutoSleepTimerStart(time: LocalTime) {}

                override fun setAutoSleepTimerEnd(time: LocalTime) {}

                override fun toggleAnalytics() {}

                override fun openFolderPicker() {}

                override fun onAppVersionClick() {}

                override fun openProfile() {}

                override fun openDeveloperMenu() {}

                override fun openBookImport() {}
            }
    }
}
