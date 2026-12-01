package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput

// https://developer.apple.com/documentation/quicktime-file-format/media_header_atom
@Inject
internal class MdhdVisitor : AtomVisitor {

  override val path: List<String> = listOf("moov", "trak", "mdia", "mdhd")

  override fun visit(
    buffer: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    val version = buffer.readUnsignedByte()
    if (version != 0 && version != 1) {
      Logger.w("Unexpected version $version in mdhd atom, expected 0 or 1")
      return
    }
    val timeFieldSize = if (version == 0) 4 else 8
    buffer.skipBytes(3 + timeFieldSize * 2)
    parseOutput.currentTrack?.timeScale = buffer.readUnsignedInt()
  }
}
