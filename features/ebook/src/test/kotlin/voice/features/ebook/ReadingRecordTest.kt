package voice.features.ebook

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingRecordTest {
  private val minute = 60_000L

  @Test
  fun `reading counts until five minutes after the last touch`() {
    val timer = ReadingTimer().apply { start(0) }
    assertEquals(2 * minute, timer.take(2 * minute, listening = false))
    timer.touch(3 * minute)
    assertEquals(6 * minute, timer.take(20 * minute, listening = false))
    assertEquals(0, timer.take(30 * minute, listening = false))
  }

  @Test
  fun `time away does not count when the reader comes back`() {
    val timer = ReadingTimer().apply { start(0) }
    assertEquals(5 * minute, timer.take(5 * minute, listening = false))
    timer.touch(60 * minute)
    assertEquals(minute, timer.take(61 * minute, listening = false))
  }

  @Test
  fun `time with audio is left to the player`() {
    val timer = ReadingTimer().apply { start(0) }
    assertEquals(0, timer.take(minute, listening = true))
    assertEquals(minute, timer.take(2 * minute, listening = false))
  }

  private fun place(
    at: Long,
    action: ReadingAction,
    chapter: Int,
    fraction: Float = 0f,
  ) = ReadingPlace(at, action, chapter, fraction)

  @Test
  fun `history is newest first and keeps the place before a jump`() {
    val places = emptyList<ReadingPlace>()
      .with(place(1, ReadingAction.Opened, 2, 0.4f))
      .with(place(2, ReadingAction.Jumped, 2, 0.6f))
      .with(place(3, ReadingAction.Stopped, 9, 0.1f))
    assertEquals(listOf(9, 2, 2), places.map { it.chapter })
    assertEquals(ReadingAction.Jumped, places[1].action)
  }

  @Test
  fun `opening and closing at one place gives one entry`() {
    val places = emptyList<ReadingPlace>()
      .with(place(1, ReadingAction.Opened, 2, 0.4f))
      .with(place(2, ReadingAction.Stopped, 2, 0.4f))
      .with(place(3, ReadingAction.Opened, 2, 0.4f))
    assertEquals(1, places.size)
    assertEquals(3L, places.single().at)
  }

  @Test
  fun `a reader that opens again at once adds nothing`() {
    val stopped = listOf(place(1, ReadingAction.Stopped, 2, 1f))
    assertEquals(stopped, stopped.with(place(2, ReadingAction.Opened, 2, 0f)))
  }

  @Test
  fun `a jump stays in the history when the book closes at the same place`() {
    val jump = place(1, ReadingAction.Jumped, 2, 0.4f)
    assertEquals(listOf(jump), listOf(jump).with(place(2, ReadingAction.Stopped, 2, 0.4f)))
  }
}
