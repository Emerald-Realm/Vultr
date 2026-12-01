package voice.features.ebook

import android.util.Xml
import kotlinx.serialization.Serializable
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Reader-ready chapters, stored next to the extracted files so Raven can rebuild them. */
@Serializable
data class DocumentManifest(
  val title: String?,
  val author: String?,
  val chapters: List<ManifestChapter>,
  val coverFile: String?,
  val description: String? = null,
)

@Serializable
data class ManifestChapter(
  val title: String,
  /** Path relative to the document's work directory. */
  val file: String,
)

/**
 * Turns a reflowable document into chapter files for the reader. The original file is only read.
 * Derived files live in the app's own storage.
 */
internal object DocumentConverter {

  fun convert(
    format: DocumentFormat,
    input: () -> InputStream,
    workDir: File,
    fallbackTitle: String,
  ): DocumentManifest {
    workDir.deleteRecursively()
    workDir.mkdirs()
    return when (format) {
      DocumentFormat.EPUB -> Epub.convert(input, workDir)
      DocumentFormat.DOCX -> chaptersToFiles(Docx.chapters(input), workDir, null, null)
      DocumentFormat.TXT -> chaptersToFiles(PlainText.chapters(input().readText()), workDir, null, null)
      DocumentFormat.MARKDOWN -> chaptersToFiles(Markdown.chapters(input().readText()), workDir, null, null)
      DocumentFormat.RTF -> chaptersToFiles(PlainText.chapters(Rtf.toText(input().readText(Charsets.ISO_8859_1))), workDir, null, null)
      DocumentFormat.HTML -> {
        val html = stripScripts(input().readText())
        val title = Regex("<title[^>]*>(.*?)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()
        chaptersToFiles(listOf(TextChapter(title ?: fallbackTitle, html, isHtml = true)), workDir, title, null)
      }
      DocumentFormat.PDF, DocumentFormat.DOC -> error("$format is not converted to chapters")
    }
  }

  internal data class TextChapter(
    val title: String,
    val body: String,
    val isHtml: Boolean = false,
  )

  private fun chaptersToFiles(
    chapters: List<TextChapter>,
    workDir: File,
    title: String?,
    author: String?,
  ): DocumentManifest {
    val manifestChapters = chapters.mapIndexed { index, chapter ->
      val name = "chapter_%04d.html".format(index)
      val body = if (chapter.isHtml) chapter.body else chapter.body
      File(workDir, name).writeText(if (chapter.isHtml) body else htmlPage(chapter.title, body))
      ManifestChapter(chapter.title, name)
    }
    return DocumentManifest(title = title, author = author, chapters = manifestChapters, coverFile = null)
  }

  fun htmlPage(
    title: String,
    bodyHtml: String,
  ): String = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>${escape(title)}</title></head><body>$bodyHtml</body></html>"

  fun escape(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

  fun stripScripts(html: String): String = html
    .replace(Regex("<script\\b[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
    .replace(Regex("\\son\\w+\\s*=\\s*(\"[^\"]*\"|'[^']*')", RegexOption.IGNORE_CASE), "")

  fun paragraphsToHtml(paragraphs: List<String>): String = paragraphs
    .filter { it.isNotBlank() }
    .joinToString("") { "<p>${escape(it.trim())}</p>" }

  private fun InputStream.readText(charset: java.nio.charset.Charset = Charsets.UTF_8): String = use { it.readBytes().toString(charset) }

  /** EPUB: unzip, read the package file, follow the spine. */
  private object Epub {
    fun convert(
      input: () -> InputStream,
      workDir: File,
    ): DocumentManifest {
      val root = workDir.canonicalFile
      ZipInputStream(input()).use { zip ->
        while (true) {
          val entry = zip.nextEntry ?: break
          val target = File(root, entry.name).canonicalFile
          // Refuse entries that point outside the work directory.
          if (!target.path.startsWith(root.path + File.separator)) continue
          if (entry.isDirectory) {
            target.mkdirs()
          } else {
            target.parentFile?.mkdirs()
            target.outputStream().use { zip.copyTo(it) }
          }
        }
      }
      val opfPath = File(root, "META-INF/container.xml").takeIf { it.exists() }?.let { container ->
        Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(container.readText())?.groupValues?.get(1)
      } ?: error("EPUB has no container.xml")
      val opfFile = File(root, opfPath)
      val opfDir = opfFile.parentFile ?: root
      val opf = parseOpf(opfFile.readText())

      val titlesByHref = opf.tocHref?.let { href ->
        val tocFile = File(opfDir, href)
        if (tocFile.exists()) tocTitles(tocFile.readText()) else emptyMap()
      }.orEmpty()

      val chapters = opf.spine.mapIndexedNotNull { index, href ->
        val file = File(opfDir, href)
        if (!file.exists()) return@mapIndexedNotNull null
        file.writeText(stripScripts(file.readText()))
        val title = titlesByHref[href] ?: headingOf(file.readText()) ?: "Chapter ${index + 1}"
        ManifestChapter(title, file.relativeTo(root).path)
      }
      val cover = opf.coverHref?.let { File(opfDir, it) }?.takeIf { it.exists() }?.relativeTo(root)?.path
      return DocumentManifest(opf.title, opf.author, chapters, cover, opf.description)
    }

    private data class Opf(
      val title: String?,
      val author: String?,
      val spine: List<String>,
      val coverHref: String?,
      val tocHref: String?,
      val description: String?,
    )

    private fun parseOpf(xml: String): Opf {
      val parser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(xml.reader())
      }
      var title: String? = null
      var author: String? = null
      var description: String? = null
      var coverId: String? = null
      var tocId: String? = null
      val manifest = mutableMapOf<String, Pair<String, String?>>()
      var coverHref: String? = null
      var navHref: String? = null
      val spineIds = mutableListOf<String>()
      while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG) continue
        when (parser.name.substringAfter(':')) {
          "title" -> if (title == null) title = parser.nextText().trim()
          "creator" -> if (author == null) author = parser.nextText().trim()
          // Publishers often write the blurb as escaped HTML; the tags are removed.
          "description" -> if (description == null) {
            description = parser.nextText().replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { null }
          }
          "meta" -> if (parser.getAttributeValue(null, "name") == "cover") coverId = parser.getAttributeValue(null, "content")
          "item" -> {
            val id = parser.getAttributeValue(null, "id") ?: continue
            val href = parser.getAttributeValue(null, "href")?.let(::decodeHref) ?: continue
            val properties = parser.getAttributeValue(null, "properties")
            manifest[id] = href to properties
            if (properties?.contains("cover-image") == true) coverHref = href
            if (properties?.contains("nav") == true) navHref = href
          }
          "spine" -> tocId = parser.getAttributeValue(null, "toc")
          "itemref" -> parser.getAttributeValue(null, "idref")?.let { spineIds += it }
        }
      }
      return Opf(
        title = title,
        author = author,
        spine = spineIds.mapNotNull { manifest[it]?.first },
        coverHref = coverHref ?: coverId?.let { manifest[it]?.first },
        tocHref = tocId?.let { manifest[it]?.first } ?: navHref,
        description = description,
      )
    }

    /** Reads chapter titles from an EPUB 2 NCX or an EPUB 3 nav document. */
    private fun tocTitles(xml: String): Map<String, String> {
      val result = mutableMapOf<String, String>()
      Regex("<navPoint\\b.*?<text>(.*?)</text>.*?<content[^>]*src=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach {
        result.putIfAbsent(decodeHref(it.groupValues[2].substringBefore('#')), cleanText(it.groupValues[1]))
      }
      Regex("<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach {
        result.putIfAbsent(decodeHref(it.groupValues[1].substringBefore('#')), cleanText(it.groupValues[2]))
      }
      return result.filterValues { it.isNotBlank() }
    }

    private fun headingOf(html: String): String? = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
      .find(html)?.groupValues?.get(1)?.let(::cleanText)?.takeIf { it.isNotBlank() && it.length < 120 }

    private fun decodeHref(href: String): String = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
  }

  fun cleanText(html: String): String = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

  /** DOCX: paragraphs from word/document.xml. Heading 1 and Title styles start a new chapter. */
  private object Docx {
    fun chapters(input: () -> InputStream): List<TextChapter> {
      val xml = ZipInputStream(input()).use { zip ->
        checkNotNull(generateSequence { zip.nextEntry }.firstOrNull { it.name == "word/document.xml" }) { "DOCX has no document.xml" }
        zip.readBytes().toString(Charsets.UTF_8)
      }
      val parser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(xml.reader())
      }
      val chapters = mutableListOf<TextChapter>()
      var currentTitle: String? = null
      val body = StringBuilder()
      var paragraph = StringBuilder()
      var style: String? = null
      fun flushChapter() {
        if (body.isNotBlank() || currentTitle != null) {
          chapters += TextChapter(currentTitle ?: "Chapter ${chapters.size + 1}", body.toString(), isHtml = false)
        }
        body.clear()
      }
      while (parser.next() != XmlPullParser.END_DOCUMENT) {
        when (parser.eventType) {
          XmlPullParser.START_TAG -> when (parser.name) {
            "w:p" -> {
              paragraph = StringBuilder()
              style = null
            }
            "w:pStyle" -> style = parser.getAttributeValue(null, "w:val")
            "w:t" -> paragraph.append(parser.nextText())
            "w:tab" -> paragraph.append(' ')
            "w:br" -> paragraph.append('\n')
          }
          XmlPullParser.END_TAG -> if (parser.name == "w:p") {
            val text = paragraph.toString().trim()
            val isChapterHeading = style?.let { it.equals("Title", true) || it.equals("Heading1", true) || it == "1" } == true
            when {
              text.isEmpty() -> Unit
              isChapterHeading -> {
                flushChapter()
                currentTitle = text
              }
              style?.startsWith("Heading", ignoreCase = true) == true -> body.append("<h2>${escape(text)}</h2>")
              else -> body.append("<p>${escape(text)}</p>")
            }
          }
        }
      }
      flushChapter()
      return chapters.ifEmpty { listOf(TextChapter("Document", "", isHtml = false)) }
    }
  }

