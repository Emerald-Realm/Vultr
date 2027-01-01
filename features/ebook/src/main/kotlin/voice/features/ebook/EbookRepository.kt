package voice.features.ebook

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

  /** The books in the Completed tab. */
  fun completed(): Flow<List<SourceDocument>> = kotlinx.coroutines.flow.combine(documents(Libraries.EBOOK), progress()) { books, progress ->
    val byId = progress.associateBy { it.documentId }
    books.orEmpty().filter { byId[it.id].category() == ReadingCategory.Completed }
  }

  fun document(id: String): Flow<SourceDocument?> = dao.documentFlow(id)

  suspend fun getDocument(id: String): SourceDocument? = dao.document(id)

  /** Imports a document by reference. The source file is never copied, unpacked or changed. */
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
      // Raven reads the book from this file each time, so access must outlast a restart.
      if (!keepsAccess(uri)) {
        return@withContext ImportResult.Rejected("Raven cannot keep access to this file. Copy it to this phone and try again.")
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
        val book = openOriginal(uri, format, fallbackTitle)
        val manifest = book.manifest()
        saveManifest(id, manifest)
        title = manifest.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
        author = manifest.author
        chapterCount = manifest.chapters.size
        description = manifest.description
        cover = manifest.coverFile?.let { path -> book.resource(path)?.let { saveCover(id, path, it) } }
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

  private val openBooks = object : LinkedHashMap<String, OpenBook>(4, 0.75f, true) {
    override fun removeEldestEntry(eldest: Map.Entry<String, OpenBook>) = size > 2
  }

  /** Opens the listener's own file, or the unpacked copy of an earlier version when that file is gone. */
  internal suspend fun openBook(listed: SourceDocument): OpenBook = withContext(Dispatchers.IO) {
    synchronized(openBooks) { openBooks[listed.id] }?.takeIf { it.isCurrent() } ?: run {
      val book = try {
        openOriginal(dao.document(listed.id) ?: listed)
      } catch (e: Exception) {
        // The file may come back from the old copy, and a readable file does not wait for that.
        settleOldCopy(listed.id)
        val document = dao.document(listed.id) ?: listed
        runCatching { openOriginal(document) }.getOrNull() ?: run {
          Logger.w(e, "The original of ${document.id} cannot be opened")
          openOldCopy(document, DocumentFormat.valueOf(document.format)) ?: throw e
        }
      }
      synchronized(openBooks) { openBooks[listed.id] = book }
      book
    }
  }

  private fun openOriginal(document: SourceDocument): OpenBook =
    openOriginal(Uri.parse(document.sourceUri), DocumentFormat.valueOf(document.format), document.title, readManifest(document.id)) { fresh ->
      keepPositions(document.id, fresh)
    }

  /** Adds the chapters' positions to a list from an earlier version, so the book opens fast from now on. */
  private fun keepPositions(
    documentId: String,
    fresh: DocumentManifest,
  ) {
    val saved = readManifest(documentId) ?: return
    if (saved.edition == fresh.edition || saved.chapters.map { it.file } != fresh.chapters.map { it.file }) return
    saveManifest(
      documentId,
      saved.copy(chapters = saved.chapters.zip(fresh.chapters) { old, new -> old.copy(parts = new.parts) }, edition = fresh.edition),
    )
  }

  private fun closeBook(documentId: String) {
    synchronized(openBooks) { openBooks.remove(documentId) }
  }

  fun returnOldCopies() {
    cacheScope.launch {
      dao.allDocuments().forEach { document ->
        try {
          settleOldCopy(document.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (e: Exception) {
          Logger.w(e, "Could not settle the old copy of ${document.id}")
        }
      }
    }
  }

  private val settleLock = Mutex()
  private val settleLocks = mutableMapOf<String, Mutex>()
  private val settled = java.util.Collections.synchronizedSet(mutableSetOf<String>())

  /**
   * Removes the copy that an earlier version unpacked, once the listener's own file is proven to
   * give the same chapters. When that file is gone, it is made again from the copy first. Runs
   * once per app start and before the book opens, so an open book never loses its files.
   */
  private suspend fun settleOldCopy(documentId: String) {
    if (documentId in settled) return
    settleLock.withLock { settleLocks.getOrPut(documentId) { Mutex() } }.withLock {
      if (documentId in settled) return
      settleUnlocked(documentId)
      settled += documentId
    }
  }

  private suspend fun settleUnlocked(documentId: String) {
    val folder = workDir(documentId)
    if (folder.listFiles().orEmpty().none { it.name != MANIFEST }) return
    val document = dao.document(documentId) ?: return
    val unfinished = File(folder, UNFINISHED)
    if (unfinished.exists()) {
      BookReturn(context).remove(Uri.parse(unfinished.readText()))
      unfinished.delete()
    }
    if (givesAllChapters(document, Uri.parse(document.sourceUri))) return removeOldCopy(document)

    // Only an EPUB copy has all that its file had. A book taken out of the library stays as it is.
    if (document.format != DocumentFormat.EPUB.name || !EpubRebuilder.canRebuild(folder) || dao.libraries(documentId).isEmpty()) return
    val original = Uri.parse(document.sourceUri)
    if (canRead(original)) return
    val home = bookHome(original.authority, runCatching { DocumentsContract.getDocumentId(original) }.getOrNull()) ?: return
    val returned = BookReturn(context).put(
      original = original,
      home = home,
      name = epubName(home.name, document.title),
      noteTarget = { unfinished.writeText(it.toString()) },
      write = { EpubRebuilder.rebuild(folder, it) },
    ) ?: run {
      unfinished.delete()
      return
    }
    val source = listOf(original, returned).firstOrNull { givesAllChapters(document, it) }
    if (source == null) {
      BookReturn(context).remove(returned)
      unfinished.delete()
      return
    }
    val updated = document.copy(sourceUri = source.toString())
    updateDocument(documentId) { it.copy(sourceUri = source.toString()) }
    unfinished.delete()
    removeOldCopy(updated)
    Logger.i("Returned the file of $documentId")
  }

  private fun canRead(uri: Uri): Boolean =
    runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() ?: false

  private fun givesAllChapters(
    document: SourceDocument,
    uri: Uri,
  ): Boolean = runCatching {
    val book = openOriginal(document.copy(sourceUri = uri.toString()))
    val chapters = (readManifest(document.id) ?: book.manifest()).chapters
    chapters.isNotEmpty() && chapters.all { book.chapterHtml(it.file).isNotEmpty() }
  }.getOrDefault(false)

  private suspend fun removeOldCopy(document: SourceDocument) {
    val folder = workDir(document.id)
    val cover = document.coverPath?.let(::File)
    if (cover != null && cover.isFile && cover.canonicalPath.startsWith(folder.canonicalPath + File.separator)) {
      val kept = saveCover(document.id, cover.name, cover.readBytes())
      updateDocument(document.id) { it.copy(coverPath = kept.path) }
    }
    folder.listFiles().orEmpty().filter { it.name != MANIFEST }.forEach { it.deleteRecursively() }
    closeBook(document.id)
  }

  private fun openOriginal(
    uri: Uri,
    format: DocumentFormat,
    title: String,
    saved: DocumentManifest? = null,
    onConverted: (DocumentManifest) -> Unit = {},
  ): OpenBook {
    fun stream() = checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open file" }
    if (format != DocumentFormat.EPUB) {
      val book = DocumentConverter.convert(format, MemoryFiles(emptyMap()), ::stream, title)
      return OpenBook(MemoryFiles(emptyMap()), isCurrent = { canRead(uri) }) { book }
    }
    val files = try {
      ZipFiles { ParcelFileDescriptor.AutoCloseInputStream(checkNotNull(context.contentResolver.openFileDescriptor(uri, "r"))).channel }
    } catch (e: Exception) {
      Logger.w(e, "No direct access to $uri, reading it into memory")
      MemoryFiles.fromZip(stream())
    }
    check("META-INF/container.xml" in files) { "EPUB has no container.xml" }
    return OpenBook(files, saved, isCurrent = { (files as? ZipFiles)?.isCurrent() ?: canRead(uri) }) {
      Timing.measure("book.convert") { DocumentConverter.convert(format, files, ::stream, title) }.also { onConverted(it.manifest) }
    }
  }

  private fun openOldCopy(
    document: SourceDocument,
    format: DocumentFormat,
  ): OpenBook? {
    val chapters = readManifest(document.id)?.chapters ?: return null
    val files = FolderFiles(workDir(document.id))
    val rebuildable = format == DocumentFormat.EPUB && EpubRebuilder.canRebuild(workDir(document.id))
    if (!rebuildable && chapters.none { it.file in files }) return null
    // The listener's file is tried again each time the book opens.
    return OpenBook(files, isCurrent = { false }) {
      check(rebuildable) { "The old copy has no such chapter" }
      DocumentConverter.convert(format, files, { error("EPUB is read from its files") }, document.title)
    }
  }

  private fun keepsAccess(uri: Uri): Boolean {
    if (uri.scheme != "content") return true
    val tree = if (DocumentsContract.isTreeUri(uri)) DocumentsContract.getTreeDocumentId(uri) else null
    return context.contentResolver.persistedUriPermissions.any { kept ->
      kept.isReadPermission && (
        kept.uri == uri ||
          tree != null && kept.uri.authority == uri.authority && DocumentsContract.isTreeUri(kept.uri) &&
          DocumentsContract.getTreeDocumentId(kept.uri) == tree
        )
    }
  }

  private fun readManifest(documentId: String): DocumentManifest? = File(workDir(documentId), MANIFEST).takeIf { it.exists() }
    ?.let { runCatching { json.decodeFromString(DocumentManifest.serializer(), it.readText()) }.getOrNull() }

  private fun saveManifest(
    documentId: String,
    manifest: DocumentManifest,
  ) {
    File(workDir(documentId).apply { mkdirs() }, MANIFEST).writeText(json.encodeToString(DocumentManifest.serializer(), manifest))
  }

  private fun saveCover(
    id: String,
    path: String,
    bytes: ByteArray,
  ): File = File(context.filesDir, "ebook-covers/$id.${path.substringAfterLast('.', "jpg")}").apply {
    parentFile?.mkdirs()
    writeBytes(bytes)
  }

  /** The chapter list, worked out again when it is missing or from an older version. */
  suspend fun manifest(document: SourceDocument): DocumentManifest? = withContext(Dispatchers.IO) {
    val format = DocumentFormat.valueOf(document.format)
    if (!format.reflowable) return@withContext null
    val saved = readManifest(document.id)
    if (saved != null && !needsNewChapters(document, format, saved)) return@withContext saved
    val manifest = runCatching { openBook(document).manifest() }.getOrElse { error ->
      // The file cannot be read now; an older chapter list still shows what the book holds.
      if (saved != null) return@withContext saved else throw error
    }
    saveManifest(document.id, manifest)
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

  /** Holds the chapter list, and for books from earlier versions an unpacked copy. */
  private fun workDir(documentId: String): File = File(context.filesDir, "ebooks/$documentId")

  private val progressLock = Mutex()

  suspend fun readingProgress(documentId: String): ReadingProgress? = progressLock.withLock { dao.progress(documentId) }

  suspend fun saveProgress(progress: ReadingProgress) {
    progressLock.withLock { dao.putProgress(progress) }
  }

  /** Saves in call order and outlives the reader, so the last line is kept when it closes. */
  fun saveProgressNow(progress: ReadingProgress) {
    cacheScope.launch(start = CoroutineStart.UNDISPATCHED) { saveProgress(progress) }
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

  /** Some sources (cloud storage, chat apps, the Downloads list) give a name but no folder. */
  private fun hiddenPath(uri: Uri): String {
    fun column(name: String) = runCatching {
      context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
    val name = column(OpenableColumns.DISPLAY_NAME)
    if (uri.authority == MediaStore.AUTHORITY) {
      val folder = column(MediaStore.MediaColumns.RELATIVE_PATH)?.trim('/')
      if (folder != null && name != null) return "Internal storage/$folder/$name"
    }
    val provider = uri.authority?.let { context.packageManager.resolveContentProvider(it, 0) }?.loadLabel(context.packageManager)
    return listOfNotNull(provider ?: "Location not known", name).joinToString("/")
  }

  internal suspend fun fileLocation(listed: SourceDocument): EbookFileLocation = withContext(Dispatchers.IO) {
    settleOldCopy(listed.id)
    val document = dao.document(listed.id) ?: listed
    val uri = Uri.parse(document.sourceUri)
    val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
    EbookFileLocation(readablePath(uri.authority, documentId) ?: hiddenPath(uri), canRead(uri))
  }

  fun openPdf(document: SourceDocument): ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(Uri.parse(document.sourceUri), "r")

  private companion object {
    const val GLOBAL = "global"
    const val MANIFEST = "raven_manifest.json"
    const val UNFINISHED = "raven_return.txt"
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
