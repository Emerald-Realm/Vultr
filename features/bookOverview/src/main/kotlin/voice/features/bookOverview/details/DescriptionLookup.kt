package voice.features.bookOverview.details

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

data class DescriptionSuggestion(
  val text: String,
  val source: String,
  val matchedTitle: String,
)

sealed interface DescriptionLookupResult {
  data class Found(val suggestions: List<DescriptionSuggestion>) : DescriptionLookupResult
  data object NotFound : DescriptionLookupResult
  data object Offline : DescriptionLookupResult
}

data class GoogleBooksApiKey(
  val value: String?,
  val packageName: String? = null,
  val certificateSha1: String? = null,
)

@Inject
class DescriptionLookup(
  private val client: OkHttpClient,
  private val googleBooksApiKey: GoogleBooksApiKey,
) {

  suspend fun find(
    title: String,
    author: String?,
  ): DescriptionLookupResult {
    val query = cleanBookTitle(title)
    if (query.isBlank()) return DescriptionLookupResult.NotFound
    val cleanAuthor = author?.trim()?.takeIf { it.isNotEmpty() }
    val results = coroutineScope {
      listOf(
        async { runCatching { googleBooks(query, cleanAuthor) } },
        async { runCatching { openLibrary(query, cleanAuthor) } },
      ).awaitAll()
    }
    val suggestions = distinctSuggestions(results.flatMap { it.getOrNull().orEmpty() })
    return when {
      suggestions.isNotEmpty() -> DescriptionLookupResult.Found(suggestions)
      results.all { it.exceptionOrNull() is IOException } -> DescriptionLookupResult.Offline
      else -> DescriptionLookupResult.NotFound
    }
  }

  private suspend fun googleBooks(
    title: String,
    author: String?,
  ): List<DescriptionSuggestion> {
    val q = buildString {
      append("intitle:").append(title)
      if (author != null) append(" inauthor:").append(author)
    }
    val url = "https://www.googleapis.com/books/v1/volumes".toHttpUrl().newBuilder()
      .addQueryParameter("q", q)
      .addQueryParameter("maxResults", "5")
      .addQueryParameter("printType", "books")
      .apply { googleBooksApiKey.value?.let { addQueryParameter("key", it) } }
      .build()
    val headers = buildMap {
      if (googleBooksApiKey.value != null) {
        googleBooksApiKey.packageName?.let { put("X-Android-Package", it) }
        googleBooksApiKey.certificateSha1?.let { put("X-Android-Cert", it) }
      }
    }
    return parseGoogleBooks(get(url, headers))
  }

  private suspend fun openLibrary(
    title: String,
    author: String?,
  ): List<DescriptionSuggestion> {
    val url = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
      .addQueryParameter("title", title)
      .apply { if (author != null) addQueryParameter("author", author) }
      .addQueryParameter("limit", "3")
      .addQueryParameter("fields", "key,title")
      .build()
    return parseOpenLibrarySearch(get(url)).mapNotNull { (key, workTitle) ->
      val text = runCatching { parseOpenLibraryWork(get("https://openlibrary.org$key.json".toHttpUrl())) }.getOrNull()
      text?.let { DescriptionSuggestion(it, OPEN_LIBRARY, workTitle) }
    }
  }

  private suspend fun get(
    url: HttpUrl,
    headers: Map<String, String> = emptyMap(),
  ): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(url).header("Accept", "application/json")
      .apply { headers.forEach { (name, value) -> header(name, value) } }
      .build()
    client.newCall(request).execute().use { response ->
      if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
      response.body.string()
    }
  }
}

internal const val GOOGLE_BOOKS = "Google Books"
internal const val OPEN_LIBRARY = "Open Library"
private const val MIN_DESCRIPTION_LENGTH = 40
private val json = Json { ignoreUnknownKeys = true }

internal fun parseGoogleBooks(body: String): List<DescriptionSuggestion> {
  val items = json.parseToJsonElement(body).jsonObject["items"] as? JsonArray ?: return emptyList()
  return items.mapNotNull { item ->
    val info = item.jsonObject["volumeInfo"]?.jsonObject ?: return@mapNotNull null
    val text = info.string("description")?.let(::cleanDescription) ?: return@mapNotNull null
    DescriptionSuggestion(text, GOOGLE_BOOKS, info.string("title").orEmpty())
  }.filter { it.text.length >= MIN_DESCRIPTION_LENGTH }
}

internal fun parseOpenLibrarySearch(body: String): List<Pair<String, String>> {
  val docs = json.parseToJsonElement(body).jsonObject["docs"] as? JsonArray ?: return emptyList()
  return docs.mapNotNull { doc ->
    val key = doc.jsonObject.string("key")?.takeIf { it.startsWith("/works/") } ?: return@mapNotNull null
    key to doc.jsonObject.string("title").orEmpty()
  }
}

internal fun parseOpenLibraryWork(body: String): String? {
  val description = json.parseToJsonElement(body).jsonObject["description"] ?: return null
  val raw = when (description) {
    is JsonPrimitive -> description.contentOrNull
    is JsonObject -> description.string("value")
    else -> null
  } ?: return null
  return cleanDescription(raw).takeIf { it.length >= MIN_DESCRIPTION_LENGTH }
}

private val bracketedNoise = Regex("""\s*[(\[][^)\]]*(unabridged|abridged|audiobook|audio book|retail|mp3|m4b)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

internal fun cleanBookTitle(title: String): String = title
  .replace(bracketedNoise, "")
  .replace('_', ' ')
  .replace(Regex("""\s+"""), " ")
  .trim()

internal fun cleanDescription(raw: String): String = raw
  .replace(Regex("""(?i)<br\s*/?>|</p>\s*<p[^>]*>"""), "\n")
  .replace(Regex("""<[^>]+>"""), "")
  .replace("&nbsp;", " ")
  .replace("&quot;", "\"")
  .replace("&#39;", "'")
  .replace("&apos;", "'")
  .replace("&lt;", "<")
  .replace("&gt;", ">")
  .replace("&amp;", "&")
  .substringBefore("\n----------")
  .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
  .replace(Regex("""[ \t]+"""), " ")
  .replace(Regex("""\n[ \t]+"""), "\n")
  .replace(Regex("""\n{3,}"""), "\n\n")
  .trim()

internal fun distinctSuggestions(suggestions: List<DescriptionSuggestion>): List<DescriptionSuggestion> =
  suggestions.distinctBy { it.text.lowercase().filter(Char::isLetterOrDigit).take(120) }.take(6)

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
