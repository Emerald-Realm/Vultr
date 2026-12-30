package voice.features.ebook

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import voice.core.initializer.AppInitializer
import voice.core.logging.api.Logger
import java.io.File
import java.io.OutputStream

/** The folder and name a book had in shared storage. [volume] is "primary" or the id of an SD card. */
internal data class BookHome(
  val volume: String,
  val folder: String,
  val name: String?,
) {
  /** Android lets an app add books to these folders without asking. */
  val open: Boolean get() = folder.substringBefore('/') in setOf("Download", "Documents")
}

/** Null for a book that did not come from the phone's own storage. */
internal fun bookHome(
  authority: String?,
  documentId: String?,
): BookHome? {
  if (documentId == null) return null
  fun home(
    volume: String,
    path: String,
  ) = path.trim('/').takeIf { it.isNotEmpty() }?.let { BookHome(volume, it.substringBeforeLast('/', ""), it.substringAfterLast('/')) }
  return when (authority) {
    "com.android.externalstorage.documents" -> {
      val path = documentId.substringAfter(':', "")
      when (val volume = documentId.substringBefore(':')) {
        "home" -> home("primary", "Documents/$path")
        else -> home(volume, path)
      }
    }
    "com.android.providers.downloads.documents" -> {
      if (documentId.startsWith("raw:/storage/emulated/0/")) {
        home("primary", documentId.removePrefix("raw:/storage/emulated/0/"))
      } else {
        BookHome("primary", "Download", name = null)
      }
    }
    else -> null
  }
}

/** Puts a book file back into shared storage. */
internal class BookReturn(private val context: Context) {

  private val resolver = context.contentResolver

  /**
   * Creates [name] in the folder the book came from, or in "Download/Raven" when Android does not
   * let Raven write there. Returns null when nothing was written, for example because a file
   * that Raven cannot read already stands there.
   *
   * @param noteTarget told of the new file before it is filled, so a half-written one can be removed later
   */
  fun put(
    original: Uri,
    home: BookHome,
    name: String,
    noteTarget: (Uri) -> Unit,
    write: (OutputStream) -> Unit,
  ): Uri? {
    if (standsAlready(home)) return null
    val target = createInGrantedFolder(original, name) ?: createInMediaStore(home, name) ?: return null
    try {
      noteTarget(target)
      checkNotNull(resolver.openOutputStream(target, "w")) { "Cannot write the book" }.use(write)
      return target
    } catch (e: Exception) {
      Logger.w(e, "Could not return a book")
      remove(target)
      return null
    }
  }

  fun remove(uri: Uri) {
    try {
      if (uri.authority == MediaStore.AUTHORITY) resolver.delete(uri, null, null) else DocumentsContract.deleteDocument(resolver, uri)
    } catch (e: Exception) {
      Logger.w(e, "Could not remove an unfinished book")
    }
  }

  @Suppress("SdCardPath")
  private fun standsAlready(home: BookHome): Boolean {
    val name = home.name ?: return false
    val root = if (home.volume == "primary") "/storage/emulated/0" else "/storage/${home.volume}"
    return File("$root/${home.folder}/$name").exists()
  }

  /** Works in any folder that the listener gave Raven to write in, which audiobook folders are. */
  private fun createInGrantedFolder(
    original: Uri,
    name: String,
  ): Uri? = try {
    val tree = original.takeIf(DocumentsContract::isTreeUri)?.let(DocumentsContract::getTreeDocumentId)
    val writable = tree != null && resolver.persistedUriPermissions.any {
      it.isWritePermission && it.uri.authority == original.authority && DocumentsContract.isTreeUri(it.uri) &&
        DocumentsContract.getTreeDocumentId(it.uri) == tree
    }
    if (!writable) {
      null
    } else {
      val parent = DocumentsContract.getDocumentId(original).substringBeforeLast('/', "").ifEmpty { tree }
      DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(original, parent), EPUB_TYPE, name)
    }
  } catch (e: Exception) {
    Logger.w(e, "The book's folder cannot be written")
    null
  }

  private fun createInMediaStore(
    home: BookHome,
    name: String,
  ): Uri? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val volume = if (home.volume == "primary") MediaStore.VOLUME_EXTERNAL_PRIMARY else home.volume.lowercase()
    // A card that is not in the phone may come back with the book on it.
    if (volume !in MediaStore.getExternalVolumeNames(context)) return null
    if (home.open) return insert(volume, home.folder, name, exactName = true)
    return insert(MediaStore.VOLUME_EXTERNAL_PRIMARY, FALLBACK_FOLDER, name, exactName = false)
  }

  @RequiresApi(Build.VERSION_CODES.Q)
  private fun insert(
    volume: String,
    folder: String,
    name: String,
    exactName: Boolean,
  ): Uri? = try {
    val values = ContentValues().apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, name)
      put(MediaStore.MediaColumns.MIME_TYPE, EPUB_TYPE)
      put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/")
    }
    val uri = resolver.insert(MediaStore.Files.getContentUri(volume), values)
    val given = uri?.let { created ->
      resolver.query(created, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }
    // Android changes the name when a file with that name is there, so the book was never gone.
    if (uri != null && exactName && given != name) {
      remove(uri)
      null
    } else {
      uri
    }
  } catch (e: Exception) {
    Logger.w(e, "Could not create a book in $folder")
    null
  }

  internal companion object {
    const val EPUB_TYPE = "application/epub+zip"
    const val FALLBACK_FOLDER = "Download/Raven"
  }
}

/** Earlier versions unpacked each e-book into app storage. This gives those books back at the first start. */
@ContributesIntoSet(AppScope::class)
class BookReturnInitializer(private val repository: EbookRepository) : AppInitializer {
  override fun onAppStart() {
    repository.returnOldCopies()
  }
}
