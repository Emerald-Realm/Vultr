package voice.core.data.repo

import voice.core.data.CHAPTER_PARSER_VERSION
import voice.core.data.Chapter
import voice.core.data.ChapterId
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.Instant

public interface ChapterRepo {
  public suspend fun get(id: ChapterId): Chapter?

  public suspend fun put(chapter: Chapter)

  /** Emits a chapter id each time the marks used for playback change. */
  public val marksChanged: Flow<ChapterId>
}

public suspend inline fun ChapterRepo.getOrPut(
  id: ChapterId,
  lastModified: Instant,
  defaultValue: () -> Chapter?,
): Chapter? {
  val chapter = get(id)
  if (chapter != null && chapter.fileLastModified == lastModified && chapter.parserVersion >= CHAPTER_PARSER_VERSION) {
    return chapter
  }
  val parsed = defaultValue() ?: return null
  // A re-parse of an unchanged file keeps the listener's generated chapters.
  val keepGenerated = chapter != null && chapter.fileLastModified == lastModified
  val result = if (keepGenerated) {
    parsed.copy(
      generatedMarkData = chapter.generatedMarkData,
      generatedMethod = chapter.generatedMethod,
      useGeneratedMarks = chapter.useGeneratedMarks,
    )
  } else {
    parsed
  }
  put(result)
  return result
}
