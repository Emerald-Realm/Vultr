package voice.features.ebook

import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class EpubRebuilderTest {

  @get:Rule
  val temp = TemporaryFolder()

  @Test
  fun `the rebuilt epub has the book files without the ones Raven added`() {
    val workDir = temp.newFolder("book")
    val files = listOf("mimetype", "META-INF/container.xml", "OEBPS/c1.xhtml", "OEBPS/raven_chapter_0001.html", "raven_manifest.json")
    files.forEach { name ->
      val file = File(workDir, name)
      file.parentFile!!.mkdirs()
      file.writeText(name)
    }
    val epub = temp.newFile("copy.epub")

    EpubRebuilder.rebuild(workDir, epub.outputStream())

    ZipFile(epub).use { zip ->
      zip.entries().toList().map { it.name } shouldBe listOf("mimetype", "META-INF/container.xml", "OEBPS/c1.xhtml")
      zip.getInputStream(zip.getEntry("mimetype")).reader().readText() shouldBe "application/epub+zip"
    }
  }
}
