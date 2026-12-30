package voice.features.cover.api

import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger

@Inject
class CoverApi(private val api: InternalCoverApi) {

  internal suspend fun token(query: String): String? {
    Logger.d("query token")
    val response = api.auth(query)
    return TOKEN.find(response)?.groupValues?.get(1)
  }

  internal suspend fun search(
    query: String,
    auth: String,
    url: String = "/i.js",
  ): SearchResponse {
    Logger.d("search $query, url=$url")
    return api.search(
      query = query,
      auth = auth,
      url = url,
    )
  }

  /** Book covers from Open Library, for when the image search has no answer. */
  internal suspend fun bookCovers(query: String): List<SearchResponse.ImageResult> = api.bookCovers(query.replace(SEARCH_WORDS, "").trim()).docs
    .mapNotNull { it.coverId }
    .distinct()
    .map { id ->
      SearchResponse.ImageResult(
        width = 2,
        height = 3,
        image = "https://covers.openlibrary.org/b/id/$id-L.jpg",
        thumbnail = "https://covers.openlibrary.org/b/id/$id-M.jpg",
      )
    }

  private companion object {
    // Words that help an image search but match few titles in a book catalog.
    val SEARCH_WORDS = "\\s+(by|audiobook|cover)(?=\\s|$)".toRegex(RegexOption.IGNORE_CASE)

    // The page writes the token as vqd="4-123" and, in older versions, as vqd=4-123&.
    val TOKEN = "vqd=[\"']?([\\d-]+)".toRegex()
  }
}
