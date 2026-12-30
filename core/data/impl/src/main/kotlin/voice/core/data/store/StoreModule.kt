package voice.core.data.store

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import voice.core.data.BookId
import voice.core.data.GridMode
import voice.core.data.InterfacePreferences
import voice.core.data.RatingReminderState
import voice.core.data.ReaderProfile
import voice.core.data.ThemeMode
import voice.core.data.listening.ListeningStats
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.featureflag.FeatureFlagOverride
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@ContributesTo(AppScope::class)
public interface StoreModule {
    @Provides
    @SingleIn(AppScope::class)
    @InterfacePreferencesStore
    private fun interfacePreferences(
        factory: VoiceDataStoreFactory,
        context: Application,
    ): DataStore<InterfacePreferences> {
        return factory.create(
            InterfacePreferences.serializer(),
            InterfacePreferences(mode = initialInterfaceMode(context), artworkStyle = voice.core.data.ArtworkStyle.DEFAULT),
            "interfacePreferences",
            migrations = listOf(object : androidx.datastore.core.DataMigration<InterfacePreferences> {
                override suspend fun shouldMigrate(currentData: InterfacePreferences): Boolean = currentData.schemaVersion < InterfacePreferences.CURRENT_SCHEMA
                override suspend fun migrate(currentData: InterfacePreferences): InterfacePreferences = currentData.migrated()
                override suspend fun cleanUp() {}
            }),
        )
    }

    @Provides
    @SingleIn(AppScope::class)
    private fun sharedPreferences(context: Application): SharedPreferences =
        context.getSharedPreferences(
            "${context.packageName}_preferences",
            Context.MODE_PRIVATE,
        )

    @Provides
    @SingleIn(AppScope::class)
    @DarkThemeStore
    private fun themeMode(factory: VoiceDataStoreFactory): DataStore<ThemeMode> =
        factory.create(
            serializer = ThemeMode.serializer(),
            defaultValue = ThemeMode.FollowSystem,
            fileName = "themeMode",
        )

    @Provides
    @SingleIn(AppScope::class)
    @AutoRewindAmountStore
    private fun autoRewindAmount(
        factory: VoiceDataStoreFactory,
        sharedPreferences: SharedPreferences,
    ): DataStore<Int> =
        factory.int(
            fileName = "autoRewind",
            defaultValue = 2,
            migrations = listOf(intPrefsDataMigration(sharedPreferences, "AUTO_REWIND")),
        )

    @Provides
    @SingleIn(AppScope::class)
    @FadeOutStore
    private fun fadeOut(factory: VoiceDataStoreFactory): DataStore<Duration> =
        factory.create(
            fileName = "fadeOut",
            defaultValue = 10.seconds,
            serializer = Duration.serializer(),
        )

    @Provides
    @SingleIn(AppScope::class)
    @SeekTimeStore
    private fun seekTime(
        factory: VoiceDataStoreFactory,
        sharedPreferences: SharedPreferences,
    ): DataStore<Int> =
        factory.int(
            fileName = "seekTime",
            defaultValue = 20,
            migrations = listOf(intPrefsDataMigration(sharedPreferences, "SEEK_TIME")),
        )

    @Provides
    @SingleIn(AppScope::class)
    @SelectedBookCategoryStore
    // -1 means "no selection yet"; the library then falls back to the default category on first open.
    private fun selectedBookCategory(factory: VoiceDataStoreFactory): DataStore<Int> =
        factory.int(
            fileName = "selectedBookCategory",
            defaultValue = -1,
        )

    @Provides
    @SingleIn(AppScope::class)
    @SleepTimerPreferenceStore
    private fun sleepTimerPreference(factory: VoiceDataStoreFactory): DataStore<SleepTimerPreference> =
        factory.create(
            serializer = SleepTimerPreference.Companion.serializer(),
            fileName = "sleepTime3",
            defaultValue = SleepTimerPreference.Default,
        )

