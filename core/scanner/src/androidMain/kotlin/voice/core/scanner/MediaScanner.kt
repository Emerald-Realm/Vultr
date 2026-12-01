package voice.core.scanner

import androidx.core.net.toUri
import dev.zacsweers.metro.Inject
import voice.core.data.BookId
import voice.core.data.audioFileCount
import voice.core.data.bookRoots
import voice.core.data.folders.FolderType
import voice.core.data.isAudioFile
import voice.core.data.repo.BookContentRepo
import voice.core.documentfile.CachedDocumentFile
import voice.core.documentfile.walk
import voice.core.logging.api.Logger

@Inject
internal class MediaScanner(
    private val contentRepo: BookContentRepo,
    private val chapterParser: ChapterParser,
    private val bookParser: BookParser,
    private val deviceHasPermissionBug: DeviceHasStoragePermissionBug,
    private val excludedBooks: ExcludedBooks,
) {
    suspend fun scan(folders: Map<FolderType, List<CachedDocumentFile>>) {
        val allFiles =
            folders.flatMap { (folderType, files) ->
                when (folderType) {
                    FolderType.SingleFile, FolderType.SingleFolder -> {
                        files
                    }

                    FolderType.Root -> {
                        // Each child is resolved into one or more whole books, so nested
                        // structures (author → book, series → book) and multi-disc books are
                        // recognized correctly instead of being merged or split blindly.
                        files.flatMap { root ->
                            root.children.flatMap { child -> child.bookRoots() }
                        }
                    }

                    FolderType.Author -> {
                        files.flatMap { folder ->
                            folder.children.flatMap { author ->
                                if (author.isFile) {
                                    listOf(author)
                                } else {
                                    author.children
                                }
                            }
                        }
                    }
                }
            }

        val excluded = excludedBooks.all()
        val files = allFiles.filter { it.uri !in excluded }
        contentRepo.setAllInactiveExcept(files.map { BookId(it.uri) })

        val probeFile = folders.values.flatten().findProbeFile()
        if (probeFile != null) {
            if (deviceHasPermissionBug.checkForBugAndSet(probeFile)) {
                Logger.w("Device has permission bug, aborting scan! Probed $probeFile")
                return
            }
        }

        files
            .sortedBy { it.audioFileCount() }
            .forEach { file ->
                try {
                    scan(file)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Logger.e(error, "Could not import audiobook ${file.name}")
                }
            }
    }

    private fun List<CachedDocumentFile>.findProbeFile(): CachedDocumentFile? =
        asSequence()
            .flatMap { it.walk() }
            .firstOrNull { child ->
                child.isAudioFile() && child.uri.toUri().authority == "com.android.externalstorage.documents"
            }

    private suspend fun scan(file: CachedDocumentFile) {
        val chapters = chapterParser.parse(file)
        if (chapters.isEmpty()) return

        val content = bookParser.parseAndStore(chapters, file)

        val chapterIds = chapters.map { it.id }
        val currentChapterGone = content.currentChapter !in chapterIds
        val currentChapter = if (currentChapterGone) chapterIds.first() else content.currentChapter
        val positionInChapter = if (currentChapterGone) 0 else content.positionInChapter
        val updated =
            content.copy(
                chapters = chapterIds,
                currentChapter = currentChapter,
                positionInChapter = positionInChapter,
                isActive = true,
            )
        if (content != updated) {
            validateIntegrity(updated, chapters)
            contentRepo.put(updated)
        }
    }
}
