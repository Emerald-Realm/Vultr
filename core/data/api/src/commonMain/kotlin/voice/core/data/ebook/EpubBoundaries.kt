package voice.core.data.ebook

/** The elements crossing a cut must close on the left and reopen on the right. */
internal data class Boundary(val offset: Int, val parents: List<Tag> = emptyList())

internal data class Tag(val name: String, val start: Int, val end: Int)

internal data class ChapterStart(val cut: Boundary, val title: String)

private val attributes = Regex("""([\w:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
private val voidTags = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")

internal fun chapterStarts(
  html: String,
  body: IntRange,
  entries: List<TocEntry>,
  inferHeadings: Boolean,
): List<ChapterStart> {
  if (entries.isEmpty() && !inferHeadings) return emptyList()
  val wanted = entries.mapNotNullTo(mutableSetOf()) { it.fragment }
  if (wanted.isEmpty() && !inferHeadings) return listOf(ChapterStart(Boundary(body.first), entries.first().title))

  val anchors = mutableMapOf<String, Boundary>()
  val headings = mutableListOf<ChapterStart>()
  var level = 4
  val parents = mutableListOf<Tag>()
  var pos = body.first
  while (pos < body.last) {
    val start = html.indexOf('<', pos)
    if (start < 0 || start >= body.last) break
    val terminator = when {
      html.startsWith("<!--", start) -> "-->"
      html.startsWith("<![CDATA[", start) -> "]]>"
      html.startsWith("<?", start) -> "?>"
      else -> null
    }
    if (terminator != null) {
      val end = html.indexOf(terminator, start + 2)
      if (end < 0) break
      pos = end + terminator.length
      continue
    }
    pos = tagEnd(html, start, body.last)
    val closing = html.startsWith("</", start)
    val nameStart = start + if (closing) 2 else 1
    var nameEnd = nameStart
    while (nameEnd < pos && html[nameEnd] !in " \t\n\r/>") nameEnd++
    if (nameEnd == nameStart) continue
    val name = html.substring(nameStart, nameEnd)
    if (closing) {
      val index = parents.indexOfLast { it.name.equals(name, ignoreCase = true) }
      if (index >= 0) parents.subList(index, parents.size).clear()
      continue
    }
    val local = name.substringAfter(':').lowercase()
    if (local == "script" || local == "style") {
      if (html[pos - 2] != '/') {
        val close = html.indexOf("</$name", pos, ignoreCase = true)
        if (close < 0) break
        pos = tagEnd(html, close, body.last)
      }
      continue
    }
    if (wanted.isNotEmpty() && nameEnd < pos - 1) {
      for (attr in attributes.findAll(html.substring(nameEnd, pos))) {
        val key = attr.groupValues[1].lowercase()
        if (key != "id" && key != "xml:id" && !(local == "a" && key == "name")) continue
        val value = EpubChapters.decodeEntities(attr.groupValues[2] + attr.groupValues[3])
        if (wanted.remove(value)) anchors[value] = boundary(html, parents, start)
      }
      if (wanted.isEmpty() && !inferHeadings) break
    }
    if (inferHeadings && local in listOf("h1", "h2", "h3") && local[1].digitToInt() <= level) {
      val end = html.indexOf("</$name", pos, ignoreCase = true)
      if (end > pos && end <= body.last) {
        val title = EpubChapters.decodeEntities(html.substring(pos, end).replace(Regex("<[^>]+>"), ""))
        if (title.length in 1..120) {
          if (local[1].digitToInt() < level) headings.clear()
          level = local[1].digitToInt()
          headings += ChapterStart(boundary(html, parents, start), title)
        }
      }
    }
    if (html[pos - 2] != '/' && local !in voidTags) parents += Tag(name, start, pos)
  }

  if (inferHeadings) return headings.takeIf { it.size > 1 }.orEmpty()
  return entries.mapNotNull { entry ->
    val cut = if (entry.fragment.isNullOrBlank()) Boundary(body.first) else anchors[entry.fragment] ?: return@mapNotNull null
    ChapterStart(cut, entry.title)
  }.sortedBy { it.cut.offset }.distinctBy { it.cut.offset }
    .ifEmpty { listOf(ChapterStart(Boundary(body.first), entries.first().title)) }
}

private fun tagEnd(html: String, start: Int, limit: Int): Int {
  var quote: Char? = null
  for (i in start + 1 until limit) {
    val ch = html[i]
    if (quote != null) {
      if (ch == quote) quote = null
    } else if (ch == '"' || ch == '\'') {
      quote = ch
    } else if (ch == '>') {
      return i + 1
    }
  }
  return limit
}

private fun boundary(html: String, parents: List<Tag>, anchor: Int): Boundary {
  var start = anchor
  var depth = parents.size
  while (depth > 0) {
    val parent = parents[depth - 1]
    if (!html.substring(parent.end, start).isBlank()) break
    start = parent.start
    depth--
  }
  return Boundary(start, parents.take(depth))
}
