package voice.core.scanner

import dev.zacsweers.metro.Inject
import voice.core.data.BookId
import voice.core.data.repo.BookRepository

/** Finds the cover again from the book's own folder or file, replacing the saved one. */
@Inject
public class CoverRefresher internal constructor(
  private val bookRepository: BookRepository,
  private val coverScanner: CoverScanner,
) {

  public suspend fun refresh(bookId: BookId): Boolean {
    bookRepository.updateBook(bookId) { it.copy(cover = null) }
    val book = bookRepository.get(bookId) ?: return false
    coverScanner.scan(listOf(book))
    return bookRepository.get(bookId)?.content?.cover != null
  }
}
