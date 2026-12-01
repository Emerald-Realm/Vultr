package voice.features.ebook

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversionTimeTest {

  @Test
  fun `before any text is spoken the estimate uses the typical speed`() {
    val speed = AudiobookConverter.SpeedMeter(typicalCharactersPerSecond = 15.0)
    assertEquals(100L, speed.secondsFor(1_500))
  }

  @Test
  fun `once text is spoken the estimate uses the measured speed`() {
    val speed = AudiobookConverter.SpeedMeter(typicalCharactersPerSecond = 15.0)
    // 500 characters in 10 seconds is 50 a second.
    speed.record(characters = 500, millis = 10_000)
    assertEquals(170L, speed.secondsFor(8_500))
  }

  @Test
  fun `a short title does not drag the measured speed down`() {
    val speed = AudiobookConverter.SpeedMeter(typicalCharactersPerSecond = 15.0)
    speed.record(characters = 28, millis = 1_150)
    speed.record(characters = 500, millis = 4_000)
    assertEquals(true, speed.charactersPerSecond > 100)
  }

  @Test
  fun `time left reads in minutes and hours`() {
    assertEquals("Less than a minute left", timeLeftText(42))
    assertEquals("About 5 min left", timeLeftText(290))
    assertEquals("About 2 h left", timeLeftText(7_200))
    assertEquals("About 1 h 15 min left", timeLeftText(4_500))
  }
}
