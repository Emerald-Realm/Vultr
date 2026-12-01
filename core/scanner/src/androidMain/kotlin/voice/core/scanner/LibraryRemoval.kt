package voice.core.scanner

import dev.zacsweers.metro.Inject
import voice.core.data.BookId
import voice.core.data.repo.BookContentRepo

/**
 * Takes a book out of the library without touching its files. Scans skip it from now on; the
 * folder's import review can bring it back.
 */
@Inject
public class LibraryRemoval(
  private val excludedBooks: ExcludedBooks,
  private val contentRepo: BookContentRepo,
) {

  public suspend fun remove(id: BookId) {
    excludedBooks.exclude(listOf(id.value))
    val content = contentRepo.get(id) ?: return
    contentRepo.put(content.copy(isActive = false))
  }
}
