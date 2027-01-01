package voice.features.ebook

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test

class ReaderHtmlTest {

  private val chapter = "<html><head><title>x</title></head><body><p>Some <em>text</em>.</p></body></html>"

  private fun page(
    layout: ReaderLayout,
    nextTitle: String?,
  ) = ReaderHtml.wrap(chapter, ReadingSettings(layout = layout), darkSystem = false, startFraction = 0.25f, nextTitle = nextTitle)

  @Test
  fun `each layout ends with a page for the next chapter`() {
    ReaderLayout.entries.forEach { layout ->
      val html = page(layout, "Salt & Light")
      html shouldContain "<span>Next chapter</span><b>Salt &amp; Light</b>"
      html shouldContain "height: 100vh"
    }
  }

  @Test
  fun `the last chapter has no page after it`() {
    ReaderLayout.entries.forEach { layout ->
      page(layout, nextTitle = null) shouldNotContain "Next chapter"
    }
  }

  @Test
  fun `a page opens at its place and then tells the app`() {
    page(ReaderLayout.Scroll, "Next") shouldContain "place.show(0.25); report(); Raven.onReady();"
  }

  @Test
  fun `the system theme follows the app`() {
    val settings = ReadingSettings(theme = ReaderTheme.System)
    ReaderHtml.background(settings, darkSystem = true) shouldBe "#00030a"
    ReaderHtml.background(settings, darkSystem = false) shouldBe ReaderTheme.Light.background
  }
}
