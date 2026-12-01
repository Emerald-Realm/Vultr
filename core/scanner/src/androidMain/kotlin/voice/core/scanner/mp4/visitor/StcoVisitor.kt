package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput

// https://developer.apple.com/documentation/quicktime-file-format/chunk_offset_atom
@Inject
internal class StcoVisitor : AtomVisitor {

  override val path: List<String> = listOf("moov", "trak", "mdia", "minf", "stbl", "stco")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    buffer.skipBytes(4)
    val count = buffer.readUnsignedIntToInt()
    require(count <= buffer.bytesLeft() / 4) { "Truncated stco table" }
    parseOutput.currentTrack?.chunkOffsets = List(count) { buffer.readUnsignedInt() }
  }
}
