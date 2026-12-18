package voice.features.ebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentConverterTest {

  @Test
  fun `pdf is detected from its signature, not its name`() {
    assertEquals(DocumentFormat.PDF, DocumentFormat.detect("%PDF-1.7\n".toByteArray(), "book.txt") { emptyList() })
  }

  @Test
  fun `zip files are told apart by their entries`() {
    val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0)
    assertEquals(DocumentFormat.EPUB, DocumentFormat.detect(zip, "x.zip") { listOf("mimetype", "META-INF/container.xml") })
    assertEquals(DocumentFormat.DOCX, DocumentFormat.detect(zip, "x.bin") { listOf("word/document.xml") })
    assertNull(DocumentFormat.detect(zip, "x.zip") { listOf("photo.jpg") })
  }

  @Test
  fun `binary data is rejected and text formats use the extension`() {
    assertNull(DocumentFormat.detect(ByteArray(64) { 1 }, "song.mp3") { emptyList() })
    assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.detect("# Title\n".toByteArray(), "notes.md") { emptyList() })
    assertEquals(DocumentFormat.HTML, DocumentFormat.detect("<!DOCTYPE html><html>".toByteArray(), "page.txt") { emptyList() })
    assertEquals(DocumentFormat.RTF, DocumentFormat.detect("{\\rtf1\\ansi".toByteArray(), "a.doc") { emptyList() })
    assertEquals(DocumentFormat.TXT, DocumentFormat.detect("Once upon a time".toByteArray(), "story") { emptyList() })
  }

  @Test
  fun `plain text splits at chapter headings`() {
    val chapters = DocumentConverter.PlainText.chapters(
      "Title page\n\nChapter 1\nIt began.\n\nMore text.\n\nChapter 2\nIt ended.\n",
    )
    assertEquals(listOf("Opening", "Chapter 1", "Chapter 2"), chapters.map { it.title })
    assertTrue(chapters[1].body.contains("<p>It began.</p>"))
  }

  @Test
  fun `markdown headings start chapters`() {
    val chapters = DocumentConverter.Markdown.chapters("# One\nHello **world**\n\n# Two\nBye")
    assertEquals(listOf("One", "Two"), chapters.map { it.title })
    assertTrue(chapters[0].body.contains("<strong>world</strong>"))
  }

  @Test
  fun `rtf control words are removed`() {
    val text = DocumentConverter.Rtf.toText("{\\rtf1\\ansi{\\fonttbl{\\f0 Times;}}\\f0 Hello\\par World \\'e9t\\'e9}")
    assertTrue(text, text.contains("Hello"))
    assertTrue(text, text.contains("World été"))
    assertTrue(text, !text.contains("Times"))
  }

  @Test
  fun `speech chunks stay under the engine limit and keep sentences whole`() {
    val text = (1..200).joinToString(" ") { "Sentence number $it ends here." }
    val chunks = AudiobookConverter.speechChunks(text, 300)
    assertTrue(chunks.all { it.length <= 300 })
    assertTrue(chunks.all { it.endsWith(".") })
    assertEquals(text.replace(" ", ""), chunks.joinToString("").replace(" ", ""))
  }

  @Test
  fun `html becomes readable speech text`() {
    val text = AudiobookConverter.htmlToSpeechText("<h1>Title</h1><p>One &amp; two.</p><script>x()</script><p>Three</p>")
    assertEquals("Title\nOne & two.\nThree", text)
  }

  @Test
  fun `reader style puts the listener's choices last`() {
    val html = ReaderHtml.wrap(
      "<html><head></head><body><p>x</p></body></html>",
      ReadingSettings(fontSizeSp = 22, horizontalPaddingDp = 10, verticalPaddingDp = 30, lineHeight = 1.8f, paragraphSpacingEm = 1.2f),
      darkSystem = false,
      startFraction = 0f,
    )
    assertTrue(html.contains("font-size: 22px !important"))
    assertTrue(html.contains("padding: 94px 10px 118px 10px !important"))
    assertTrue(html.contains("line-height: 1.8 !important"))
    assertTrue(html.contains("margin-bottom: 1.2em !important"))
    assertTrue(html.contains("search(/\\S+$/)"))
    assertTrue(html.endsWith("</script></body></html>"))
  }
}