  /** Plain text: chapter headings such as "Chapter 3" or "Prologue" split the text. */
  internal object PlainText {
    private val heading = Regex(
      "^\\s*(chapter|part|book|prologue|epilogue|introduction|preface|afterword)\\b.{0,80}$",
      RegexOption.IGNORE_CASE,
    )

    fun chapters(text: String): List<TextChapter> {
      val lines = text.replace("\r\n", "\n").replace('\r', '\n').trimStart('\uFEFF').lines()
      val chapters = mutableListOf<Pair<String, MutableList<String>>>()
      var paragraph = StringBuilder()
      fun current() = chapters.lastOrNull()?.second ?: mutableListOf<String>().also { chapters += "Start" to it }
      fun flushParagraph() {
        if (paragraph.isNotBlank()) current() += paragraph.toString()
        paragraph = StringBuilder()
      }
      lines.forEachIndexed { index, line ->
        val previousBlank = index == 0 || lines[index - 1].isBlank()
        if (line.isBlank()) {
          flushParagraph()
        } else if (previousBlank && heading.matches(line)) {
          flushParagraph()
          chapters += line.trim() to mutableListOf()
        } else {
          if (paragraph.isNotEmpty()) paragraph.append(' ')
          paragraph.append(line.trim())
        }
      }
      flushParagraph()
      val nonEmpty = chapters.filter { (title, paragraphs) -> paragraphs.isNotEmpty() || title != "Start" }
      return nonEmpty.mapIndexed { index, (title, paragraphs) ->
        TextChapter(if (title == "Start") (if (nonEmpty.size == 1) "Text" else "Opening") else title, paragraphsToHtml(paragraphs))
      }.ifEmpty { listOf(TextChapter("Text", "")) }
    }
  }

