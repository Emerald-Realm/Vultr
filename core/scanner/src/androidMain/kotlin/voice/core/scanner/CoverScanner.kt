package voice.core.scanner

import android.content.Context
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import voice.core.data.Book
import voice.core.data.toUri
import voice.core.logging.api.Logger
import java.io.File
import java.io.IOException
import java.io.InputStream
import android.provider.DocumentsContract
import android.net.Uri

@Inject
internal class CoverScanner(
    private val context: Context,
    private val coverSaver: CoverSaver,
    private val coverExtractor: CoverExtractor,
) {
    suspend fun scan(books: List<Book>) {
        books.forEach {
            try {
                findCoverForBook(it)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Logger.e(error, "Could not extract audiobook cover")
            }
        }
    }

    private suspend fun findCoverForBook(book: Book) {
        val coverFile = book.content.cover
        if (coverFile != null && File(coverFile).exists()) {
            return
        }

        val foundOnDisc = findAndSaveCoverFromDisc(book)
        if (foundOnDisc) {
            return
        }

        scanForEmbeddedCover(book)
    }

    private suspend fun findAndSaveCoverFromDisc(book: Book): Boolean =
        withContext(Dispatchers.IO) {
            val images = folderImages(book.id.toUri()).sortedBy { coverNamePriority(it.first) }
            for ((name, open) in images) {
                val coverFile = coverSaver.newBookCoverFile()
                val worked =
                    try {
                        open()?.use { input ->
                            coverFile.outputStream().use { output -> input.copyTo(output) }
                        } != null
                    } catch (e: IOException) {
                        Logger.w(e, "Error while copying the cover $name")
                        false
                    } catch (e: IllegalStateException) {
                        // On some Samsung Devices, openInputStream throws this exception, though it should not.
                        Logger.w(e, "Error while copying the cover $name")
                        false
                    }
                if (worked) {
                    coverSaver.setBookCover(coverFile, book.id)
                    return@withContext true
                }
            }
            false
        }

    /**
     * Images directly inside the book's own folder. A single-file book has no folder of its own:
     * DocumentFile.fromTreeUri would return the root the listener picked, and Raven would take
     * another book's artwork from there.
     */
    private fun folderImages(uri: Uri): List<Pair<String?, () -> InputStream?>> {
        if (uri.scheme == "file") {
            val folder = File(uri.path ?: return emptyList())
            if (!folder.isDirectory) return emptyList()
            return folder.listFiles().orEmpty()
                .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
                .map { file -> file.name to { file.inputStream() } }
        }
        val documentId = when {
            DocumentsContract.isDocumentUri(context, uri) -> DocumentsContract.getDocumentId(uri)
            DocumentsContract.isTreeUri(uri) -> DocumentsContract.getTreeDocumentId(uri)
            else -> return emptyList()
        }
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val mimeType = context.contentResolver.getType(DocumentsContract.buildDocumentUriUsingTree(uri, documentId))
        if (mimeType != DocumentsContract.Document.MIME_TYPE_DIR) return emptyList()
        val result = mutableListOf<Pair<String?, () -> InputStream?>>()
        context.contentResolver.query(children, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val childMime = cursor.getString(2) ?: continue
                if (!childMime.startsWith("image/")) continue
                val childUri = DocumentsContract.buildDocumentUriUsingTree(uri, cursor.getString(0))
                result += cursor.getString(1) to { context.contentResolver.openInputStream(childUri) }
            }
        }
        return result
    }

    private fun coverNamePriority(name: String?): Int {
        val lower = name?.lowercase() ?: return LAST_PRIORITY
        return when {
            lower.startsWith("cover") -> 0
            lower.startsWith("folder") -> 1
            lower.startsWith("front") -> 2
            lower.startsWith("album") || lower.contains("albumart") -> 3
            lower.contains("artwork") || lower.contains("art") -> 4
            else -> LAST_PRIORITY
        }
    }

    private suspend fun scanForEmbeddedCover(book: Book) {
        val coverFile = coverSaver.newBookCoverFile()
        book.chapters
            .take(5)
            .forEach { chapter ->
                val success =
                    coverExtractor.extractCover(
                        input = chapter.id.toUri(),
                        outputFile = coverFile,
                    )
                if (success && coverFile.exists() && coverFile.length() > 0) {
                    coverSaver.setBookCover(coverFile, bookId = book.id)
                    return
                }
            }
    }
}

private const val LAST_PRIORITY = Int.MAX_VALUE
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
