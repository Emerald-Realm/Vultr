package voice.core.scanner.mp4

import androidx.media3.common.util.ParsableByteArray
import androidx.media3.container.Mp4Box
import androidx.media3.extractor.ExtractorInput
import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger
import voice.core.scanner.mp4.visitor.AtomVisitor
import voice.core.scanner.mp4.visitor.ChapVisitor
import voice.core.scanner.mp4.visitor.ChplVisitor
import voice.core.scanner.mp4.visitor.Co64Visitor
import voice.core.scanner.mp4.visitor.MdhdVisitor
import voice.core.scanner.mp4.visitor.StcoVisitor
import voice.core.scanner.mp4.visitor.StscVisitor
import voice.core.scanner.mp4.visitor.StszVisitor
import voice.core.scanner.mp4.visitor.SttsVisitor
import voice.core.scanner.mp4.visitor.TkhdVisitor

private val TRAK_PATH = listOf("moov", "trak")

@Inject
internal class Mp4BoxParser {

  private val visitors: List<AtomVisitor> = listOf(
    TkhdVisitor(),
    StscVisitor(),
    MdhdVisitor(),
    SttsVisitor(),
    StcoVisitor(),
    Co64Visitor(),
    StszVisitor(),
    ChplVisitor(),
    ChapVisitor(),
  )
  private val visitorByPath = visitors.associateBy { it.path }

  operator fun invoke(input: ExtractorInput): Mp4ChpaterExtractorOutput {
    val scratch = ParsableByteArray(Mp4Box.LONG_HEADER_SIZE)
    val parseOutput = Mp4ChpaterExtractorOutput()
    parseBoxes(
      input = input,
      path = emptyList(),
      parentEnd = Long.MAX_VALUE,
      scratch = scratch,
      parseOutput = parseOutput,
    )
    return parseOutput
  }

  private fun parseBoxes(
    input: ExtractorInput,
    path: List<String>,
    parentEnd: Long,
    scratch: ParsableByteArray,
    parseOutput: Mp4ChpaterExtractorOutput,
  ) {
    while (input.position < parentEnd) {
      scratch.reset(Mp4Box.HEADER_SIZE)
      if (!input.readFully(scratch.data, 0, Mp4Box.HEADER_SIZE, true)) {
        return
      }

      var atomSize = scratch.readUnsignedInt()
      val atomType = scratch.readString(4)
      var headerSize = Mp4Box.HEADER_SIZE

      if (atomSize == 1L) {
        input.readFully(
          scratch.data,
          Mp4Box.HEADER_SIZE,
          Mp4Box.LONG_HEADER_SIZE - Mp4Box.HEADER_SIZE,
        )
        scratch.setPosition(Mp4Box.HEADER_SIZE)
        atomSize = scratch.readUnsignedLongToLong()
        headerSize = Mp4Box.LONG_HEADER_SIZE
      }

      if (atomSize == 0L) {
        val end = if (parentEnd != Long.MAX_VALUE) parentEnd else input.length
        if (end < 0) return
        atomSize = end - input.position + headerSize
      }
      require(atomSize >= headerSize) { "Invalid or oversized MP4 atom" }
      val payloadSize = atomSize - headerSize
      val payloadEnd = input.position + payloadSize
      val currentPath = path + atomType

      val visitor = visitorByPath[currentPath]

      when {
        visitor != null && payloadSize <= visitor.maxPayloadBytes -> {
          scratch.reset(payloadSize.toInt())
          if (!input.readFully(scratch.data, 0, payloadSize.toInt(), true)) {
            return
          }
          visitor.visit(scratch, parseOutput)
        }

        visitor == null && visitors.any { it.path.startsWith(currentPath) } -> {
          if (currentPath == TRAK_PATH) {
            parseOutput.tracks += Mp4Track()
          }
          parseBoxes(
            input = input,
            path = currentPath,
            parentEnd = payloadEnd,
            scratch = scratch,
            parseOutput = parseOutput,
          )
        }

        else -> {
          if (visitor != null) {
            Logger.v("Skipping ${visitor.path.last()} with $payloadSize bytes")
          }
          if (!input.skipPayload(payloadSize)) {
            return
          }
        }
      }

      if (input.position < payloadEnd) {
        if (!input.skipPayload(payloadEnd - input.position)) {
          return
        }
      }
    }
  }

  private fun List<String>.startsWith(other: List<String>): Boolean = take(other.size) == other
}

private fun ExtractorInput.skipPayload(bytes: Long): Boolean {
  var remaining = bytes
  while (remaining > 0L) {
    val step = remaining.coerceAtMost(1_048_576L).toInt()
    if (!skipFully(step, true)) return false
    remaining -= step
  }
  return true
}
