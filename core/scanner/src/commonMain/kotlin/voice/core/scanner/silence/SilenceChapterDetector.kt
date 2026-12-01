package voice.core.scanner.silence

import kotlin.jvm.JvmName
import kotlin.math.roundToInt

/**
 * Finds chapter boundaries from a loudness envelope. Produced audiobooks leave a long pause
 * between chapters, and those pauses are close to each other in length. Pauses inside a chapter
 * are shorter and far more frequent. The detector therefore looks for the group of the longest,
 * similar pauses, instead of a fixed threshold.
 */
public object SilenceChapterDetector {

  public const val ALGORITHM: String = "silence"
  public const val VERSION: Int = 1

  public data class Pause(
    val startMs: Long,
    val endMs: Long,
  ) {
    val lengthMs: Long get() = endMs - startMs
  }

  public sealed interface Result {
    public data class Found(
      val boundariesMs: List<Long>,
      val pauseLengthsMs: List<Long>,
      val silenceThresholdDb: Float,
    ) : Result

    public data object NoStructure : Result
  }

  /**
   * @param loudnessDb loudness of each frame in dBFS (0 is full scale, -100 is digital silence)
   */
  public fun detect(
    loudnessDb: FloatArray,
    frameMs: Int,
  ): Result {
    if (loudnessDb.isEmpty()) return Result.NoStructure
    val durationMs = loudnessDb.size.toLong() * frameMs
    val threshold = silenceThreshold(loudnessDb)
    val pauses = pauses(loudnessDb, frameMs, threshold)
    val minSectionMs = minSectionMs(durationMs)

    val candidates = pauses
      .filter { it.lengthMs >= MIN_CANDIDATE_PAUSE_MS }
      .filter { it.endMs >= minSectionMs / 2 && it.startMs <= durationMs - minSectionMs / 2 }
    if (candidates.isEmpty()) return Result.NoStructure

    val longPauseFloor = maxOf(MIN_CHAPTER_PAUSE_MS, percentile(pauses.map { it.lengthMs }, 0.97))
    val longPauses = candidates.filter { it.lengthMs >= longPauseFloor }
    val consistent = consistentGroup(longPauses, durationMs)

    val accepted = mutableListOf<Pause>()
    consistent
      .sortedByDescending { it.lengthMs }
      .forEach { pause ->
        val boundary = boundaryOf(pause)
        val farFromEdges = boundary >= minSectionMs / 2 && boundary <= durationMs - minSectionMs / 2
        val farFromOthers = accepted.all { kotlin.math.abs(boundaryOf(it) - boundary) >= minSectionMs }
        if (farFromEdges && farFromOthers) accepted += pause
      }
    if (accepted.isEmpty()) return Result.NoStructure

    val sorted = accepted.sortedBy { it.startMs }
    return Result.Found(
      boundariesMs = sorted.map(::boundaryOf),
      pauseLengthsMs = sorted.map { it.lengthMs },
      silenceThresholdDb = threshold,
    )
  }

  internal fun silenceThreshold(loudnessDb: FloatArray): Float {
    val floor = percentile(loudnessDb.map { it.toDouble() }, 0.05).toFloat()
    return (floor + NOISE_MARGIN_DB).coerceIn(MIN_THRESHOLD_DB, MAX_THRESHOLD_DB)
  }

  internal fun pauses(
    loudnessDb: FloatArray,
    frameMs: Int,
    thresholdDb: Float,
  ): List<Pause> {
    val result = mutableListOf<Pause>()
    var start = -1
    var soundFrames = 0
    val bridgeFrames = (MAX_BRIDGED_SOUND_MS / frameMs).coerceAtLeast(1)
    for (index in loudnessDb.indices) {
      val silent = loudnessDb[index] <= thresholdDb
      if (silent) {
        if (start < 0) start = index
        soundFrames = 0
      } else if (start >= 0) {
        soundFrames++
        if (soundFrames > bridgeFrames) {
          result += Pause(start.toLong() * frameMs, (index - soundFrames + 1).toLong() * frameMs)
          start = -1
          soundFrames = 0
        }
      }
    }
    if (start >= 0) {
      result += Pause(start.toLong() * frameMs, (loudnessDb.size - soundFrames).toLong() * frameMs)
    }
    return result.filter { it.lengthMs >= MIN_PAUSE_MS }
  }

  /**
   * Splits the long pauses at the largest jump in length. The upper group is the chapter pauses
   * when it is clearly longer than the rest and gives plausible chapter lengths.
   */
  private fun consistentGroup(
    pauses: List<Pause>,
    durationMs: Long,
  ): List<Pause> {
    if (pauses.size < 3) return pauses
    val sorted = pauses.sortedByDescending { it.lengthMs }
    var bestSplit = -1
    var bestRatio = GROUP_SPLIT_RATIO
    for (index in 1 until sorted.size) {
      val groupSize = index
      val averageChapterMs = durationMs / (groupSize + 1)
      if (groupSize < 2 || averageChapterMs < MIN_AVERAGE_CHAPTER_MS || averageChapterMs > MAX_AVERAGE_CHAPTER_MS) continue
      val ratio = sorted[index - 1].lengthMs.toDouble() / sorted[index].lengthMs
      if (ratio >= bestRatio) {
        bestRatio = ratio
        bestSplit = index
      }
    }
    return if (bestSplit > 0) sorted.take(bestSplit) else sorted
  }

  // Start just before speech returns, so the listener does not hear the whole pause again.
  private fun boundaryOf(pause: Pause): Long = maxOf(pause.startMs, pause.endMs - LEAD_IN_MS)

  private fun minSectionMs(durationMs: Long): Long = (durationMs / 20).coerceIn(30_000L, 180_000L)

  private fun percentile(
    values: List<Number>,
    fraction: Double,
  ): Long = percentile(values.map { it.toDouble() }, fraction).roundToInt().toLong()

  @JvmName("percentileDouble")
  private fun percentile(
    values: List<Double>,
    fraction: Double,
  ): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.sorted()
    val index = ((sorted.size - 1) * fraction).roundToInt().coerceIn(0, sorted.lastIndex)
    return sorted[index]
  }

  private const val NOISE_MARGIN_DB = 10f
  private const val MIN_THRESHOLD_DB = -70f
  private const val MAX_THRESHOLD_DB = -35f
  private const val MAX_BRIDGED_SOUND_MS = 100
  private const val MIN_PAUSE_MS = 300L
  private const val MIN_CANDIDATE_PAUSE_MS = 1_000L
  private const val MIN_CHAPTER_PAUSE_MS = 1_800L
  private const val GROUP_SPLIT_RATIO = 1.4
  private const val MIN_AVERAGE_CHAPTER_MS = 3 * 60_000L
  private const val MAX_AVERAGE_CHAPTER_MS = 3 * 60 * 60_000L
  private const val LEAD_IN_MS = 300L
}
