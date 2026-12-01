package voice.core.data

import kotlinx.serialization.Serializable

@Serializable
public data class ReaderProfile(
  val name: String = DEFAULT_NAME,
  val imageUri: String? = null,
  val selectedBadgeId: String? = null,
  val celebratedBadgeIds: Set<String> = emptySet(),
) {
  public companion object {
    public const val DEFAULT_NAME: String = "Reader"
  }
}
