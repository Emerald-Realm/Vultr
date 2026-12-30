package voice.features.ebook

import io.kotest.matchers.shouldBe
import org.junit.Test

class EbookFileLocationTest {

  private val storage = "com.android.externalstorage.documents"

  @Test
  fun `shared storage shows the folder path`() {
    readablePath(storage, "primary:Download/Books/sample.epub") shouldBe "Internal storage/Download/Books/sample.epub"
    readablePath(storage, "home:sample.epub") shouldBe "Internal storage/Documents/sample.epub"
    readablePath(storage, "1A2B-3C4D:Books/sample.epub") shouldBe "SD card (1A2B-3C4D)/Books/sample.epub"
  }

  @Test
  fun `raw download ids show the folder path`() {
    readablePath("com.android.providers.downloads.documents", "raw:/storage/emulated/0/Download/sample.epub") shouldBe
      "Internal storage/Download/sample.epub"
  }

  @Test
  fun `ids without a path are not shown as one`() {
    readablePath("com.android.providers.downloads.documents", "msf:42") shouldBe null
    readablePath(storage, null) shouldBe null
  }

  @Test
  fun `a returned epub keeps its name`() {
    epubName("My Book.EPUB", "Title") shouldBe "My Book.EPUB"
    epubName("book.zip", "Title") shouldBe "book.epub"
    epubName(null, "A: Title?") shouldBe "A  Title.epub"
  }

  @Test
  fun `a book goes back to the folder it came from`() {
    bookHome(storage, "primary:Download/Books/a.epub") shouldBe BookHome("primary", "Download/Books", "a.epub")
    bookHome(storage, "home:a.epub") shouldBe BookHome("primary", "Documents", "a.epub")
    bookHome(storage, "1A2B-3C4D:a.epub") shouldBe BookHome("1A2B-3C4D", "", "a.epub")
    bookHome("com.android.providers.downloads.documents", "raw:/storage/emulated/0/Download/a.epub") shouldBe BookHome("primary", "Download", "a.epub")
    bookHome("com.android.providers.downloads.documents", "msf:4") shouldBe BookHome("primary", "Download", null)
    bookHome("com.example.cloud", "doc:4") shouldBe null
    BookHome("primary", "Download/Books", "a.epub").open shouldBe true
    BookHome("primary", "Books", "a.epub").open shouldBe false
  }
}