  /** Markdown: "#" and "##" headings start chapters. Inline emphasis becomes HTML. */
  internal object Markdown {
    fun chapters(text: String): List<TextChapter> {
      val chapters = mutableListOf<Pair<String, StringBuilder>>()
      var paragraph = StringBuilder()
      fun body() = chapters.lastOrNull()?.second ?: StringBuilder().also { chapters += "Start" to it }
      fun flush() {
        if (paragraph.isNotBlank()) body().append("<p>${inline(paragraph.toString().trim())}</p>")
        paragraph = StringBuilder()
      }
      text.replace("\r\n", "\n").lines().forEach { line ->
        val trimmed = line.trim()
        when {
          trimmed.startsWith("# ") || trimmed.startsWith("## ") -> {
            flush()
            chapters += trimmed.trimStart('#').trim() to StringBuilder()
          }
          trimmed.startsWith("#") -> {
            flush()
            body().append("<h3>${inline(trimmed.trimStart('#').trim())}</h3>")
          }
          trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
            flush()
            body().append("<p>• ${inline(trimmed.drop(2))}</p>")
          }
          trimmed.isEmpty() -> flush()
          else -> paragraph.append(trimmed).append(' ')
        }
      }
      flush()
      return chapters
        .filter { (title, body) -> body.isNotBlank() || title != "Start" }
        .map { (title, body) -> TextChapter(if (title == "Start") "Opening" else title, body.toString()) }
        .ifEmpty { listOf(TextChapter("Text", "")) }
    }

