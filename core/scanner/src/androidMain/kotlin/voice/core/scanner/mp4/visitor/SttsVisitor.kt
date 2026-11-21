package voice.core.scanner.mp4.visitor

import androidx.media3.common.util.ParsableByteArray
import dev.zacsweers.metro.Inject
import voice.core.logging.api.Logger
import voice.core.scanner.mp4.Mp4ChpaterExtractorOutput

// https://developer.apple.com/documentation/quicktime-file-format/time-to-sample_atom
@Inject
internal class SttsVisitor : AtomVisitor {
    override val path: List<String> = listOf("moov", "trak", "mdia", "minf", "stbl", "stts")

    override fun visit(
        buffer: ParsableByteArray,
        parseOutput: Mp4ChpaterExtractorOutput,
    ) {
        val version = buffer.readUnsignedByte()
        if (version != 0) {
            Logger.w("Unexpected version $version in stts atom, expected 0")
        } else {
            buffer.skipBytes(3) // flags
            val numberOfEntriesInSttsTable = buffer.readUnsignedIntToInt()
            Logger.v("Number of entries in stts: $numberOfEntriesInSttsTable")
            require(numberOfEntriesInSttsTable <= buffer.bytesLeft() / 8) { "Truncated stts table" }
            val runs =
                List(numberOfEntriesInSttsTable) {
                    val count = buffer.readUnsignedIntToInt()
                    val delta = buffer.readUnsignedInt()
                    SampleDurationRun(count, delta)
                }
            parseOutput.currentTrack?.durations = SampleDurations(runs)
        }
    }
}

internal data class SampleDurationRun(
    val count: Int,
    val delta: Long,
)

// Audio tracks can contain millions of samples but usually only a handful of timing runs.
internal class SampleDurations(runs: List<SampleDurationRun>) : AbstractList<Long>() {
    private val runs = runs.filter { it.count > 0 }
    private val ends = IntArray(this.runs.size)
    override val size: Int

    init {
        var total = 0L
        this.runs.forEachIndexed { index, run ->
            total += run.count
            require(total <= Int.MAX_VALUE) { "Too many MP4 samples" }
            ends[index] = total.toInt()
        }
        size = total.toInt()
    }

    override fun get(index: Int): Long {
        require(index in 0 until size)
        val match = ends.binarySearch(index + 1)
        return runs[if (match >= 0) match else -match - 1].delta
    }
}
