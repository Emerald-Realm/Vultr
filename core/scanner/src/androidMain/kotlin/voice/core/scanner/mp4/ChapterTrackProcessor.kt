package voice.core.scanner.mp4

import android.net.Uri
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import dev.zacsweers.metro.Inject
import voice.core.data.MarkData
import voice.core.logging.api.Logger

/**
 * Reads a QuickTime chapter text track. Each text sample is one chapter. A chunk can hold
 * many samples (FFmpeg writes all chapters into a single chunk), so offsets and start times
 * are resolved per sample.
 */
@Inject
internal class ChapterTrackProcessor {

  operator fun invoke(
    uri: Uri,
    dataSource: DataSource,
    output: Mp4ChpaterExtractorOutput,
  ): List<MarkData> {
    val trackId = output.chapterTrackId ?: return emptyList()
    val track = output.track(trackId)
    if (track == null) {
      Logger.w("Chapter track $trackId not found")
      return emptyList()
    }
    val chunkOffsets = track.chunkOffsets
    val timeScale = track.timeScale?.takeIf { it > 0 }
    val durations = track.durations
    val stscEntries = track.stscEntries
    val sampleSizes = track.sampleSizes
    if (chunkOffsets == null || timeScale == null || durations == null || stscEntries == null || sampleSizes == null) {
      Logger.w("Incomplete sample tables for chapter track $trackId")
      return emptyList()
    }

    val sampleOffsets = sampleOffsets(chunkOffsets, stscEntries, sampleSizes)
    val count = minOf(sampleOffsets.size, durations.size)
    var position = 0L
    return List(count) { index ->
      val title = readTitle(uri, dataSource, sampleOffsets[index], sampleSizes[index])
      MarkData(startMs = position * 1000 / timeScale, name = title).also {
        position += durations[index]
      }
    }.sorted()
  }

  private fun sampleOffsets(
    chunkOffsets: List<Long>,
    stscEntries: List<StscEntry>,
    sampleSizes: SampleSizes,
  ): List<Long> {
    val offsets = ArrayList<Long>(sampleSizes.count)
    chunkOffsets.forEachIndexed { chunkIndex, chunkOffset ->
      var offset = chunkOffset
      repeat(samplesPerChunk(chunkIndex, stscEntries)) {
        if (offsets.size >= sampleSizes.count) return offsets
        offsets += offset
        offset += sampleSizes[offsets.size - 1]
      }
    }
    return offsets
  }

  private fun readTitle(
    uri: Uri,
    dataSource: DataSource,
    offset: Long,
    sampleSize: Long,
  ): String {
    dataSource.close()
    dataSource.open(DataSpec.Builder().setUri(uri).setPosition(offset).build())
    val buffer = ParsableByteArray(2)
    readFully(dataSource, buffer.data, 2)
    val textLength = buffer.readUnsignedShort().coerceAtMost((sampleSize - 2).coerceAtLeast(0).toInt())
    if (textLength == 0) return ""
    buffer.reset(textLength)
    readFully(dataSource, buffer.data, textLength)
    val data = buffer.data
    return if (textLength >= 2 && data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte()) {
      String(data, 2, textLength - 2, Charsets.UTF_16BE)
    } else {
      String(data, 0, textLength, Charsets.UTF_8)
    }
  }

  private fun readFully(
    dataSource: DataSource,
    target: ByteArray,
    length: Int,
  ) {
    var read = 0
    while (read < length) {
      val result = dataSource.read(target, read, length - read)
      if (result < 0) break
      read += result
    }
  }

  private fun samplesPerChunk(
    chunkIndex: Int,
    stscEntries: List<StscEntry>,
  ): Int {
    val chunkNumber = chunkIndex + 1L
    return stscEntries.lastOrNull { it.firstChunk <= chunkNumber }?.samplesPerChunk ?: 1
  }
}
