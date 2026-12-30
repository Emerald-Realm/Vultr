package voice.core.data

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class InterfacePreferencesTest {

  @Test
  fun `vinyl becomes the disc`() {
    val saved = Json.decodeFromString<InterfacePreferences>("""{"schemaVersion":1,"artworkStyle":"VINYL"}""")
    assertEquals(ArtworkStyle.DISC, saved.migrated().artworkStyle)
  }

  @Test
  fun `styled covers that were off become the default card`() {
    val saved = Json.decodeFromString<InterfacePreferences>("""{"artworkEnabled":false,"artworkStyle":"BOOK_SPINE"}""")
    assertEquals(ArtworkStyle.DEFAULT, saved.migrated().artworkStyle)
  }

  @Test
  fun `a chosen style stays`() {
    assertEquals(ArtworkStyle.BOOK_SPINE, InterfacePreferences().migrated().artworkStyle)
  }
}
