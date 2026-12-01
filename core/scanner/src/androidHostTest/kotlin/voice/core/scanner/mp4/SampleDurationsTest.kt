package voice.core.scanner.mp4

import androidx.media3.common.util.ParsableByteArray
import org.junit.Assert.assertEquals
import org.junit.Test
import voice.core.scanner.mp4.visitor.SttsVisitor
import java.nio.ByteBuffer

class SampleDurationsTest {
    @Test fun `long audio timing table is represented without expanding millions of samples`() {
        val bytes =
            ByteBuffer
                .allocate(24)
                .putInt(0)
                .putInt(2)
                .putInt(30_000_000)
                .putInt(1024)
                .putInt(3)
                .putInt(2048)
                .array()
        val output = Mp4ChpaterExtractorOutput().apply { tracks += Mp4Track() }
        SttsVisitor().visit(ParsableByteArray(bytes), output)
        val durations = output.tracks.single().durations!!
        assertEquals(30_000_003, durations.size)
        assertEquals(1024L, durations[0])
        assertEquals(1024L, durations[29_999_999])
        assertEquals(2048L, durations.last())
    }

    @Test(timeout = 2000)
    fun `many short runs are indexed efficiently`() {
        val count = 100_000
        val bytes = ByteBuffer.allocate(8 + count * 8).putInt(0).putInt(count)
        repeat(count) { bytes.putInt(1).putInt(it + 1) }
        val output = Mp4ChpaterExtractorOutput().apply { tracks += Mp4Track() }
        SttsVisitor().visit(ParsableByteArray(bytes.array()), output)
        val durations = output.tracks.single().durations!!
        assertEquals(5_000_050_000L, durations.indices.sumOf { durations[it] })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `truncated timing table fails before allocation`() {
        val bytes =
            ByteBuffer
                .allocate(8)
                .putInt(0)
                .putInt(Int.MAX_VALUE)
                .array()
        SttsVisitor().visit(ParsableByteArray(bytes), Mp4ChpaterExtractorOutput().apply { tracks += Mp4Track() })
    }
}
