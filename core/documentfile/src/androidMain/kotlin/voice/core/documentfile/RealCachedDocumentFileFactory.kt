package voice.core.documentfile

import android.content.Context
import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding

@ContributesBinding(AppScope::class)
class RealCachedDocumentFileFactory(private val context: Context) : CachedDocumentFileFactory {
  override fun create(uri: String): CachedDocumentFile {
    val androidUri = uri.toUri()
    // Audiobooks that Raven generates from e-books live in app storage, not behind SAF.
    if (androidUri.scheme == "file") return FileBasedDocumentFile(java.io.File(androidUri.path!!))
    return RealCachedDocumentFile(context = context, androidUri = androidUri, preFilledContent = null)
  }
}