    @Provides
    @SingleIn(AppScope::class)
    @GridModeStore
    private fun gridMode(
        factory: VoiceDataStoreFactory,
        sharedPreferences: SharedPreferences,
    ): DataStore<GridMode> =
        factory.create(
            GridMode.serializer(),
            GridMode.FOLLOW_DEVICE,
            "gridMode",
            migrations =
                listOf(
                    PrefsDataMigration(
                        sharedPreferences,
                        key = "gridView",
                        getFromSharedPreferences = {
                            when (sharedPreferences.getString("gridView", null)) {
                                "LIST" -> GridMode.LIST
                                "GRID" -> GridMode.GRID
                                else -> GridMode.FOLLOW_DEVICE
                            }
                        },
                    ),
                ),
        )

    @Provides
    @SingleIn(AppScope::class)
    @OnboardingCompletedStore
    private fun onboardingCompleted(factory: VoiceDataStoreFactory): DataStore<Boolean> =
        factory.boolean("onboardingCompleted", defaultValue = false)

    @Provides
    @SingleIn(AppScope::class)
    @CurrentBookStore
    private fun currentBook(factory: VoiceDataStoreFactory): DataStore<BookId?> =
        factory.create(
            serializer = BookId.serializer().nullable,
            fileName = "currentBook",
            defaultValue = null,
        )

    @Provides
    @SingleIn(AppScope::class)
    @AmountOfBatteryOptimizationRequestedStore
    private fun amountOfBatteryOptimizationsRequestedStore(factory: VoiceDataStoreFactory): DataStore<Int> =
        factory.int("amountOfBatteryOptimizationsRequestedStore", 0)

    @Provides
    @SingleIn(AppScope::class)
    @ReviewDialogShownStore
    private fun reviewDialogShown(factory: VoiceDataStoreFactory): DataStore<Boolean> =
        factory.create(Boolean.serializer(), false, "reviewDialogShown")

    @Provides
    @SingleIn(AppScope::class)
    @AnalyticsConsentStore
    private fun analyticsConsent(factory: VoiceDataStoreFactory): DataStore<Boolean> =
        factory.boolean("analyticsConsent", defaultValue = false)

    @Provides
    @SingleIn(AppScope::class)
    @DeveloperMenuUnlockedStore
    private fun developerMenuUnlocked(factory: VoiceDataStoreFactory): DataStore<Boolean> =
        factory.boolean("developerMenuUnlocked", defaultValue = false)

    @Provides
    @SingleIn(AppScope::class)
    @ReaderProfileStore
    private fun readerProfile(factory: VoiceDataStoreFactory): DataStore<ReaderProfile> =
        factory.create(
            serializer = ReaderProfile.serializer(),
            defaultValue = ReaderProfile(),
            fileName = "readerProfile",
        )

    @Provides
    @SingleIn(AppScope::class)
    @ListeningStatsStore
    private fun listeningStats(factory: VoiceDataStoreFactory): DataStore<ListeningStats> =
        factory.create(
            serializer = ListeningStats.serializer(),
            defaultValue = ListeningStats(),
            fileName = "listeningStats",
        )

    @Provides
    @SingleIn(AppScope::class)
    @RatingReminderStateStore
    private fun ratingReminderState(factory: VoiceDataStoreFactory): DataStore<RatingReminderState> =
        factory.create(
            serializer = RatingReminderState.serializer(),
            defaultValue = RatingReminderState(),
            fileName = "ratingReminderState",
        )

    @Provides
    @SingleIn(AppScope::class)
    @FeatureFlagOverridesStore
    private fun featureFlagOverrides(factory: VoiceDataStoreFactory): DataStore<Map<String, FeatureFlagOverride>> =
        factory.create(
            serializer = MapSerializer(String.serializer(), FeatureFlagOverride.serializer()),
            defaultValue = emptyMap(),
            fileName = "featureFlagOverrides",
        )
}
