package voice.features.cover.api

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

internal class ImageSearchPagingSource(
  private val api: CoverApi,
  private val query: String,
) : PagingSource<ImageSearchParams, SearchResponse.ImageResult>() {

  override fun getRefreshKey(state: PagingState<ImageSearchParams, SearchResponse.ImageResult>): ImageSearchParams? = null

  private suspend fun freshSearchParams(): ImageSearchParams? {
    val auth = api.token(query) ?: return null
    return ImageSearchParams("/i.js", auth)
  }

  override suspend fun load(params: LoadParams<ImageSearchParams>): LoadResult<ImageSearchParams, SearchResponse.ImageResult> {
    if (query.isBlank()) {
      return LoadResult.Page(
        prevKey = null,
        nextKey = null,
        data = emptyList(),
      )
    }
    return try {
      val page = searchImages(params.key)
      if (params.key == null && page?.data.isNullOrEmpty()) {
        LoadResult.Page(data = api.bookCovers(query), prevKey = null, nextKey = null)
      } else {
        page ?: LoadResult.Error(IOException("No params"))
      }
    } catch (e: Exception) {
      if (e.isExpected()) LoadResult.Error(e) else throw e
    }
  }

  /** Null when the image search is unavailable; it sometimes refuses automated requests. */
  private suspend fun searchImages(key: ImageSearchParams?): LoadResult.Page<ImageSearchParams, SearchResponse.ImageResult>? = try {
    (key ?: freshSearchParams())?.let { searchParams ->
      val response = api.search(
        query = query,
        auth = searchParams.auth,
        url = searchParams.url,
      )
      LoadResult.Page(
        prevKey = null,
        nextKey = response.next?.let { ImageSearchParams(url = it, auth = searchParams.auth) },
        data = response.results,
      )
    }
  } catch (e: Exception) {
    if (e.isExpected()) null else throw e
  }

  private fun Exception.isExpected() = this is HttpException || this is IOException || this is SerializationException
}
