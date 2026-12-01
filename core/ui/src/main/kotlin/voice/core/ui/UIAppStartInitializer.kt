package voice.core.ui

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.datastore.core.DataStore
import coil.Coil
import coil.ImageLoader
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import voice.core.data.ThemeMode
import voice.core.data.store.DarkThemeStore
import voice.core.initializer.AppInitializer

@ContributesIntoSet(AppScope::class)
class UIAppStartInitializer(
    private val application: Application,
    @DarkThemeStore
    private val themeModeStore: DataStore<ThemeMode>,
    private val scope: CoroutineScope,
) : AppInitializer {
    override fun onAppStart() {
        Coil.setImageLoader(
            ImageLoader
                .Builder(application)
                .components { add(coil.decode.SvgDecoder.Factory()) }
                .addLastModifiedToFileCacheKey(false)
                .build(),
        )
        themeModeStore.data
            .distinctUntilChanged()
            .onEach { themeMode ->
                val nightMode =
                    when (themeMode) {
                        ThemeMode.FollowSystem -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                        ThemeMode.Light -> AppCompatDelegate.MODE_NIGHT_NO
                        ThemeMode.Dark -> AppCompatDelegate.MODE_NIGHT_YES
                    }
                AppCompatDelegate.setDefaultNightMode(nightMode)
            }.launchIn(scope)
    }
}
