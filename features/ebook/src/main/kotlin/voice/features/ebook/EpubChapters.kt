package voice.features.ebook

/** One line of the book's own table of contents. [path] is relative to the EPUB root. */
internal data class TocEntry(
  val title: String,
  val path: String,
  val fragment: String?,
)

/**
 * Builds reader chapters from the book's table of contents, the way other readers list them.
 *
 * The spine is only the order of files, and files are not chapters: converters split long
 * chapters into several files, put many chapters in one file, and list some files twice.
 * Each table-of-contents entry starts a chapter. A file with no entry continues the chapter
 * before it, and a file that holds several entries is cut at each entry's anchor.
 */
internal object EpubChapters {

  fun build(
    spine: List<String>,
    toc: List<TocEntry>,
    read: (String) -> String,
    write: (String, String) -> Unit,
  ): List<ManifestChapter> {
    val files = spine.distinct()
    val inSpine = files.toSet()
    val entriesByFile = toc.filter { it.path in inSpine }.groupBy { it.path }
    if (entriesByFile.isEmpty()) return spineOnly(files, read)

    val drafts = mutableListOf<Draft>()
    files.forEach { path ->
      val html = read(path)
      val body = bodyRange(html)
      val cuts = entriesByFile[path].orEmpty()
        .map { entry -> anchorOffset(html, entry.fragment, body) to entry.title }
        .sortedBy { it.first }
        .distinctBy { it.first }
      val firstCut = cuts.firstOrNull()?.first ?: body.last
      if (firstCut > body.first && hasContent(html.substring(body.first, firstCut))) {
        val part = Part(path, body.first, firstCut, whole = cuts.isEmpty())
        if (drafts.isEmpty()) {
          drafts += Draft(headingOf(html.substring(body.first, firstCut)) ?: "Opening", mutableListOf(part))
        } else {
          drafts.last().parts += part
        }
      }
      cuts.forEachIndexed { index, (start, title) ->
        val end = cuts.getOrNull(index + 1)?.first ?: body.last
        drafts += Draft(title, mutableListOf(Part(path, start, end, whole = start == body.first && end == body.last)))
      }
    }
    return drafts.mapIndexed { index, draft -> draft.toChapter(index, read, write) }
  }

  private data class Part(
    val path: String,
    val start: Int,
    val end: Int,
    val whole: Boolean,
  )

  private data class Draft(
    val title: String,
    val parts: MutableList<Part>,
  ) {
    fun toChapter(
      index: Int,
      read: (String) -> String,
      write: (String, String) -> Unit,
    ): ManifestChapter {
      val only = parts.singleOrNull()
      if (only != null && only.whole) return ManifestChapter(title, only.path)
      // A joined chapter lives next to its first file, so the book's relative links to images
      // and style sheets still work.
      val first = parts.first()
      val firstHtml = read(first.path)
      val head = firstHtml.substring(0, bodyRange(firstHtml).first)
      val text = StringBuilder(head)
      parts.forEach { part -> text.append(read(part.path), part.start, part.end) }
      text.append("</body></html>")
      val dir = first.path.substringBeforeLast('/', "")
      val path = (if (dir.isEmpty()) "" else "$dir/") + "raven_chapter_%04d.html".format(index)
      write(path, text.toString())
      return ManifestChapter(title, path)
    }
  }

  /** Each file is a chapter, for a book without a usable table of contents. */
  private fun spineOnly(
    files: List<String>,
    read: (String) -> String,
  ): List<ManifestChapter> {
    var count = 0
    return files.mapNotNull { path ->
      val html = read(path)
      val body = bodyRange(html)
      val inner = html.substring(body.first, body.last)
      if (!hasContent(inner)) return@mapNotNull null
      count++
      ManifestChapter(headingOf(inner) ?: "Section $count", path)
    }
  }

  /** From just after the body's opening tag to the closing tag. */
  internal fun bodyRange(html: String): IntRange {
    val open = Regex("<body\\b[^>]*>", RegexOption.IGNORE_CASE).find(html)
    val start = open?.range?.last?.plus(1) ?: 0
    val close = html.lastIndexOf("</body", ignoreCase = true).takeIf { it >= start } ?: html.length
    return start..close
  }

