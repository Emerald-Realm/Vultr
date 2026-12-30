package voice.features.ebook

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import voice.core.logging.api.Logger

/** Gives the reader page the pictures, fonts and styles from inside the book. Nothing comes from the network. */
internal class BookPageClient(private val book: OpenBook) : WebViewClient() {

  override fun shouldInterceptRequest(
    view: WebView,
    request: WebResourceRequest,
  ): WebResourceResponse? {
    if (request.url.scheme == "data" || request.url.scheme == "blob") return null
    val path = request.url.takeIf { it.host == HOST }?.path?.trimStart('/')
    val bytes = path?.let {
      try {
        book.resource(it)
      } catch (e: Exception) {
        Logger.w(e, "Could not read a file from the book")
        null
      }
    } ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArray(0).inputStream())
    // The page address is made up, so fonts need leave to load from it.
    return WebResourceResponse(mimeType(path), null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), bytes.inputStream())
  }

  override fun shouldOverrideUrlLoading(
    view: WebView,
    request: WebResourceRequest,
  ): Boolean {
    val url = request.url
    if (url.host != HOST && url.scheme in setOf("http", "https", "mailto")) {
      try {
        view.context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      } catch (e: ActivityNotFoundException) {
        Logger.w(e, "No app opens this link")
      }
    }
    return true
  }

  companion object {
    private const val HOST = "book.raven.invalid"

    /** The address of a chapter's folder, so the book's relative links work. */
    fun baseUrl(chapterPath: String): String = Uri.Builder().scheme("https").authority(HOST)
      .path(chapterPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "/" else "/$it/" }).build().toString()

    internal fun mimeType(path: String): String = when (val extension = path.substringAfterLast('.', "").lowercase()) {
      "css" -> "text/css"
      "svg" -> "image/svg+xml"
      "xhtml" -> "application/xhtml+xml"
      "otf" -> "font/otf"
      "ttf" -> "font/ttf"
      "woff" -> "font/woff"
      "woff2" -> "font/woff2"
      else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }
  }
}
