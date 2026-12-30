package voice.features.cover.api

import androidx.paging.PagingSource
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

internal class CoverApiTest {

  private val image = SearchResponse.ImageResult(width = 10, height = 10, image = "image", thumbnail = "thumbnail")

  private class FakeApi(
    private val page: String,
    private val images: () -> SearchResponse,
    private val covers: List<Long?> = emptyList(),
  ) : InternalCoverApi {
    override suspend fun auth(search: String) = page

    override suspend fun search(
      url: String,
      query: String,
      auth: String,
    ) = images()

    var catalogQuery: String? = null

    override suspend fun bookCovers(query: String): BookCoverResponse {
      catalogQuery = query
      return BookCoverResponse(covers.map { BookCoverResponse.Doc(it) })
    }
  }

  private suspend fun load(api: InternalCoverApi) = ImageSearchPagingSource(CoverApi(api), "unicorns")
    .load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))
    .shouldBeInstanceOf<PagingSource.LoadResult.Page<ImageSearchParams, SearchResponse.ImageResult>>()

  @Test
  fun `reads the token in both page formats`() = runTest {
    listOf("a,vqd=\"4-123\",b", "a&vqd=4-123&b", "vqd='4-123'").forEach { page ->
      CoverApi(FakeApi(page, { SearchResponse(results = emptyList()) })).token("unicorns") shouldBe "4-123"
    }
  }

  @Test
  fun `shows images from the image search`() = runTest {
    val page = load(FakeApi("vqd=\"4-1\"", { SearchResponse(next = "next", results = listOf(image)) }))
    page.data.shouldContainExactly(image)
    page.nextKey shouldBe ImageSearchParams(url = "next", auth = "4-1")
  }

  @Test
  fun `falls back to book covers when the image search refuses or changes`() = runTest {
    val refused = FakeApi("vqd=\"4-1\"", { throw IOException("refused") }, listOf(7, null, 7, 8))
    val changed = FakeApi("no token", { error("not reached") }, listOf(7, 8))
    listOf(refused, changed).forEach { api ->
      load(api).data.map { it.image }.shouldContainExactly(
        "https://covers.openlibrary.org/b/id/7-L.jpg",
        "https://covers.openlibrary.org/b/id/8-L.jpg",
      )
    }
  }

  @Test
  fun `leaves the image search words out of the catalog query`() = runTest {
    val api = FakeApi("no token", { error("not reached") }, listOf(7))
    CoverApi(api).bookCovers("Coverdale Road by Sample Writer audiobook cover").size shouldBe 1
    api.catalogQuery shouldBe "Coverdale Road Sample Writer"
  }
}