  /**
   * Where the element with this id starts. Wrapping tags that open right before it move with it,
   * so the cut does not leave an empty box behind.
   */
  internal fun anchorOffset(
    html: String,
    fragment: String?,
    body: IntRange,
  ): Int {
    if (fragment.isNullOrBlank()) return body.first
    val match = Regex("\\b(?:id|name)\\s*=\\s*[\"']${Regex.escape(fragment)}[\"']").find(html) ?: return body.first
    if (match.range.first < body.first) return body.first
    var start = html.lastIndexOf('<', match.range.first).coerceAtLeast(body.first)
    repeat(3) {
      val before = html.substring(body.first, start).trimEnd()
      if (!before.endsWith(">")) return start
      val tagStart = before.lastIndexOf('<')
      val tag = before.substring(tagStart.coerceAtLeast(0))
      if (tagStart < 0 || !Regex("^<[a-zA-Z][^>]*[^/]>$|^<[a-zA-Z]>$").matches(tag)) return start
      start = body.first + tagStart
    }
    return start
  }

  private fun hasContent(html: String): Boolean =
    Regex("<(img|svg|image)\\b", RegexOption.IGNORE_CASE).containsMatchIn(html) ||
      DocumentConverter.cleanText(html.replace(Regex("<(style|script)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")).isNotBlank()

  private fun headingOf(html: String): String? = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    .find(html)?.groupValues?.get(1)?.let { decodeEntities(DocumentConverter.cleanText(it)) }?.takeIf { it.isNotBlank() && it.length < 120 }

  /**
   * Reads an EPUB 3 nav document or an EPUB 2 NCX, in reading order, nested entries included.
   * [tocPath] is the TOC file's path from the EPUB root; links in it are relative to it.
   */
  fun tocEntries(
    xml: String,
    tocPath: String,
  ): List<TocEntry> {
    val dir = tocPath.substringBeforeLast('/', "")
    val links = if (Regex("<(\\w+:)?navMap\\b").containsMatchIn(xml)) {
      Regex(
        "<(?:\\w+:)?navLabel\\b[^>]*>\\s*<(?:\\w+:)?text\\b[^>]*>(.*?)</(?:\\w+:)?text>.*?<(?:\\w+:)?content\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']",
        RegexOption.DOT_MATCHES_ALL,
      ).findAll(xml).map { it.groupValues[2] to it.groupValues[1] }.toList()
    } else {
      val navs = Regex("<nav\\b([^>]*)>(.*?)</nav>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(xml).toList()
      val nav = navs.firstOrNull { it.groupValues[1].contains("toc") } ?: navs.firstOrNull()
      Regex("<a\\b[^>]*\\bhref\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        .findAll(nav?.groupValues?.get(2) ?: xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }
    return links
      .filter { (href, _) -> !href.contains("://") && !href.startsWith("mailto:") }
      .map { (href, label) ->
        TocEntry(
          title = decodeEntities(DocumentConverter.cleanText(label)),
          path = resolve(dir, decodeHref(href.substringBefore('#'))),
          fragment = href.substringAfter('#', "").ifBlank { null }?.let(::decodeHref),
        )
      }
      .filter { it.title.isNotBlank() && it.path.isNotBlank() }
      .distinctBy { it.path to it.fragment }
  }

  /** Joins a relative link to its folder and removes "." and ".." steps. */
  fun resolve(
    dir: String,
    href: String,
  ): String {
    val parts = mutableListOf<String>()
    ("$dir/$href").split('/').forEach { part ->
      when (part) {
        "", "." -> Unit
        ".." -> parts.removeLastOrNull()
        else -> parts += part
      }
    }
    return parts.joinToString("/")
  }

  fun decodeHref(href: String): String = runCatching { java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)

  fun decodeEntities(text: String): String = text
    .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { code -> String(Character.toChars(code)) } ?: it.value }
    .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { code -> String(Character.toChars(code)) } ?: it.value }
    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
    .replace("&amp;", "&")
    .trim()
}
