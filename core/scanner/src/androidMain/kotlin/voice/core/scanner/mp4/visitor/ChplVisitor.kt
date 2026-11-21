package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.data.MarkData
import voice.core.logging.api.Logger
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput

// Nero chapter list. The format has no public spec; this follows FFmpeg's mov_read_chpl,
// which reads a one-byte count and 64-bit start times for every version.
@Inject
internal class ChplVisitor : AtomVisitor {

  override val path: List<String> = listOf("moov", "udta", "chpl")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    buffer.setPosition(0)
    val version = buffer.readUnsignedByte()
    buffer.skipBytes(3)
    if (version != 0) {
      buffer.skipBytes(4)
    }
    val chapterCount = buffer.readUnsignedByte()
    val chapters = mutableListOf<MarkData>()
    repeat(chapterCount) {
      if (buffer.bytesLeft() < 9) {
        Logger.w("Truncated chpl atom after ${chapters.size} of $chapterCount chapters")
        parseOutput.chplChapters = chapters
        return
      }
      val timestamp = buffer.readLong()
      val titleLength = buffer.readUnsignedByte().coerceAtMost(buffer.bytesLeft())
      val title = buffer.readString(titleLength)
      // 100 ns units
      chapters += MarkData(startMs = timestamp / 10_000, name = title)
    }
    parseOutput.chplChapters = chapters
  }
}
