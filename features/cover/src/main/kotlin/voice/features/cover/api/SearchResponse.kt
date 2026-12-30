package voice.features.cover.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SearchResponse(
  val next: String? = null,
  val results: List<ImageResult>,
) {

  @Serializable
  data class ImageResult(
    val width: Int,
    val height: Int,
    val image: String,
    val thumbnail: String,
  )
}

@Serializable
data class BookCoverResponse(val docs: List<Doc> = emptyList()) {

  @Serializable
  data class Doc(@SerialName("cover_i") val coverId: Long? = null)
}
