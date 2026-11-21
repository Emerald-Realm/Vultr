package voice.core.scanner.mp4

import voice.core.data.MarkData

internal class Mp4ChpaterExtractorOutput {
  val tracks: MutableList<Mp4Track> = mutableListOf()
  var chplChapters: List<MarkData> = emptyList()

  val currentTrack: Mp4Track?
    get() = tracks.lastOrNull()

  fun track(trackId: Int): Mp4Track? = tracks.firstOrNull { it.trackId == trackId }

  val chapterTrackId: Int?
    get() = tracks.firstNotNullOfOrNull { it.chapterTrackIds.firstOrNull() }
}

internal class Mp4Track {
  var trackId: Int? = null
  var timeScale: Long? = null
  var chunkOffsets: List<Long>? = null
  var sampleSizes: SampleSizes? = null
  var durations: List<Long>? = null
  var stscEntries: List<StscEntry>? = null
  var chapterTrackIds: List<Int> = emptyList()
}

internal data class StscEntry(
  val firstChunk: Long,
  val samplesPerChunk: Int,
)

internal class SampleSizes(
  private val uniformSize: Long,
  private val sizes: LongArray,
  val count: Int,
) {
  operator fun get(index: Int): Long = if (uniformSize != 0L) uniformSize else sizes[index]
}
