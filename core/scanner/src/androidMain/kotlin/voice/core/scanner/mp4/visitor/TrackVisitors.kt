package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput
import voice.core.scanner.mp4.SampleSizes

// https://developer.apple.com/documentation/quicktime-file-format/track_header_atom
@Inject
internal class TkhdVisitor : AtomVisitor {
  override val path: List<String> = listOf("moov", "trak", "tkhd")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    val version = buffer.readUnsignedByte()
    buffer.skipBytes(3)
    buffer.skipBytes(if (version == 1) 16 else 8)
    parseOutput.currentTrack?.trackId = buffer.readUnsignedIntToInt()
  }
}

// 64-bit chunk offsets, used by files past 4 GiB and by some muxers for every file.
@Inject
internal class Co64Visitor : AtomVisitor {
  override val path: List<String> = listOf("moov", "trak", "mdia", "minf", "stbl", "co64")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    buffer.skipBytes(4)
    val count = buffer.readUnsignedIntToInt()
    require(count <= buffer.bytesLeft() / 8) { "Truncated co64 table" }
    parseOutput.currentTrack?.chunkOffsets = List(count) { buffer.readUnsignedLongToLong() }
  }
}

// https://developer.apple.com/documentation/quicktime-file-format/sample_size_atom
@Inject
internal class StszVisitor : AtomVisitor {
  override val path: List<String> = listOf("moov", "trak", "mdia", "minf", "stbl", "stsz")

  // Audio tracks can have millions of samples. Only the small chapter text track needs sizes.
  override val maxPayloadBytes: Long = 1024 * 1024

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    buffer.skipBytes(4)
    val uniformSize = buffer.readUnsignedInt()
    val count = buffer.readUnsignedIntToInt()
    val sizes = if (uniformSize == 0L) {
      require(count <= buffer.bytesLeft() / 4) { "Truncated stsz table" }
      LongArray(count) { buffer.readUnsignedInt() }
    } else {
      LongArray(0)
    }
    Logger.v("stsz: uniform=$uniformSize count=$count")
    parseOutput.currentTrack?.sampleSizes = SampleSizes(uniformSize, sizes, count)
  }
}
