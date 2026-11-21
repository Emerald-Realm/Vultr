package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput
import voice.core.scanner.mp4.StscEntry

// https://developer.apple.com/documentation/quicktime-file-format/sample-to-chunk_atom/
@Inject
internal class StscVisitor : AtomVisitor {

  override val path: List<String> = listOf("moov", "trak", "mdia", "minf", "stbl", "stsc")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    buffer.skipBytes(4)
    val count = buffer.readUnsignedIntToInt()
    require(count <= buffer.bytesLeft() / 12) { "Truncated stsc table" }
    parseOutput.currentTrack?.stscEntries = List(count) {
      val firstChunk = buffer.readUnsignedInt()
      val samplesPerChunk = buffer.readUnsignedIntToInt()
      buffer.skipBytes(4)
      StscEntry(firstChunk = firstChunk, samplesPerChunk = samplesPerChunk)
    }
  }
}
