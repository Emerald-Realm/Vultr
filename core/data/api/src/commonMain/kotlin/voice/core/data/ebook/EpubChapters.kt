package voice.core.data.ebook

import kotlinx.serialization.Serializable

/** One line of the book's own table of contents. [path] is relative to the EPUB root. */
public data class TocEntry(
  public val title: String,
  public val path: String,
  public val fragment: String?,
)

/**
 * Builds reader chapters from the book's table of contents, the way other readers list them.
 *
 * The spine is only the order of files, and files are not chapters: converters split long
 * chapters into several files, put many chapters in one file, and list some files twice.
 * Each table-of-contents entry starts a chapter. A file with no entry continues the chapter
 * before it, and a file that holds several entries is cut at each entry's anchor.
 */
public object EpubChapters {

  public fun build(
    spine: List<String>,
    toc: List<TocEntry>,
    read: (String) -> String,
    write: (String, String) -> Unit,
  ): List<ManifestChapter> {
    val files = spine.distinct()
    val inSpine = files.toSet()
    val entriesByFile = toc.filter { it.path in inSpine }.groupBy { it.path }
    val inferHeadings = entriesByFile.isEmpty()

    val drafts = mutableListOf<Draft>()
    files.forEach { path ->
      val html = read(path)
      val body = bodyRange(html)
      val cuts = chapterStarts(html, body, entriesByFile[path].orEmpty(), inferHeadings)
      val first = cuts.firstOrNull()?.cut ?: Boundary(body.last)
      if (first.offset > body.first) {
        val prefix = html.substring(body.first, first.offset)
        if (hasContent(prefix, includeImages = inferHeadings || drafts.isNotEmpty())) {
          val part = Part(path, Boundary(body.first), first, whole = cuts.isEmpty())
          if (drafts.isEmpty() || inferHeadings) {
            val fallback = if (inferHeadings) "Section ${drafts.size + 1}" else "Opening"
            drafts += Draft(headingOf(prefix) ?: fallback, mutableListOf(part))
          } else {
            drafts.last().parts += part
          }
        }
      }
      cuts.forEachIndexed { index, (start, title) ->
        val end = cuts.getOrNull(index + 1)?.cut ?: Boundary(body.last)
        val whole = start.offset == body.first && end.offset == body.last
        drafts += Draft(title, mutableListOf(Part(path, start, end, whole)))
      }
    }
    return drafts.mapIndexed { index, draft -> draft.toChapter(index, read, write) }
  }

  private data class Part(
    val path: String,
    val start: Boundary,
    val end: Boundary,
    val whole: Boolean,
  )

  private data class Draft(
    val title: String,
    val parts: MutableList<Part>,
  ) {
    public fun toChapter(
      index: Int,
      read: (String) -> String,
      write: (String, String) -> Unit,
    ): ManifestChapter {
      val only = parts.singleOrNull()
      if (only != null && only.whole) return ManifestChapter(title, only.path)
      // A joined chapter lives next to its first file, so the book's relative links to images
      // and style sheets still work.
      val dir = parts.first().path.substringBeforeLast('/', "")
      val path = (if (dir.isEmpty()) "" else "$dir/") + "raven_chapter_${index.toString().padStart(4, '0')}.html"
      val places = parts.map { part ->
        ChapterPart(
          path = part.path,
          start = part.start.offset,
          end = part.end.offset,
          reopen = part.start.parents.map { TagPlace(it.start, it.end) },
          close = part.end.parents.asReversed().map { it.name },
        )
      }
      write(path, join(places, read))
      return ManifestChapter(title, path, places)
    }
  }

  /** The page of a chapter that is not one whole file. [read] gives the same text that [build] got. */
  public fun join(
    parts: List<ChapterPart>,
    read: (String) -> String,
  ): String {
    val frame = read(parts.first().path)
    val body = bodyRange(frame)
    val text = StringBuilder(frame.substring(0, body.first))
    parts.forEach { part ->
      val html = if (part.path == parts.first().path) frame else read(part.path)
      part.reopen.forEach { text.append(html, it.start, it.end) }
      text.append(html, part.start, part.end)
      part.close.forEach { text.append("</").append(it).append('>') }
    }
    return text.append(frame, body.last, frame.length).toString()
  }

  /** From just after the body's opening tag to the closing tag. */
  internal fun bodyRange(html: String): IntRange {
    val open = Regex("<body\\b[^>]*>", RegexOption.IGNORE_CASE).find(html)
    val start = open?.range?.last?.plus(1) ?: 0
    val close = html.lastIndexOf("</body", ignoreCase = true).takeIf { it >= start } ?: html.length
    return start..close
  }

