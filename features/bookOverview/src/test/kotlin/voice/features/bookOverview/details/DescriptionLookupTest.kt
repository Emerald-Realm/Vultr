package voice.features.bookOverview.details

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DescriptionLookupTest {

  private val longText = "A sweeping story of loss, memory and the long road home across a broken country."

  @Test fun `google books results keep titled descriptions and skip ones without text`() {
    val body = """
      {"items":[
        {"volumeInfo":{"title":"The Road Home","description":"$longText"}},
        {"volumeInfo":{"title":"No Blurb"}},
        {"volumeInfo":{"title":"Too Short","description":"Short."}}
      ]}
    """
    assertEquals(listOf(DescriptionSuggestion(longText, GOOGLE_BOOKS, "The Road Home")), parseGoogleBooks(body))
  }

  @Test fun `google books without items finds nothing`() {
    assertEquals(emptyList<DescriptionSuggestion>(), parseGoogleBooks("""{"kind":"books#volumes","totalItems":0}"""))
  }

  @Test fun `open library search returns work keys only`() {
    val body = """{"docs":[{"key":"/works/OL1W","title":"Example"},{"key":"/books/OL2M","title":"Edition"}]}"""
    assertEquals(listOf("/works/OL1W" to "Example"), parseOpenLibrarySearch(body))
  }

  @Test fun `open library work description may be a string or a typed value`() {
    assertEquals(longText, parseOpenLibraryWork("""{"description":"$longText"}"""))
    assertEquals(longText, parseOpenLibraryWork("""{"description":{"type":"/type/text","value":"$longText"}}"""))
    assertNull(parseOpenLibraryWork("""{"title":"Example"}"""))
  }

  @Test fun `descriptions lose html, entities, markdown links and source footers`() {
    val raw = "<p>First &amp; best.</p><p>Second<br>line by [Frank](https://example.com).</p>\n----------\nContains: Example"
    assertEquals("First & best.\nSecond\nline by Frank.", cleanDescription(raw))
  }

  @Test fun `titles drop audiobook edition noise`() {
    assertEquals("A Sample Book", cleanBookTitle("A_Sample_Book (Unabridged)"))
    assertEquals("Example", cleanBookTitle("Example [Audiobook, MP3]"))
    assertEquals("Example (Part One)", cleanBookTitle("Example (Part One)"))
  }

  @Test fun `near-identical suggestions from different sources are shown once`() {
    val a = DescriptionSuggestion(longText, GOOGLE_BOOKS, "A")
    val b = DescriptionSuggestion(longText.uppercase() + "  ", OPEN_LIBRARY, "B")
    assertEquals(listOf(a), distinctSuggestions(listOf(a, b)))
  }
}
