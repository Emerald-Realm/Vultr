package voice.core.data

import voice.core.documentfile.CachedDocumentFile
import voice.core.documentfile.walk

/**
 * Resolves a file or folder into the whole books it contains, independent of how
 * deeply they are nested:
 * - an audio file is a single-file book,
 * - a folder that directly holds two or more .m4b files holds one book per .m4b file,
 * - any other folder that directly holds audio is one whole book (nested sub-folders such
 *   as discs or bonus content are folded in as chapters by the [ChapterParser]),
 * - a folder whose audio lives only in sub-folders is either a single multi-disc
 *   book (when those sub-folders look like discs/parts) or a container of several
 *   distinct books (e.g. an author or series folder), which is descended into.
 */
public fun CachedDocumentFile.bookRoots(): List<CachedDocumentFile> {
    if (isFile) {
        return if (isAudioFile()) listOf(this) else emptyList()
    }
    val children = children
    val audioFiles = children.filter { it.isAudioFile() }
    // An .m4b file is a whole book by convention, so a folder of several is a shelf, not one book.
    val wholeBookFiles = audioFiles.filter { it.name?.substringAfterLast('.')?.lowercase() == "m4b" }
    if (wholeBookFiles.size >= 2) {
        return wholeBookFiles
    }
    if (audioFiles.isNotEmpty()) {
        return listOf(this)
    }
    val audioSubFolders =
        children.filter { child ->
            child.isDirectory && child.walk().any { it.isAudioFile() }
        }
    return when {
        // No audio anywhere: keep the folder itself as a (currently empty) book so a
        // known book whose files are temporarily gone keeps its saved position.
        audioSubFolders.isEmpty() -> listOf(this)

        audioSubFolders.all { it.looksLikeBookPart() } -> listOf(this)

        else -> audioSubFolders.flatMap { it.bookRoots() }
    }
}

private fun CachedDocumentFile.looksLikeBookPart(): Boolean {
    val name = name?.trim()?.lowercase() ?: return false
    return name.toIntOrNull() != null || BOOK_PART_REGEX.matches(name)
}

private val BOOK_PART_REGEX =
    Regex("""^(cd|dis[ck]|part|pt|volume|vol|tape|chapter|ch)[\s._-]*\d+$""")
