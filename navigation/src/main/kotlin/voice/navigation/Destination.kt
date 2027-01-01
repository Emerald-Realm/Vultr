package voice.navigation

import android.content.Intent
import android.net.Uri
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import voice.core.common.serialization.UriSerializer
import voice.core.data.BookId

sealed interface Destination {
    @Serializable
    data class Playback(
        val bookId: BookId,
    ) : Compose {
        override val trackingName: String get() = "Playback"
    }

    @Serializable
    data class BookDetails(
        val bookId: BookId,
    ) : Compose {
        override val trackingName: String get() = "BookDetails"
    }

    @Serializable
    data class EditBook(
        val bookId: BookId,
    ) : Compose {
        override val trackingName: String get() = "EditBook"
    }

    @Serializable
    data class CoverFromInternet(
        val bookId: BookId,
    ) : Compose {
        override val trackingName: String get() = "CoverFromInternet"
    }

    data class Website(
        val url: String,
    ) : Destination

    @Serializable
    data class EditCover(
        val bookId: BookId,
        val cover:
            @Serializable(with = UriSerializer::class)
            Uri,
    ) : Compose {
        override val trackingName: String get() = "EditCover"
    }

    data class Activity(
        val intent: Intent,
    ) : Destination

    @Serializable
    sealed interface Compose :
        Destination,
        NavKey {
        val trackingName: String
    }

    @Serializable
    data object Settings : Compose {
        override val trackingName: String get() = "Settings"
    }

    @Serializable
    data object Profile : Compose {
        override val trackingName: String get() = "Profile"
    }

    @Serializable
    data object DeveloperSettings : Compose {
        override val trackingName: String get() = "DeveloperSettings"
    }

    @Serializable
    data object LibrarySearch : Compose {
        override val trackingName: String get() = "LibrarySearch"
    }

    @Serializable
    data object BookOverview : Compose {
        override val trackingName: String get() = "BookOverview"
    }

    @Serializable
    data object FolderPicker : Compose {
        override val trackingName: String get() = "FolderPicker"
    }

    @Serializable
    data class SelectFolderType(
        val uri:
            @Serializable(with = UriSerializer::class)
            Uri,
        val origin: Origin,
    ) : Compose {
        override val trackingName: String = "SelectFolderType"
    }

    @Serializable
    data object OnboardingWelcome : Compose {
        override val trackingName: String get() = "OnboardingWelcome"
    }

    @Serializable
    data object EbookLibrary : Compose {
        override val trackingName: String get() = "EbookLibrary"
    }

    @Serializable
    data class EbookDetails(
        val documentId: String,
    ) : Compose {
        override val trackingName: String get() = "EbookDetails"
    }

    @Serializable
    data class EbookEdit(
        val documentId: String,
    ) : Compose {
        override val trackingName: String get() = "EbookEdit"
    }

    @Serializable
    data class EbookReader(
        val documentId: String,
    ) : Compose {
        override val trackingName: String get() = "EbookReader"
    }

    @Serializable
    data object CombinedLibrary : Compose {
        override val trackingName: String get() = "CombinedLibrary"
    }

    @Serializable
    data object Conversions : Compose {
        override val trackingName: String get() = "Conversions"
    }

    @Serializable
    data object Voices : Compose {
        override val trackingName: String get() = "Voices"
    }

    @Serializable
    data object Captions : Compose {
        override val trackingName: String get() = "Captions"
    }

    @Serializable
    data object EbookImportSettings : Compose {
        override val trackingName: String get() = "EbookImportSettings"
    }

    /** Books found in [folders], or the picked [files], each with a tick, before they are imported. */
    @Serializable
    data class ImportBooks(
        val folders: List<String>,
        val onlyNew: Boolean,
        val next: ImportNext,
        val files: List<String> = emptyList(),
    ) : Compose {
        override val trackingName: String get() = "ImportBooks"
    }

    /** Where the app goes after an import. */
    @Serializable
    enum class ImportNext {
        Library,
        AddEbooks,
        FinishOnboarding,
    }

    /** The onboarding step after audiobooks: a folder of e-books, or skip. */
    @Serializable
    data object AddEbooks : Compose {
        override val trackingName: String get() = "AddEbooks"
    }

    data object BatteryOptimization : Destination

    @Serializable
    data class AddContent(
        val origin: Origin,
    ) : Compose {
        override val trackingName: String = "AddContent"
    }
}
