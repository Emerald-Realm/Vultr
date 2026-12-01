package voice.core.data.ebook

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A document the listener imported for reading. The file stays where the listener keeps it.
 * Raven stores only its URI and derived data (extracted chapters, covers) that it can rebuild.
 */
@Entity(tableName = "source_documents")
public data class SourceDocument(
  @PrimaryKey val id: String,
  val sourceUri: String,
  val format: String,
  val title: String,
  val author: String?,
  val coverPath: String?,
  val coverWidth: Int?,
  val coverHeight: Int?,
  val chapterCount: Int,
  val sizeBytes: Long,
  val addedAt: Long,
  @androidx.room.ColumnInfo(defaultValue = "NULL")
  val description: String? = null,
  @androidx.room.ColumnInfo(defaultValue = "NULL")
  val year: Int? = null,
)

public object Libraries {
  public const val EBOOK: String = "ebook"
  public const val AUDIOBOOK: String = "audiobook"
}

/** A document can belong to one or both libraries without a second copy of the source. */
@Entity(tableName = "library_memberships", primaryKeys = ["documentId", "library"])
public data class LibraryMembership(
  val documentId: String,
  val library: String,
  val addedAt: Long,
)

/** Reading progress, kept apart from listening progress on purpose. */
@Entity(tableName = "reading_progress")
public data class ReadingProgress(
  @PrimaryKey val documentId: String,
  val chapterIndex: Int,
  val chapterFraction: Float,
  val pdfPage: Int,
  val pdfMode: String,
  val progress: Float,
  val lastOpenedAt: Long,
)

/** Reading settings as JSON. The key "global" holds the defaults; a document id holds an override. */
@Entity(tableName = "reading_settings")
public data class ReadingSettingsRow(
  @PrimaryKey val key: String,
  val json: String,
)

/** An audiobook made from a document with text to speech. */
@Entity(tableName = "audiobook_conversions")
public data class AudiobookConversion(
  @PrimaryKey val id: String,
  val documentId: String,
  val audiobookFolderUri: String,
  val chapterIndices: String,
  val voiceName: String?,
  val status: String,
  val completedChapters: Int,
  val totalChapters: Int,
  val createdAt: Long,
)

@Dao
public interface EbookDao {

  @Query(
    "SELECT d.* FROM source_documents d INNER JOIN library_memberships m ON m.documentId = d.id " +
      "WHERE m.library = :library ORDER BY d.addedAt DESC",
  )
  public fun documentsIn(library: String): Flow<List<SourceDocument>>

  @Query("SELECT * FROM source_documents WHERE id = :id")
  public suspend fun document(id: String): SourceDocument?

  @Query("SELECT * FROM source_documents")
  public suspend fun allDocuments(): List<SourceDocument>

  @Query("SELECT * FROM source_documents WHERE id = :id")
  public fun documentFlow(id: String): Flow<SourceDocument?>

  @Query("SELECT * FROM source_documents WHERE sourceUri = :uri LIMIT 1")
  public suspend fun documentBySource(uri: String): SourceDocument?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putDocument(document: SourceDocument)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putMembership(membership: LibraryMembership)

  @Query("DELETE FROM library_memberships WHERE documentId = :documentId AND library = :library")
  public suspend fun removeMembership(
    documentId: String,
    library: String,
  )

  @Query("SELECT library FROM library_memberships WHERE documentId = :documentId")
  public suspend fun libraries(documentId: String): List<String>

  @Query("SELECT * FROM reading_progress")
  public fun allProgress(): Flow<List<ReadingProgress>>

  @Query("SELECT * FROM reading_progress WHERE documentId = :documentId")
  public suspend fun progress(documentId: String): ReadingProgress?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putProgress(progress: ReadingProgress)

  @Query("SELECT * FROM reading_settings WHERE `key` = :key")
  public suspend fun settings(key: String): ReadingSettingsRow?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putSettings(row: ReadingSettingsRow)

  @Query("DELETE FROM reading_settings WHERE `key` = :key")
  public suspend fun deleteSettings(key: String)

  @Query("SELECT * FROM audiobook_conversions ORDER BY createdAt DESC")
  public fun allConversions(): Flow<List<AudiobookConversion>>

  @Query("SELECT * FROM audiobook_conversions WHERE documentId = :documentId ORDER BY createdAt DESC")
  public fun conversions(documentId: String): Flow<List<AudiobookConversion>>

  @Query("SELECT * FROM audiobook_conversions WHERE id = :id")
  public suspend fun conversion(id: String): AudiobookConversion?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  public suspend fun putConversion(conversion: AudiobookConversion)

  @Query("DELETE FROM audiobook_conversions WHERE documentId = :documentId")
  public suspend fun deleteConversions(documentId: String)
}