    private fun inline(text: String): String = escape(text)
      .replace(Regex("\\*\\*(.+?)\\*\\*"), "<strong>$1</strong>")
      .replace(Regex("(?<![*])\\*(?![*])(.+?)\\*"), "<em>$1</em>")
      .replace(Regex("`(.+?)`"), "<code>$1</code>")
  }

  /** RTF: removes control words and groups, keeps paragraphs and escaped characters. */
  internal object Rtf {
    fun toText(rtf: String): String {
      val out = StringBuilder()
      var index = 0
      var skipDepth = -1
      var depth = 0
      while (index < rtf.length) {
        val char = rtf[index]
        when {
          char == '{' -> {
            depth++
            if (rtf.startsWith("{\\*", index) || Regex("^\\{\\\\(fonttbl|colortbl|stylesheet|info|pict)").containsMatchIn(rtf.substring(index, minOf(index + 12, rtf.length)))) {
              if (skipDepth < 0) skipDepth = depth
            }
            index++
          }
          char == '}' -> {
            if (depth == skipDepth) skipDepth = -1
            depth--
            index++
          }
          char == '\\' -> {
            val match = Regex("^\\\\([a-zA-Z]+)(-?\\d+)? ?|^\\\\'([0-9a-fA-F]{2})|^\\\\(.)").find(rtf.substring(index, minOf(index + 40, rtf.length)))
            if (match == null) {
              index++
              continue
            }
            if (skipDepth < 0) {
              val word = match.groupValues[1]
              val hex = match.groupValues[3]
              val symbol = match.groupValues[4]
              when {
                word == "par" || word == "line" -> out.append('\n')
                word == "tab" -> out.append(' ')
                word == "u" -> match.groupValues[2].toIntOrNull()?.let { out.append(it.toChar()) }
                hex.isNotEmpty() -> out.append(hex.toInt(16).toChar())
                symbol.isNotEmpty() && symbol in "\\{}" -> out.append(symbol)
              }
            }
            index += match.value.length
          }
          char == '\n' || char == '\r' -> index++
          else -> {
            if (skipDepth < 0) out.append(char)
            index++
          }
        }
      }
      return out.toString().lines().joinToString("\n\n") { it.trim() }
    }
  }
}
