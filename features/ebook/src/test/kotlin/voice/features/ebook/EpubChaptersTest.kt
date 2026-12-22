package voice.features.ebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class EpubChaptersTest {

  private fun page(body: String) = "<html><head><title>Book</title></head><body class=\"c\">$body</body></html>"

  private fun readChapters(files: Map<String, String>, toc: List<TocEntry>): List<Pair<String, String>> {
    val written = mutableMapOf<String, String>()
    val chapters = EpubChapters.build(files.keys.toList(), toc, files::getValue) { path, html -> written[path] = html }
    val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    return chapters.map { chapter ->
      val html = written[chapter.file] ?: files.getValue(chapter.file)
      val body = parser.parse(html.byteInputStream()).getElementsByTagName("body").item(0)
      chapter.title to body.textContent.trim()
    }
  }

  @Test
  fun `splitting nested containers preserves valid XHTML and the exact reading order`() {
    val files = mapOf(
      "a" to page("<div class='outer'><section title='a > b'><p>Before</p><p id='one'>One</p><p>More</p></section></div>"),
      "b" to page("<div>Continued<!-- <i id='two'> --><span data-id='two'>.</span><p><a name='two'/>Two</p></div>"),
    )
    val toc = listOf(TocEntry("First", "a", "one"), TocEntry("Second", "b", "two"))
    assertEquals(listOf("Opening" to "Before", "First" to "OneMoreContinued.", "Second" to "Two"), readChapters(files, toc))
  }

  @Test
  fun `broken or duplicate anchors cannot take over a valid chapter or create a blank opening`() {
    val files = mapOf(
      "cover" to page("<div><img src='cover.png'/></div>"),
      "text" to page("<div><p id='one'>A</p><p id='two'>B</p></div>"),
    )
    val toc = listOf(
      TocEntry("Missing", "text", "gone"), TocEntry("Second", "text", "two"),
      TocEntry("First", "text", "one"), TocEntry("Duplicate", "text", "one"),
    )
    assertEquals(listOf("First" to "A", "Second" to "B"), readChapters(files, toc))
  }

  @Test
  fun `page lists and landmarks never become chapters`() {
    val ncx = """
      <ncx><navMap><navPoint><navLabel><text>One</text></navLabel><content src='book#a'/></navPoint></navMap>
      <pageList><pageTarget><navLabel><text>2</text></navLabel><content src='book#p2'/></pageTarget></pageList></ncx>
    """
    assertEquals(listOf(TocEntry("One", "book", "a")), EpubChapters.tocEntries(ncx, "toc.ncx"))
    val nav = "<nav epub:type='landmarks'><a href='book'>Start</a></nav><nav epub:type='page-list'><a href='book#p2'>2</a></nav>"
    assertTrue(EpubChapters.tocEntries(nav, "nav.xhtml").isEmpty())
  }

  @Test
  fun `namespaced navigation resolves fragments XML escapes and relative paths`() {
    val nav = """
      <x:nav epub:type="toc"><x:a href="#start">Start</x:a>
      <x:a href="../a&amp;b.xhtml#part%202"><x:span>Second</x:span> part</x:a></x:nav>
    """
    assertEquals(
      listOf(TocEntry("Start", "OPS/Nav/index.xhtml", "start"), TocEntry("Second part", "OPS/a&b.xhtml", "part 2")),
      EpubChapters.tocEntries(nav, "OPS/Nav/index.xhtml"),
    )
  }

  @Test
  fun `repeated top level headings split a single file when navigation is absent`() {
    val files = mapOf("text" to page("<div><h1>One</h1><p>A</p><h2>Note</h2><p>B</p><h1>Two</h1><p>C</p></div>"))
    assertEquals(listOf("One" to "OneANoteB", "Two" to "TwoC"), readChapters(files, emptyList()))
  }

  @Test
  fun `chapters follow the table of contents, not the file list`() {
    val files = mapOf(
      "text/a.html" to page("<h1>Title page</h1>"),
      "text/b.html" to page("<p>Dedication</p>"),
      "text/c.html" to page("<h1><img src=\"1.jpg\"/></h1><p>One starts.</p>"),
      "text/c_split.html" to page("<p>One continues.</p>"),
      "text/d.html" to page("<p>Two.</p>"),
    )
    val written = mutableMapOf<String, String>()
    val chapters = EpubChapters.build(
      spine = listOf("text/a.html", "text/a.html", "text/b.html", "text/c.html", "text/c_split.html", "text/d.html"),
      toc = listOf(
        TocEntry("Title Page", "text/a.html", "top"),
        TocEntry("Chapter 1", "text/c.html", null),
        TocEntry("Chapter 2", "text/d.html", null),
      ),
      read = { written[it] ?: files.getValue(it) },
      write = { path, text -> written[path] = text },
    )
    assertEquals(listOf("Title Page", "Chapter 1", "Chapter 2"), chapters.map { it.title })
    assertEquals("text/d.html", chapters[2].file)
    val one = written.getValue(chapters[1].file)
    assertTrue(chapters[1].file.startsWith("text/"))
    assertTrue(one.contains("One starts.") && one.contains("One continues."))
    assertTrue(written.getValue(chapters[0].file).contains("Dedication"))
  }

  @Test
  fun `one file with several chapters is cut at each anchor`() {
    val html = page("<p>Intro words.</p><div class=\"ch\">\n<h2 id=\"c1\">One</h2><p>First.</p></div><div class=\"ch\"><h2 id=\"c2\">Two</h2><p>Second.</p></div>")
    val written = mutableMapOf<String, String>()
    val chapters = EpubChapters.build(
      spine = listOf("book.html"),
      toc = listOf(TocEntry("One", "book.html", "c1"), TocEntry("Two", "book.html", "c2")),
      read = { written[it] ?: html },
      write = { path, text -> written[path] = text },
    )
    assertEquals(listOf("Opening", "One", "Two"), chapters.map { it.title })
    val first = written.getValue(chapters[1].file)
    assertTrue(first.contains("First."))
    assertFalse(first.contains("Second."))
    assertTrue(written.getValue(chapters[2].file).startsWith("<html><head><title>Book</title></head><body class=\"c\"><div class=\"ch\"><h2 id=\"c2\">"))
  }

  @Test
  fun `ncx with nested points and links relative to the toc file`() {
    val ncx = """
      <ncx:ncx><ncx:navMap>
        <ncx:navPoint><ncx:navLabel><ncx:text>Part &amp; One</ncx:text></ncx:navLabel><ncx:content src='Text/part1.xhtml'/>
          <ncx:navPoint><ncx:navLabel><ncx:text>Chapter 1</ncx:text></ncx:navLabel><ncx:content src="Text/ch%201.xhtml#start"/></ncx:navPoint>
        </ncx:navPoint>
      </ncx:navMap></ncx:ncx>
    """.trimIndent()
    val entries = EpubChapters.tocEntries(ncx, "OEBPS/toc.ncx")
    assertEquals(
      listOf(TocEntry("Part & One", "OEBPS/Text/part1.xhtml", null), TocEntry("Chapter 1", "OEBPS/Text/ch 1.xhtml", "start")),
      entries,
    )
  }

  @Test
  fun `nav document reads only the toc nav`() {
    val nav = """
      <html><body>
      <nav epub:type="toc"><ol><li><a href="../Text/one.xhtml">One</a></li><li><a href="../Text/two.xhtml#x"><span>Two</span></a></li></ol></nav>
      <nav epub:type="landmarks"><ol><li><a href="../Text/cover.xhtml">Cover</a></li></ol></nav>
      </body></html>
    """.trimIndent()
    val entries = EpubChapters.tocEntries(nav, "OEBPS/Nav/nav.xhtml")
    assertEquals(listOf("One", "Two"), entries.map { it.title })
    assertEquals("OEBPS/Text/two.xhtml", entries[1].path)
  }

  @Test
  fun `without a table of contents every file with text is a section`() {
    val files = mapOf("a.html" to page(""), "b.html" to page("<h2>Begin</h2><p>x</p>"), "c.html" to page("<p>y</p>"))
    val chapters = EpubChapters.build(listOf("a.html", "b.html", "c.html"), emptyList(), { files.getValue(it) }, { _, _ -> })
    assertEquals(listOf("Begin", "Section 2"), chapters.map { it.title })
  }

  @Test
  fun `sentences share a piece's time by length`() {
    val sentences = ReadAlong.sentences(listOf(SpokenSegment(1000, 3000, "“Where is the lamp?” It is on the table.")))
    assertEquals(listOf("“Where is the lamp?”", "It is on the table."), sentences.map { it.text })
    assertEquals(1000, sentences[0].startMs)
    assertEquals(3000, sentences[1].endMs)
    assertTrue(sentences[1].startMs in 1700..2100)
    assertEquals(1, ReadAlong.indexAt(sentences, 2500))
    assertEquals(sentences[1].startMs, ReadAlong.startOf(sentences, "it is  ON THE"))
  }
}
