package voice.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.datetime.Instant

@Entity(tableName = "chapters2")
public data class Chapter(
  @PrimaryKey
  val id: ChapterId,
  val name: String?,
  val duration: Long,
  val fileLastModified: Instant,
  val markData: List<MarkData>,
  @ColumnInfo(defaultValue = "0")
  val parserVersion: Int = CHAPTER_PARSER_VERSION,
  @ColumnInfo(defaultValue = "NULL")
  val generatedMarkData: List<MarkData>? = null,
  @ColumnInfo(defaultValue = "NULL")
  val generatedMethod: String? = null,
  @ColumnInfo(defaultValue = "0")
  val useGeneratedMarks: Boolean = false,
) : Comparable<Chapter> {

  /** The marks playback and the UI use: generated ones when the listener chose them. */
  @Ignore
  val chapterMarks: List<ChapterMark> = parseMarkData(activeMarkData)

  @Ignore
  val originalChapterMarks: List<ChapterMark> = parseMarkData(markData)

  override fun compareTo(other: Chapter): Int {
    return id.compareTo(other.id)
  }
}

public val Chapter.activeMarkData: List<MarkData>
  get() = generatedMarkData?.takeIf { useGeneratedMarks } ?: markData

public val Chapter.hasGeneratedMarks: Boolean get() = !generatedMarkData.isNullOrEmpty()

/**
 * Bump when the scanner reads chapter metadata differently, so stored chapters are parsed again.
 * 1: per-sample QuickTime chapter tracks, co64, chapter track preferred over a truncated chpl.
 */
public const val CHAPTER_PARSER_VERSION: Int = 1

public fun Chapter.parseMarkData(markData: List<MarkData>): List<ChapterMark> {
  return try {
    val positions = markData.map { it.startMs }.toSet()
    val sorted = markData.filterNot { it.startMs - 1 in positions || it.startMs < 0 }
      .distinctBy { it.startMs }
      .sortedBy { it.startMs }
    val maxEndMs = (duration - 1).coerceAtLeast(1)
    if (sorted.isEmpty()) {
      return listOf(ChapterMark(name, 0L, maxEndMs))
    }

    val result = mutableListOf<ChapterMark>()
    for ((index, mark) in sorted.withIndex()) {
      val name = mark.name.ifBlank { "Chapter ${index + 1}" }
      val previous = result.lastOrNull()
      val next = sorted.getOrNull(index + 1)

      val endMs = if (next != null && next.startMs <= duration - 2) {
        next.startMs - 1
      } else {
        maxEndMs
      }

      if (previous == null) {
        result += ChapterMark(
          name = name,
          startMs = 0L,
          endMs = endMs,
        )
      } else if (previous.endMs + 1 < duration && previous.endMs + 1 < endMs) {
        result += ChapterMark(
          name = name,
          startMs = previous.endMs + 1,
          endMs = endMs,
        )
      }
    }
    result
  } catch (e: Exception) {
    throw IllegalStateException("Could not parse marks from $this", e)
  }
}

internal object ChapterIdSerializer : KSerializer<ChapterId> {

  override val descriptor: SerialDescriptor
    get() = PrimitiveSerialDescriptor("chapterId", PrimitiveKind.STRING)

  override fun deserialize(decoder: Decoder): ChapterId = ChapterId(decoder.decodeString())

  override fun serialize(
    encoder: Encoder,
    value: ChapterId,
  ) {
    encoder.encodeString(value.value)
  }
}
