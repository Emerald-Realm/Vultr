package voice.features.ebook

/** What Raven works out from a book: its chapter list, and the chapters that are not one whole file in the book. */
internal class ConvertedBook(
  val manifest: DocumentManifest,
  val chapters: Map<String, String>,
)

/**
 * A book that is read from the listener's own file. Chapters that Raven joins or cuts exist only
 * in memory. [saved] tells where their text is, so one chapter opens without reading the whole book.
 */
internal class OpenBook(
  private val files: BookFiles,
  saved: DocumentManifest? = null,
  private val isCurrent: () -> Boolean = { true },
  convert: () -> ConvertedBook,
) {
  private val converted by lazy(convert)

  private val parts = saved?.takeIf { it.edition != null && it.edition == files.edition }
    ?.chapters.orEmpty().filter { it.parts.isNotEmpty() }.associate { it.file to it.parts }

  fun manifest(): DocumentManifest = converted.manifest

  /** False when the listener's file changed or is gone since the book was opened. */
  fun isCurrent(): Boolean = isCurrent.invoke()

  fun chapterHtml(path: String): String {
    files.read(path)?.let { return DocumentConverter.stripScripts(it.toString(Charsets.UTF_8)) }
    parts[path]?.let { found -> return EpubChapters.join(found) { DocumentConverter.fileText(files, it) } }
    return checkNotNull(converted.chapters[path]) { "The book has no chapter $path" }
  }

  /** A picture, font or style sheet that a chapter uses. */
  fun resource(path: String): ByteArray? = files.read(path)
}
