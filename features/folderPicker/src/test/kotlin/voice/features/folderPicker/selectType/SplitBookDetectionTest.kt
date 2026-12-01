package voice.features.folderPicker.selectType

import org.junit.Assert.assertEquals
import org.junit.Test
import voice.core.data.audioFileCount
import voice.core.data.bookRoots
import voice.core.documentfile.CachedDocumentFile

class SplitBookDetectionTest {
    @Test fun `artwork folders and large chapters do not split one book`() {
        val book =
            folder("A split book", audio("Chapter 1.mp3", 300_000_000), audio("Chapter 2.mp3"), folder("Artwork", audio("cover.jpg")))
        assertEquals(FolderMode.SingleBook, book.defaultFolderMode())
        assertEquals(2, book.audioFileCount())
        assertEquals(listOf(book), book.bookRoots())
    }

    @Test fun `hundreds of chapters remain one book with a stable root`() {
        val book = folder("Long book", *(1..150).map { audio("Chapter $it.mp3") }.toTypedArray())
        assertEquals(FolderMode.SingleBook, book.defaultFolderMode())
        assertEquals(150, book.audioFileCount())
        val library = folder("Library", book)
        assertEquals(listOf(book), library.children.flatMap { it.bookRoots() })
    }

    @Test fun `nested library and preview resolve the same distinct books`() {
        val first = folder("First", audio("1.mp3"), audio("2.mp3"))
        val second = folder("Second", audio("1.mp3"))
        val library = folder("My library", folder("An author", first, second))
        assertEquals(FolderMode.Audiobooks, library.defaultFolderMode())
        assertEquals(listOf(first, second), library.children.flatMap { it.bookRoots() })
    }

    @Test fun `multi disc book stays together`() {
        val book = folder("My book", folder("CD1", audio("01.mp3")), folder("CD2", audio("01.mp3")))
        assertEquals(FolderMode.SingleBook, book.defaultFolderMode())
        assertEquals(listOf(book), book.bookRoots())
    }

    @Test fun `a folder of several m4b books gives one book per file`() {
        val first = audio("Book One.m4b")
        val second = audio("Book Two.m4b")
        val series = folder("A series", first, second, audio("cover.jpg"))
        assertEquals(listOf(first, second), series.bookRoots())
    }

    @Test fun `a folder with one m4b and nothing else stays one book`() {
        val book = folder("One book", audio("Book.m4b"))
        assertEquals(listOf(book), book.bookRoots())
    }

    private fun audio(
        name: String,
        length: Long = 1,
    ) = Entry(name, false, length = length)

    private fun folder(
        name: String,
        vararg children: CachedDocumentFile,
    ) = Entry(name, true, children.toList())

    private data class Entry(
        override val name: String,
        override val isDirectory: Boolean,
        override val children: List<CachedDocumentFile> = emptyList(),
        override val length: Long = 0,
    ) : CachedDocumentFile {
        override val isFile = !isDirectory
        override val uri = "content://test/$name"
        override val lastModified = 0L
    }
}