  private fun hasContent(html: String, includeImages: Boolean): Boolean =
    includeImages && Regex("<(img|svg|image)\\b", RegexOption.IGNORE_CASE).containsMatchIn(html) ||
      cleanText(html.replace(Regex("<(style|script)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")).isNotBlank()

  private fun headingOf(html: String): String? = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    .find(html)?.groupValues?.get(1)?.let { decodeEntities(cleanText(it)) }?.takeIf { it.isNotBlank() && it.length < 120 }

  /**
   * Reads an EPUB 3 nav document or an EPUB 2 NCX, in reading order, nested entries included.
   * [tocPath] is the TOC file's path from the EPUB root; links in it are relative to it.
   */
  public fun tocEntries(
    xml: String,
    tocPath: String,
  ): List<TocEntry> {
    val dir = tocPath.substringBeforeLast('/', "")
    val source = xml.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
    val navMap = Regex("""<(?:[\w.-]+:)?navMap\b[^>]*>(.*?)</(?:[\w.-]+:)?navMap\s*>""", RegexOption.DOT_MATCHES_ALL).find(source)
    val links = if (navMap != null) {
      Regex(
        """<(?:[\w.-]+:)?navLabel\b[^>]*>\s*<(?:[\w.-]+:)?text\b[^>]*>(.*?)</(?:[\w.-]+:)?text>\s*</(?:[\w.-]+:)?navLabel>\s*<(?:[\w.-]+:)?content\b[^>]*\ssrc\s*=\s*["']([^"']+)["']""",
        RegexOption.DOT_MATCHES_ALL,
      ).findAll(navMap.groupValues[1]).map { it.groupValues[2] to it.groupValues[1] }
    } else {
      val options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
      val navs = Regex("""<(?:[\w.-]+:)?nav\b([^>]*)>(.*?)</(?:[\w.-]+:)?nav\s*>""", options).findAll(source).toList()
      val kind = Regex("""\s(?:epub:type|role)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
      val nav = navs.firstOrNull { tag ->
        kind.findAll(tag.groupValues[1]).any { attr ->
          attr.groupValues[1].split(Regex("""\s+""")).any { it == "toc" || it == "doc-toc" }
        }
      } ?: navs.firstOrNull { !kind.containsMatchIn(it.groupValues[1]) }
      val content = nav?.groupValues?.get(2) ?: if (navs.isEmpty() && !tocPath.endsWith(".ncx", true)) source else return emptyList()
      Regex("""<(?:[\w.-]+:)?a\b[^>]*\shref\s*=\s*["']([^"']+)["'][^>]*>(.*?)</(?:[\w.-]+:)?a\s*>""", options)
        .findAll(content).map { it.groupValues[1] to it.groupValues[2] }
    }
    return links.mapNotNull { (raw, label) ->
        val href = decodeEntities(raw)
        if (href.startsWith("//") || ':' in href.substringBefore('/').substringBefore('#')) return@mapNotNull null
        val name = decodeHref(href.substringBefore('#').substringBefore('?'))
        TocEntry(
          title = decodeEntities(cleanText(label)),
          path = if (name.isEmpty()) tocPath else resolve(dir, name),
          fragment = href.substringAfter('#', "").ifBlank { null }?.let(::decodeHref),
        )
      }
      .filter { it.title.isNotBlank() && it.path.isNotBlank() }
      .distinctBy { it.path to it.fragment }.toList()
  }

  /** Joins a relative link to its folder and removes "." and ".." steps. */
  public fun resolve(
    dir: String,
    href: String,
  ): String {
    val parts = mutableListOf<String>()
    val path = if (href.startsWith('/')) href else "$dir/$href"
    path.split('/').forEach { part ->
      when (part) {
        "", "." -> Unit
        ".." -> parts.removeLastOrNull()
        else -> parts += part
      }
    }
    return parts.joinToString("/")
  }

  private fun cleanText(html: String): String = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

  private fun scalar(code: Int): String = when (code) {
    in 0xD800..0xDFFF -> "�"
    in 0..0xFFFF -> code.toChar().toString()
    in 0x10000..0x10FFFF -> ((code shr 10) + 0xD7C0).toChar().toString() + ((code and 1023) + 0xDC00).toChar()
    else -> "�"
  }

  public fun decodeHref(href: String): String {
    if ('%' !in href) return href
    val bytes = href.encodeToByteArray()
    var i = 0
    var size = 0
    while (i < bytes.size) {
      if (bytes[i] == 37.toByte()) {
        if (i + 2 >= bytes.size) return href
        val code = bytes.decodeToString(i + 1, i + 3).toIntOrNull(16) ?: return href
        bytes[size++] = code.toByte()
        i += 3
      } else {
        bytes[size++] = bytes[i++]
      }
    }
    return bytes.decodeToString(0, size)
  }

  public fun decodeEntities(text: String): String = if ('&' !in text) text.trim() else text
    .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { code -> scalar(code) } ?: it.value }
    .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { code -> scalar(code) } ?: it.value }
    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
    .replace("&amp;", "&")
    .trim()
}

@Serializable
public data class ManifestChapter(
  public val title: String,
  /** Path relative to the document's work directory. */
  public val file: String,
  /** Where the chapter's text is in the book, for a chapter that is not one whole file. */
  public val parts: List<ChapterPart> = emptyList(),
)

/** A piece of one file. [reopen] and [close] are the tags around the piece that a cut went through. */
@Serializable
public data class ChapterPart(
  public val path: String,
  public val start: Int,
  public val end: Int,
  public val reopen: List<TagPlace> = emptyList(),
  public val close: List<String> = emptyList(),
)

@Serializable
public data class TagPlace(
  public val start: Int,
  public val end: Int,
)
