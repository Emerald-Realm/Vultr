package voice.features.ebook.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class CaptionTextTest {

  private fun chunk(
    startMs: Long,
    endMs: Long,
    text: String = "",
    stepMs: Long = 300,
  ) = CaptionChunk(startMs, endMs, text.split(' ').filter { it.isNotEmpty() }.mapIndexed { i, word -> CaptionWord(startMs + i * stepMs, word) })

  @Test
  fun `without text, writing starts a little before the listener`() {
    assertEquals(CaptionPlan(56_000, 600_000, fresh = true, aheadMs = 0), CaptionText.plan(emptyList(), 60_000, 600_000))
    assertEquals(0L, CaptionText.plan(emptyList(), 1_000, 600_000)!!.startMs)
  }

  @Test
  fun `writing continues after the text that is ready`() {
    val chunks = listOf(chunk(10_000, 20_000), chunk(0, 10_000))
    assertEquals(CaptionPlan(20_000, 600_000, fresh = false, aheadMs = 15_000), CaptionText.plan(chunks, 5_000, 600_000))
  }

  @Test
  fun `writing stops where saved text begins`() {
    val chunks = listOf(chunk(0, 10_000), chunk(30_000, 40_000))
    assertEquals(30_000L, CaptionText.plan(chunks, 5_000, 600_000)!!.limitMs)
    assertEquals(CaptionPlan(16_000, 30_000, fresh = true, aheadMs = 0), CaptionText.plan(chunks, 20_000, 600_000))
    assertEquals(10_000L, CaptionText.plan(chunks, 12_000, 600_000)!!.startMs)
  }

  @Test
  fun `text shows only when enough of it is ahead of the voice`() {
    fun sync(was: Boolean, position: Long, vararg chunks: CaptionChunk) = CaptionText.inSync(was, chunks.toList(), position, 600_000, 5_000)
    assertEquals(false, sync(false, 10_000))
    // Text that ends just behind or just ahead of the voice would lag.
    assertEquals(false, sync(false, 10_000, chunk(0, 9_000)))
    assertEquals(false, sync(false, 10_000, chunk(0, 14_000)))
    assertEquals(true, sync(false, 10_000, chunk(0, 15_000)))
    // When it shows, it stays until there is no text for the place where the listener is.
    assertEquals(true, sync(true, 14_000, chunk(0, 15_000)))
    assertEquals(false, sync(true, 16_000, chunk(0, 15_000)))
    assertEquals(true, sync(false, 599_000, chunk(590_000, 600_000)))
  }

  @Test
  fun `a finished file needs nothing`() {
    assertNull(CaptionText.plan(listOf(chunk(0, 60_000)), 30_000, 60_000))
    assertNull(CaptionText.plan(listOf(chunk(0, 59_900)), 30_000, 60_000))
  }

  @Test
  fun `sentences become lines, also across two pieces of audio`() {
    val chunks = listOf(chunk(0, 1_500, "It was late. The old"), chunk(1_500, 4_000, "man slept! \"Who?\" he said."))
    assertEquals(listOf("It was late.", "The old man slept!", "\"Who?\"", "he said."), CaptionText.lines(chunks, 0, 10_000).map { it.text })
  }

  @Test
  fun `titles and initials do not end a line`() {
    val lines = CaptionText.lines(listOf(chunk(0, 5_000, "Mr. H. G. Wells met Dr. Moreau. So did I. Yes.")), 0, 10_000)
    assertEquals(listOf("Mr. H. G. Wells met Dr. Moreau.", "So did I.", "Yes."), lines.map { it.text })
  }

  @Test
  fun `a long sentence is divided at a comma, and no part is very short`() {
    val words = (1..14).joinToString(" ") { "word" } + " end, " + (1..16).joinToString(" ") { "more" }
    assertEquals(listOf(15, 16), CaptionText.lines(listOf(chunk(0, 60_000, words)), 0, 60_000).map { it.words.size })
    val endless = CaptionText.lines(listOf(chunk(0, 60_000, (1..75).joinToString(" ") { "more" })), 0, 60_000)
    assertTrue(endless.all { it.words.size in 5..28 })
    assertEquals(75, endless.sumOf { it.words.size })
  }

  @Test
  fun `only the words of the open chapter show, and a skipped part is marked`() {
    val chunks = listOf(chunk(0, 1_000, "one two three"), chunk(9_000, 10_000, "four five six"))
    val lines = CaptionText.lines(chunks, 300, 9_300)
    assertEquals(listOf("two three", "four five"), lines.map { it.text })
    assertEquals(listOf(false, true), lines.map { it.afterGap })
  }

  @Test
  fun `the active line is the last one that started`() {
    val lines = CaptionText.lines(listOf(chunk(1_000, 5_000, "One. Two. Three.")), 0, 10_000)
    assertEquals(listOf(-1, 0, 0, 1, 2), listOf(0L, 1_000L, 1_299L, 1_300L, 9_000L).map { CaptionText.activeLine(lines, it) })
  }

  @Test
  fun `saved text reads back the same, and a broken line is left out`() {
    val chunk = chunk(5_000, 9_000, "At 10:30, “yes”.")
    assertEquals(chunk, CaptionText.decode(CaptionText.encode(chunk)))
    assertEquals(chunk(0, 500), CaptionText.decode(CaptionText.encode(chunk(0, 500))))
    assertNull(CaptionText.decode("5000\t90"))
    assertNull(CaptionText.decode(""))
  }

  @Test
  fun `a change of sample rate keeps speech and removes what is too high`() {
    fun level(hertz: Int): Pair<Int, Double> {
      val output = Samples()
      val resampler = Resampler(44_100, 16_000)
      val input = FloatArray(44_100) { sin(2 * PI * hertz * it / 44_100).toFloat() }
      input.toList().chunked(1_152).forEach { resampler.add(it.toFloatArray(), output) }
      val middle = output.first(output.size).drop(2_000).take(10_000)
      return output.size to sqrt(middle.sumOf { (it * it).toDouble() } / middle.size)
    }
    val (count, speech) = level(1_000)
    assertTrue("$count", abs(count - 16_000) < 20)
    assertEquals(0.707, speech, 0.01)
    assertTrue(level(12_000).second < 0.01)
  }

  @Test
  fun `the cut goes to the pause`() {
    val rate = TinyAsrEngine.SAMPLE_RATE
    val samples = FloatArray(rate * 12) { if (it in rate * 8..rate * 8 + rate / 2) 0f else 0.3f }
    val cut = SpeechAudio.quietest(samples, rate * 6, samples.size) / rate.toDouble()
    assertEquals(8.25, cut, 0.15)
  }
}
