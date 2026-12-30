package voice.features.ebook

/** What Raven works out from a book: its chapter list, and the chapters that are not one whole file in the book. */
internal class ConvertedBook(
  val manifest: DocumentManifest,
  val chapters: Map<String, String>,
)

/**
 * A book that is read from the listener's own file. Chapters that Raven joins or cuts exist only
 * in memory, and are worked out the first time one is needed.
 */
internal class OpenBook(
  private val files: BookFiles,
  convert: () -> ConvertedBook,
) {
  private val converted by lazy(convert)

  fun manifest(): DocumentManifest = converted.manifest

  fun chapterHtml(path: String): String {
    files.read(path)?.let { return DocumentConverter.stripScripts(it.toString(Charsets.UTF_8)) }
    return checkNotNull(converted.chapters[path]) { "The book has no chapter $path" }
  }

  /** A picture, font or style sheet that a chapter uses. */
  fun resource(path: String): ByteArray? = files.read(path)
}
