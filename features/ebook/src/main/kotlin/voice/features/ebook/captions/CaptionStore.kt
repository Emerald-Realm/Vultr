package voice.features.ebook.captions

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import voice.core.data.BookId
import voice.core.data.Chapter
import java.io.File
import java.security.MessageDigest

/**
 * Keeps the text that was already made, so a chapter that was read before opens at once and costs
 * no battery. It holds text and times only, never audio. An hour of speech is about 100 KB.
 */
@SingleIn(AppScope::class)
@Inject
class CaptionStore(context: Context) {

  private val root = File(context.filesDir, "captions")

  suspend fun load(
    bookId: BookId,
    chapter: Chapter,
  ): List<CaptionChunk> = withContext(Dispatchers.IO) {
    val file = file(bookId, chapter)
    if (!file.exists()) return@withContext emptyList()
    file.useLines { lines -> lines.mapNotNull(CaptionText::decode).toList() }
  }

  fun append(
    bookId: BookId,
    chapter: Chapter,
    chunk: CaptionChunk,
  ) {
    val file = file(bookId, chapter)
    file.parentFile?.mkdirs()
    file.appendText(CaptionText.encode(chunk) + "\n")
  }

  suspend fun clear() {
    withContext(Dispatchers.IO) { val _ = root.deleteRecursively() }
  }

  suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
    root.walk().filter { it.isFile }.sumOf { it.length() }
  }

  /**
   * Deletes the text of books that left the library. A folder can be missing for a short time, for
   * example an SD card, so text that was used in the last 30 days stays. The text of models that
   * Raven no longer has goes at once.
   */
  suspend fun tidyUp(books: Collection<BookId>) = withContext(Dispatchers.IO) {
    val known = books.map { key(it.value) }.toSet()
    val old = System.currentTimeMillis() - KEEP_MS
    root.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }
      .filter { it.name != CaptionModel.id }
      .forEach { it.deleteRecursively() }
    root.listFiles().orEmpty()
      .filter { folder -> folder.name !in known && folder.walk().maxOf { it.lastModified() } < old }
      .forEach { it.deleteRecursively() }
  }

  private fun folder(bookId: BookId) = File(root, key(bookId.value))

  // A changed audio file has other times, so its date is part of the name.
  private fun file(
    bookId: BookId,
    chapter: Chapter,
  ) = File(folder(bookId), "${CaptionModel.id}/${key("${chapter.id.value} ${chapter.fileLastModified.toEpochMilliseconds()}")}.txt")

  private fun key(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

  private companion object {
    const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
  }
}
