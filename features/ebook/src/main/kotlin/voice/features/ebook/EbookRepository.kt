package voice.features.ebook

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import voice.core.data.ebook.EbookDao
import voice.core.data.ebook.Libraries
import voice.core.data.ebook.LibraryMembership
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.ReadingSettingsRow
import voice.core.data.ebook.SourceDocument
import voice.core.logging.api.Logger
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

sealed interface ImportResult {
  data class Imported(val document: SourceDocument, val alreadyPresent: Boolean) : ImportResult

  data class Rejected(val reason: String) : ImportResult
}

@SingleIn(AppScope::class)
@Inject
class EbookRepository(
  private val context: Context,
  private val dao: EbookDao,
  private val preferences: EbookPreferences,
) {

  private val json = Json { ignoreUnknownKeys = true }

  // Kept warm for the whole app, so returning to a library shows its books in the first frame
  // instead of an empty screen while the database is read again.
  private val cacheScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
  private val documentFlows = mutableMapOf<String, kotlinx.coroutines.flow.StateFlow<List<SourceDocument>?>>()
  private val progressFlow = dao.allProgress()
    .stateIn(cacheScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

  fun documents(library: String): kotlinx.coroutines.flow.StateFlow<List<SourceDocument>?> = synchronized(documentFlows) {
    documentFlows.getOrPut(library) {
      dao.documentsIn(library).stateIn(cacheScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)
    }
  }

  fun progress(): kotlinx.coroutines.flow.StateFlow<List<ReadingProgress>> = progressFlow

  fun document(id: String): Flow<SourceDocument?> = dao.documentFlow(id)

  suspend fun getDocument(id: String): SourceDocument? = dao.document(id)

  /** Imports a document by reference. The source file is never copied or changed. */
  suspend fun import(
    uri: Uri,
    addToEbookLibrary: Boolean,
  ): ImportResult = withContext(Dispatchers.IO) {
    Timing.mark("import.start")
    try {
      try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      } catch (e: SecurityException) {
        Logger.w(e, "No persistable permission for $uri")
      }
      dao.documentBySource(uri.toString())?.let { existing ->
        if (addToEbookLibrary) dao.putMembership(LibraryMembership(existing.id, Libraries.EBOOK, System.currentTimeMillis()))
        return@withContext ImportResult.Imported(existing, alreadyPresent = true)
      }
      val (name, size) = nameAndSize(uri)
      val head = context.contentResolver.openInputStream(uri)?.use { it.readHead(4096) } ?: error("Cannot open file")
      val format = DocumentFormat.detect(head, name) {
        context.contentResolver.openInputStream(uri)!!.use { DocumentFormat.zipEntryNames(ZipInputStream(it)) }
      } ?: return@withContext ImportResult.Rejected("Raven does not recognise this file type.")
      if (!format.supported) return@withContext ImportResult.Rejected("${format.label} files are not supported yet.")
      if (isProtected(uri, format)) {
        return@withContext ImportResult.Rejected("This book is protected by DRM (copy protection). Raven cannot open protected books.")
      }
      if (format !in preferences.enabledFormats.value) {
        return@withContext ImportResult.Rejected("${format.label} import is turned off in Settings.")
      }

      val id = UUID.randomUUID().toString()
      val fallbackTitle = name?.substringBeforeLast('.') ?: "Untitled"
      var title = fallbackTitle
      var author: String? = null
      var chapterCount = 0
      var cover: File? = null
      var description: String? = null
      if (format == DocumentFormat.PDF) {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
          PdfRenderer(descriptor).use { renderer ->
            chapterCount = renderer.pageCount
            cover = renderPdfCover(renderer, id)
          }
        }
      } else {
        val manifest = DocumentConverter.convert(format, { context.contentResolver.openInputStream(uri)!! }, workDir(id), fallbackTitle)
        File(workDir(id), MANIFEST).writeText(json.encodeToString(DocumentManifest.serializer(), manifest))
        title = manifest.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
        author = manifest.author
        chapterCount = manifest.chapters.size
        description = manifest.description
        cover = manifest.coverFile?.let { File(workDir(id), it) }?.takeIf { it.exists() }
      }
      val bounds = cover?.let { file ->
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
      }
      val document = SourceDocument(
        id = id,
        sourceUri = uri.toString(),
        format = format.name,
        title = title,
        author = author,
        coverPath = cover?.path,
        coverWidth = bounds?.outWidth?.takeIf { it > 0 },
        coverHeight = bounds?.outHeight?.takeIf { it > 0 },
        chapterCount = chapterCount,
        sizeBytes = size,
        addedAt = System.currentTimeMillis(),
        description = description,
      )
      dao.putDocument(document)
      if (addToEbookLibrary) dao.putMembership(LibraryMembership(id, Libraries.EBOOK, System.currentTimeMillis()))
      Timing.mark("import.done format=${document.format} chapters=${document.chapterCount}")
      ImportResult.Imported(document, alreadyPresent = false)
    } catch (e: Exception) {
      Logger.w(e, "Import failed for $uri")
      ImportResult.Rejected("Raven could not read this file.")
    }
  }

  /** Raven does not remove copy protection, so protected books are refused at import. */
  private fun isProtected(
    uri: Uri,
    format: DocumentFormat,
  ): Boolean = when (format) {
    DocumentFormat.EPUB -> context.contentResolver.openInputStream(uri)!!.use { input ->
      val entries = DocumentFormat.zipEntryNames(ZipInputStream(input))
      // encryption.xml can also mark only obfuscated fonts, which are not DRM.
      "META-INF/rights.xml" in entries || "META-INF/encryption.xml" in entries && epubEncryptsContent(uri)
    }
    DocumentFormat.PDF -> context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
      try {
        PdfRenderer(descriptor).close()
        false
      } catch (_: SecurityException) {
        true
      }
    } ?: false
    else -> false
  }

  private fun epubEncryptsContent(uri: Uri): Boolean = context.contentResolver.openInputStream(uri)!!.use { input ->
    val zip = ZipInputStream(input)
    if (generateSequence { zip.nextEntry }.none { it.name == "META-INF/encryption.xml" }) return false
    val xml = zip.readBytes().toString(Charsets.UTF_8)
    val algorithms = Regex("Algorithm=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
    algorithms.any { !it.contains("obfuscation") && !it.contains("idpf.org/2008/embedding") && !it.contains("ns.adobe.com/pdf/enc#RC") }
  }

  /**
   * Imports every book in a folder and its sub-folders whose type is turned on. Files of other
   * types are skipped silently. The folder access is kept so Raven can reopen the books.
   */
  suspend fun importFolder(
    treeUri: Uri,
    addToEbookLibrary: Boolean,
    onProgress: (done: Int, total: Int) -> Unit,
  ): List<ImportResult> = withContext(Dispatchers.IO) {
    try {
      context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (e: SecurityException) {
      Logger.w(e, "No persistable permission for $treeUri")
    }
    val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
    val extensions = preferences.enabledFormats.value.flatMap { formatExtensions(it) }.toSet()
    val files = mutableListOf<androidx.documentfile.provider.DocumentFile>()
    fun walk(folder: androidx.documentfile.provider.DocumentFile, depth: Int) {
      if (depth > 8) return
      folder.listFiles().forEach { child ->
        when {
          child.isDirectory -> walk(child, depth + 1)
          child.name?.substringAfterLast('.', "")?.lowercase() in extensions -> files += child
        }
      }
    }
    walk(root, 0)
    files.mapIndexed { index, file ->
      onProgress(index, files.size)
      import(file.uri, addToEbookLibrary)
    }.also { onProgress(files.size, files.size) }
  }

  fun extensionsOf(format: DocumentFormat): List<String> = formatExtensions(format)

  private fun formatExtensions(format: DocumentFormat): List<String> = when (format) {
    DocumentFormat.PDF -> listOf("pdf")
    DocumentFormat.EPUB -> listOf("epub")
    DocumentFormat.DOCX -> listOf("docx")
    DocumentFormat.DOC -> listOf("doc")
    DocumentFormat.TXT -> listOf("txt")
    DocumentFormat.RTF -> listOf("rtf")
    DocumentFormat.HTML -> listOf("html", "htm", "xhtml")
    DocumentFormat.MARKDOWN -> listOf("md", "markdown")
  }

  /** "Mark as completed" (1) or "Mark as not started" (0), like the audiobook library. */
  suspend fun markProgress(
    document: SourceDocument,
    finished: Boolean,
  ) {
    val current = dao.progress(document.id)
    val lastChapter = (document.chapterCount - 1).coerceAtLeast(0)
    dao.putProgress(
      ReadingProgress(
        documentId = document.id,
        chapterIndex = if (finished) lastChapter else 0,
        chapterFraction = if (finished) 1f else 0f,
        pdfPage = if (finished) lastChapter else 0,
        pdfMode = current?.pdfMode.orEmpty(),
        progress = if (finished) 1f else 0f,
        lastOpenedAt = current?.lastOpenedAt ?: System.currentTimeMillis(),
      ),
    )
  }

  suspend fun updateDocument(
    documentId: String,
    update: (SourceDocument) -> SourceDocument,
  ) {
    val current = dao.document(documentId) ?: return
    dao.putDocument(update(current))
  }

  suspend fun removeFromEbookLibrary(documentId: String) {
    dao.removeMembership(documentId, Libraries.EBOOK)
  }

  /** Rebuilds the reader chapters when the app storage was cleared. */
  suspend fun manifest(document: SourceDocument): DocumentManifest? = withContext(Dispatchers.IO) {
    val format = DocumentFormat.valueOf(document.format)
    if (!format.reflowable) return@withContext null
    val file = File(workDir(document.id), MANIFEST)
    val saved = file.takeIf { it.exists() }?.let { runCatching { json.decodeFromString(DocumentManifest.serializer(), it.readText()) }.getOrNull() }
    if (saved != null && !needsNewChapters(document, format, saved)) return@withContext saved
    val uri = Uri.parse(document.sourceUri)
    val manifest = runCatching {
      DocumentConverter.convert(format, { context.contentResolver.openInputStream(uri)!! }, workDir(document.id), document.title)
    }.getOrElse { error ->
      // The original file is gone or unreadable; an older chapter list still opens the book.
      if (saved != null) return@withContext saved else throw error
    }
    file.writeText(json.encodeToString(DocumentManifest.serializer(), manifest))
    if (manifest.chapters.size != document.chapterCount) {
      dao.document(document.id)?.let { dao.putDocument(it.copy(chapterCount = manifest.chapters.size)) }
    }
    manifest
  }

  /**
   * EPUBs imported before chapters followed the table of contents are rebuilt once. A book with
   * audio keeps its old chapters, because its audio and read-along are stored by chapter number.
   */
  private fun needsNewChapters(
    document: SourceDocument,
    format: DocumentFormat,
    manifest: DocumentManifest,
  ): Boolean {
    if (format != DocumentFormat.EPUB || manifest.version >= DocumentManifest.CURRENT_VERSION) return false
    val readAlong = File(context.filesDir, "read-along/${document.id}")
    return readAlong.listFiles()?.none { it.name.endsWith(".json") && it.name != "voices.json" } ?: true
  }

  fun workDir(documentId: String): File = File(context.filesDir, "ebooks/$documentId")

  suspend fun readingProgress(documentId: String): ReadingProgress? = dao.progress(documentId)

  suspend fun saveProgress(progress: ReadingProgress) {
    dao.putProgress(progress)
  }

  suspend fun globalSettings(): ReadingSettings = dao.settings(GLOBAL)?.let(::decodeSettings) ?: ReadingSettings()

  /** The book's own settings, or null when it follows the global defaults. */
  suspend fun bookSettings(documentId: String): ReadingSettings? = dao.settings(documentId)?.let(::decodeSettings)

  suspend fun saveGlobalSettings(settings: ReadingSettings) {
    dao.putSettings(ReadingSettingsRow(GLOBAL, json.encodeToString(ReadingSettings.serializer(), settings)))
  }

  suspend fun saveBookSettings(
    documentId: String,
    settings: ReadingSettings?,
  ) {
    if (settings == null) {
      dao.deleteSettings(documentId)
    } else {
      dao.putSettings(ReadingSettingsRow(documentId, json.encodeToString(ReadingSettings.serializer(), settings)))
    }
  }

  private fun decodeSettings(row: ReadingSettingsRow): ReadingSettings? = runCatching {
    json.decodeFromString(ReadingSettings.serializer(), row.json)
  }.getOrNull()

  private fun renderPdfCover(
    renderer: PdfRenderer,
    id: String,
  ): File? = runCatching {
    if (renderer.pageCount == 0) return null
    renderer.openPage(0).use { page ->
      val width = 600
      val height = (width * page.height / page.width.toFloat()).toInt().coerceIn(1, 1600)
      val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      bitmap.eraseColor(Color.WHITE)
      page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
      val file = File(context.filesDir, "ebook-covers/$id.jpg").apply { parentFile?.mkdirs() }
      file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
      bitmap.recycle()
      file
    }
  }.getOrNull()

  private fun nameAndSize(uri: Uri): Pair<String?, Long> {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) return cursor.getString(0) to (cursor.getLong(1))
    }
    return uri.lastPathSegment to 0L
  }

  fun openPdf(document: SourceDocument): ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(Uri.parse(document.sourceUri), "r")

  private companion object {
    const val GLOBAL = "global"
    const val MANIFEST = "raven_manifest.json"
  }
}

// InputStream.readNBytes needs API 33.
private fun java.io.InputStream.readHead(limit: Int): ByteArray {
  val buffer = ByteArray(limit)
  var read = 0
  while (read < limit) {
    val count = read(buffer, read, limit - read)
    if (count < 0) break
    read += count
  }
  return buffer.copyOf(read)
}
