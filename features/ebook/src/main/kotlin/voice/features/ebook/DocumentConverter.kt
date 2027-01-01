package voice.features.ebook

import android.util.Xml
import kotlinx.serialization.Serializable
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

/** The chapter list. Only this list is stored; the text stays in the book. */
@Serializable
data class DocumentManifest(
  val title: String?,
  val author: String?,
  val chapters: List<ManifestChapter>,
  val coverFile: String?,
  val description: String? = null,
  /** Older manifests listed EPUB files instead of the book's table of contents. */
  val version: Int = 1,
  /** The edition of the file that the chapters' positions belong to. */
  val edition: Long? = null,
) {
  companion object {
    const val CURRENT_VERSION = 2
  }
}

typealias ManifestChapter = voice.core.data.ebook.ManifestChapter

/** Turns a reflowable document into chapters for the reader. The original file is only read, and nothing is stored. */
internal object DocumentConverter {

  fun convert(
    format: DocumentFormat,
    files: BookFiles,
    input: () -> InputStream,
    fallbackTitle: String,
  ): ConvertedBook = when (format) {
    DocumentFormat.EPUB -> Epub.convert(files)
    DocumentFormat.DOCX -> toBook(Docx.chapters(input))
    DocumentFormat.TXT -> toBook(PlainText.chapters(input().readText()))
    DocumentFormat.MARKDOWN -> toBook(Markdown.chapters(input().readText()))
    DocumentFormat.RTF -> toBook(PlainText.chapters(Rtf.toText(input().readText(Charsets.ISO_8859_1))))
    DocumentFormat.HTML -> {
      val html = stripScripts(input().readText())
      val title = Regex("<title[^>]*>(.*?)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()
      toBook(listOf(TextChapter(title ?: fallbackTitle, html, isHtml = true)), title)
    }
    DocumentFormat.PDF, DocumentFormat.DOC -> error("$format is not converted to chapters")
  }

  internal data class TextChapter(
    val title: String,
    val body: String,
    val isHtml: Boolean = false,
  )

  private fun toBook(
    chapters: List<TextChapter>,
    title: String? = null,
  ): ConvertedBook {
    val named = chapters.mapIndexed { index, chapter -> "chapter_%04d.html".format(index) to chapter }
    return ConvertedBook(
      manifest = DocumentManifest(title, author = null, chapters = named.map { (name, chapter) -> ManifestChapter(chapter.title, name) }, coverFile = null),
      chapters = named.associate { (name, chapter) -> name to if (chapter.isHtml) chapter.body else htmlPage(chapter.title, chapter.body) },
    )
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

  fun fileText(
    files: BookFiles,
    path: String,
  ): String = stripScripts(files.read(path)?.toString(Charsets.UTF_8).orEmpty())

  fun paragraphsToHtml(paragraphs: List<String>): String = paragraphs
    .filter { it.isNotBlank() }
    .joinToString("") { "<p>${escape(it.trim())}</p>" }

  private fun InputStream.readText(charset: java.nio.charset.Charset = Charsets.UTF_8): String = use { it.readBytes().toString(charset) }

  /** EPUB: read the package file, follow the spine. */
  private object Epub {
    fun convert(files: BookFiles): ConvertedBook {
      fun text(path: String) = files.read(path)?.toString(Charsets.UTF_8)
      val opfPath = text("META-INF/container.xml")?.let { container ->
        Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(container)?.groupValues?.get(1)?.let(EpubChapters::decodeHref)
      } ?: error("EPUB has no container.xml")
      val opfDir = opfPath.substringBeforeLast('/', "")
      val opf = parseOpf(checkNotNull(text(opfPath)) { "EPUB has no package file" })
      val spine = opf.spine.map { EpubChapters.resolve(opfDir, it) }.filter { it in files }
      val toc = listOfNotNull(opf.navHref, opf.ncxHref).firstNotNullOfOrNull { href ->
        val path = EpubChapters.resolve(opfDir, href)
        text(path)?.let { EpubChapters.tocEntries(it, path) }
          ?.takeIf { entries -> entries.any { it.path in spine } }
      }.orEmpty()
      val cleaned = mutableMapOf<String, String>()
      val joined = mutableMapOf<String, String>()
      val chapters = EpubChapters.build(
        spine = spine,
        toc = toc,
        read = { path -> cleaned.getOrPut(path) { fileText(files, path) } },
        write = { path, html -> joined[path] = html },
      )
      val cover = opf.coverHref?.let { EpubChapters.resolve(opfDir, it) }?.takeIf { it in files }
      val manifest = DocumentManifest(opf.title, opf.author, chapters, cover, opf.description, DocumentManifest.CURRENT_VERSION, files.edition)
      return ConvertedBook(manifest, joined)
    }

    private data class Opf(
      val title: String?,
      val author: String?,
      val spine: List<String>,
      val coverHref: String?,
      val ncxHref: String?,
      val navHref: String?,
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
        ncxHref = tocId?.let { manifest[it]?.first } ?: manifest.values.firstOrNull { it.first.endsWith(".ncx", ignoreCase = true) }?.first,
        navHref = navHref,
        description = description,
      )
    }

    private fun decodeHref(href: String): String = EpubChapters.decodeHref(href)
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
      var formatted = StringBuilder()
      var italic = false
      var bold = false
      var style: String? = null
      fun isOn() = parser.getAttributeValue(null, "w:val") !in listOf("0", "false", "off")
      fun append(text: String) {
        paragraph.append(text)
        val open = (if (bold) "<b>" else "") + (if (italic) "<i>" else "")
        val close = (if (italic) "</i>" else "") + (if (bold) "</b>" else "")
        formatted.append(open).append(escape(text)).append(close)
      }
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
              formatted = StringBuilder()
              style = null
            }
            "w:pStyle" -> style = parser.getAttributeValue(null, "w:val")
            "w:r" -> {
              italic = false
              bold = false
            }
            "w:i" -> italic = isOn()
            "w:b" -> bold = isOn()
            "w:t" -> append(parser.nextText())
            "w:tab" -> append(" ")
            "w:br" -> append("\n")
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
              style?.startsWith("Heading", ignoreCase = true) == true -> body.append("<h2>${formatted.trim()}</h2>")
              else -> body.append("<p>${formatted.trim()}</p>")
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
