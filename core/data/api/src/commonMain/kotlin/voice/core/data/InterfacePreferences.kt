package voice.core.data

import kotlinx.serialization.Serializable

@Serializable
public enum class InterfaceMode { MINIMAL, DEFAULT }

@Serializable
public enum class LibraryLayout(
    public val label: String,
) {
    ROW("Row"),
    WOOD_SHELF("Wood Shelf"),
    ADAPTIVE_SHELF("Adaptive Shelf"),
    CARD("2×2 Card"),
    GRID_2("2×2 Grid"),
    GRID_3("3×3 Grid"),
}

@Serializable
public enum class LibrarySort(
    public val label: String,
) {
    TITLE("Book title"),
    AUTHOR("Author"),
    ADDED("Date added"),
    PUBLISHED("Publishing date"),
}

@Serializable
public data class InterfacePreferences(
    val schemaVersion: Int = 0,
    val mode: InterfaceMode = InterfaceMode.DEFAULT,
    val layout: LibraryLayout = LibraryLayout.GRID_2,
    val sort: LibrarySort = LibrarySort.ADDED,
    val descending: Boolean = true,
)
