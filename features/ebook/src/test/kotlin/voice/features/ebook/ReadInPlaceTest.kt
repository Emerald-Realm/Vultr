package voice.features.ebook

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ReadInPlaceTest {

  @get:Rule
  val temp = TemporaryFolder()

  private val picture = ByteArray(70_000) { (it * 31).toByte() }

  private val book = linkedMapOf(
    "mimetype" to "application/epub+zip".toByteArray(),
    "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
    "OEBPS/content.opf" to """
      <package><metadata><title>Sample</title><creator>Nobody</creator><meta name="cover" content="pic"/></metadata>
      <manifest>
        <item id="a" href="a.xhtml"/><item id="b" href="b.xhtml"/><item id="c" href="c.xhtml"/>
        <item id="pic" href="images/pic%20one.jpg"/><item id="ncx" href="toc.ncx"/>
      </manifest>
      <spine toc="ncx"><itemref idref="a"/><itemref idref="b"/><itemref idref="c"/></spine></package>
    """.trimIndent().toByteArray(),
    "OEBPS/toc.ncx" to """
      <ncx><navMap>
        <navPoint><navLabel><text>One</text></navLabel><content src="a.xhtml"/></navPoint>
        <navPoint><navLabel><text>Two</text></navLabel><content src="c.xhtml"/></navPoint>
      </navMap></ncx>
    """.trimIndent().toByteArray(),
    "OEBPS/a.xhtml" to "<html><body><p>First part.</p><script>bad()</script></body></html>".toByteArray(),
    "OEBPS/b.xhtml" to "<html><body><p>Second part.</p></body></html>".toByteArray(),
    "OEBPS/c.xhtml" to "<html><body><p>Last é.</p><script>bad()</script></body></html>".toByteArray(),
    "OEBPS/images/pic one.jpg" to picture,
  )

  private fun epub(comment: String = ""): File = temp.newFile().also { file ->
    ZipOutputStream(file.outputStream()).use { zip ->
      zip.setComment(comment)
      book.forEach { (name, bytes) ->
        val entry = ZipEntry(name)
        if (name == "mimetype") {
          entry.method = ZipEntry.STORED
          entry.size = bytes.size.toLong()
          entry.crc = CRC32().apply { update(bytes) }.value
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
      }
    }
  }

  private fun files(file: File) = ZipFiles { file.inputStream().channel }

  private fun open(files: BookFiles) = OpenBook(files) {
    DocumentConverter.convert(DocumentFormat.EPUB, files, { error("not used") }, "Book")
  }

  @Test
  fun `entries are read without unpacking`() {
    val files = files(epub(comment = "a comment at the end"))
    book.forEach { (name, bytes) -> files.read(name)!!.contentEquals(bytes) shouldBe true }
    files.read("missing") shouldBe null
  }

  @Test
  fun `chapters come from the file and nothing is written`() {
    val file = epub()
    val before = file.readBytes()
    val open = open(files(file))

    val chapters = open.manifest().chapters
    chapters.map { it.title }.shouldContainExactly("One", "Two")
    val joined = open.chapterHtml(chapters[0].file)
    joined shouldContain "First part."
    joined shouldContain "Second part."
    open.chapterHtml(chapters[1].file) shouldContain "Last é."
    chapters.forEach { open.chapterHtml(it.file) shouldNotContain "bad()" }
    open.resource(open.manifest().coverFile!!)!!.contentEquals(picture) shouldBe true

    file.readBytes().contentEquals(before) shouldBe true
    temp.root.list()!!.size shouldBe 1
  }

  @Test
  fun `a stream and an old unpacked copy give the same chapters`() {
    val file = epub()
    val folder = temp.newFolder()
    book.forEach { (name, bytes) -> File(folder, name).apply { parentFile!!.mkdirs() }.writeBytes(bytes) }

    val direct = open(files(file))
    listOf(open(MemoryFiles.fromZip(file.inputStream())), open(FolderFiles(folder))).forEach { other ->
      other.manifest().copy(edition = null) shouldBe direct.manifest().copy(edition = null)
      direct.manifest().chapters.forEach { other.chapterHtml(it.file) shouldBe direct.chapterHtml(it.file) }
    }
  }

  @Test
  fun `a saved chapter list opens one chapter without the rest of the book`() {
    val file = epub()
    val saved = open(files(file)).manifest()
    val joined = open(files(file)).chapterHtml(saved.chapters[0].file)

    val reopened = OpenBook(files(file), saved) { error("The whole book was read") }

    reopened.chapterHtml(saved.chapters[0].file) shouldBe joined
  }

  @Test
  fun `positions of another edition are not used`() {
    val files = files(epub())
    val saved = open(files).manifest().copy(edition = 1)

    val _ = shouldThrow<IllegalStateException> {
      OpenBook(files, saved) { error("The whole book was read") }.chapterHtml(saved.chapters[0].file)
    }
  }

  @Test
  fun `a replaced or deleted file is noticed`() {
    val file = epub()
    val files = files(file)
    files.isCurrent() shouldBe true

    file.appendText("more")
    files.isCurrent() shouldBe false

    file.delete()
    files.isCurrent() shouldBe false
  }

  @Test
  fun `an old copy does not give files outside its folder`() {
    val folder = temp.newFolder("copy")
    temp.newFile("secret").writeText("secret")
    FolderFiles(folder).read("../secret") shouldBe null
  }

  @Test
  fun `a cut or changed file is refused`() {
    val cut = temp.newFile().apply { writeBytes(epub().readBytes().copyOf(500)) }
    val _ = shouldThrow<IOException> { files(cut) }

    val changed = epub()
    val files = files(changed)
    changed.appendBytes(ByteArray(10))
    val _ = shouldThrow<IOException> { files.read("OEBPS/a.xhtml") }
  }

  @Test
  fun `links in a chapter resolve from its folder`() {
    BookPageClient.baseUrl("OEBPS/my text/a.xhtml") shouldBe "https://book.raven.invalid/OEBPS/my%20text/"
    BookPageClient.baseUrl("a.xhtml") shouldBe "https://book.raven.invalid/"
  }
}
