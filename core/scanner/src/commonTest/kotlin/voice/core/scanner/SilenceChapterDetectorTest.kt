package voice.core.scanner

import voice.core.scanner.silence.SilenceChapterDetector
import voice.core.scanner.silence.SilenceChapterDetector.Result
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SilenceChapterDetectorTest {

  private val frameMs = 50

  @Test
  fun `consistent long pauses become chapter boundaries`() {
    val chapterStartsMin = listOf(8, 16, 24, 32)
    val envelope = narration(
      minutes = 40,
      chapterBreaksMs = chapterStartsMin.map { it * 60_000L },
      chapterPauseMs = 4_000,
    )

    val result = assertIs<Result.Found>(SilenceChapterDetector.detect(envelope, frameMs))

    assertEquals(4, result.boundariesMs.size)
    result.boundariesMs.zip(chapterStartsMin).forEach { (boundary, minute) ->
      val pauseEnd = minute * 60_000L + 4_000
      // A random short pause can touch the chapter pause and extend it slightly.
      assertTrue(boundary in pauseEnd - 1_000..pauseEnd + 1_500, "boundary $boundary near $pauseEnd")
    }
  }

  @Test
  fun `short pauses inside chapters are not boundaries`() {
    val envelope = narration(minutes = 30, chapterBreaksMs = emptyList(), chapterPauseMs = 0)

    assertEquals(Result.NoStructure, SilenceChapterDetector.detect(envelope, frameMs))
  }

  @Test
  fun `a few dramatic pauses shorter than the chapter pauses are ignored`() {
    val envelope = narration(
      minutes = 40,
      chapterBreaksMs = listOf(10, 20, 30).map { it * 60_000L },
      chapterPauseMs = 5_000,
      dramaticPausesMs = listOf(5, 14, 26).map { it * 60_000L + 30_000 },
      dramaticPauseMs = 2_200,
    )

    val result = assertIs<Result.Found>(SilenceChapterDetector.detect(envelope, frameMs))

    assertEquals(3, result.boundariesMs.size)
  }

  @Test
  fun `room tone is treated as silence`() {
    val envelope = narration(
      minutes = 20,
      chapterBreaksMs = listOf(10 * 60_000L),
      chapterPauseMs = 3_000,
      silenceDb = -52f,
    )

    val result = assertIs<Result.Found>(SilenceChapterDetector.detect(envelope, frameMs))

    assertEquals(1, result.boundariesMs.size)
  }

  @Test
  fun `empty input has no structure`() {
    assertEquals(Result.NoStructure, SilenceChapterDetector.detect(FloatArray(0), frameMs))
  }

  private fun narration(
    minutes: Int,
    chapterBreaksMs: List<Long>,
    chapterPauseMs: Long,
    dramaticPausesMs: List<Long> = emptyList(),
    dramaticPauseMs: Long = 0,
    silenceDb: Float = -90f,
  ): FloatArray {
    val random = Random(7)
    val frames = minutes * 60_000 / frameMs
    val envelope = FloatArray(frames) { -20f + random.nextFloat() * 8f }
    var positionMs = 0L
    while (positionMs < frames.toLong() * frameMs) {
      positionMs += random.nextLong(3_000, 12_000)
      silence(envelope, positionMs, random.nextLong(300, 1_400), silenceDb)
    }
    chapterBreaksMs.forEach { silence(envelope, it, chapterPauseMs, silenceDb) }
    dramaticPausesMs.forEach { silence(envelope, it, dramaticPauseMs, silenceDb) }
    return envelope
  }

  private fun silence(
    envelope: FloatArray,
    startMs: Long,
    lengthMs: Long,
    db: Float,
  ) {
    val start = (startMs / frameMs).toInt()
    val end = ((startMs + lengthMs) / frameMs).toInt().coerceAtMost(envelope.size)
    for (index in start until end) envelope[index] = db + Random.nextFloat()
  }
}
