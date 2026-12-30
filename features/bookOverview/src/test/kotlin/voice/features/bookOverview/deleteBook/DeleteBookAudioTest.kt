package voice.features.bookOverview.deleteBook

import androidx.documentfile.provider.DocumentFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DeleteBookAudioTest {

  @get:Rule
  val temp = TemporaryFolder()

  private val book by lazy { temp.newFolder("book") }

  private fun file(path: String) = File(book, path).apply {
    parentFile!!.mkdirs()
    writeText(path)
  }

  @Test
  fun `e-books beside the audio stay`() {
    val audio = file("chapter.mp3")
    val ebook = file("novel.epub")
    val nested = file("papers/paper.pdf")

    DocumentFile.fromFile(book).deleteBookAudio() shouldBe false

    audio.exists() shouldBe false
    ebook.readText() shouldBe "novel.epub"
    nested.readText() shouldBe "papers/paper.pdf"
  }

  @Test
  fun `a folder with only audio is deleted`() {
    val audio = listOf(file("disc 1/01.mp3"), file("disc 2/01.m4b"))

    DocumentFile.fromFile(book).deleteBookAudio() shouldBe true

    audio.any { it.exists() } shouldBe false
    book.exists() shouldBe false
  }

  @Test
  fun `a single audio file leaves its neighbours`() {
    val audio = file("one.m4b")
    val other = file("two.m4b")

    DocumentFile.fromFile(audio).deleteBookAudio() shouldBe true

    other.exists() shouldBe true
  }

  @Test
  fun `an empty folder is not deleted`() {
    val empty = File(book, "empty").apply { mkdirs() }

    DocumentFile.fromFile(book).deleteBookAudio() shouldBe false

    empty.exists() shouldBe true
  }
}
