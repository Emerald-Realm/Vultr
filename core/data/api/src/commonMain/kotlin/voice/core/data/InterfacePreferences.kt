package voice.core.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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

/** How covers look in every layout, in book details and in the player. */
@Serializable(with = ArtworkStyleSerializer::class)
public enum class ArtworkStyle(
    public val label: String,
) {
    DEFAULT("Default"),
    BOOK_SPINE("Book spine"),
    DISC("Disc"),
}

/** Vinyl was removed. A listener who used it gets the disc, and all other settings stay readable. */
internal object ArtworkStyleSerializer : KSerializer<ArtworkStyle> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ArtworkStyle", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: ArtworkStyle,
    ): Unit = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): ArtworkStyle {
        val name = decoder.decodeString()
        return if (name == "VINYL") ArtworkStyle.DISC else ArtworkStyle.entries.firstOrNull { it.name == name } ?: ArtworkStyle.DEFAULT
    }
}

@Serializable
public data class InterfacePreferences(
    val schemaVersion: Int = 0,
    val mode: InterfaceMode = InterfaceMode.DEFAULT,
    val layout: LibraryLayout = LibraryLayout.GRID_2,
    val sort: LibrarySort = LibrarySort.ADDED,
    val descending: Boolean = true,
    /** Only read by the migration to schema 2. "Off" is now [ArtworkStyle.DEFAULT]. */
    val artworkEnabled: Boolean = true,
    val artworkStyle: ArtworkStyle = ArtworkStyle.BOOK_SPINE,
    val rotateDisc: Boolean = true,
) {
    public fun migrated(): InterfacePreferences =
        copy(
            schemaVersion = CURRENT_SCHEMA,
            artworkEnabled = true,
            artworkStyle = if (artworkEnabled) artworkStyle else ArtworkStyle.DEFAULT,
        )

    public companion object {
        public const val CURRENT_SCHEMA: Int = 2
    }
}
