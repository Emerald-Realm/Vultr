package voice.features.settings.profile

import org.junit.Assert.*
import org.junit.Test

class ProfileChartTest {
    @Test fun `axis bounds contain every bar and four distinct labelled intervals`() {
        listOf(0.0, .5, 3.9, 4.0, 17.5, 59.0, 119.0, 351.0, 1550.0).forEach { maximum ->
            val upper = chartUpperBound(maximum)
            assertTrue(upper >= maximum)
            assertTrue(upper > 0)
            assertEquals(5, (0..4).map { formatChartTick(upper * it / 4) }.distinct().size)
        }
    }
    @Test fun `small multi-hour totals do not use a twenty hour axis`() {
        assertEquals(8.0, chartUpperBound(4.5), 0.0)
        assertEquals(12.0, chartUpperBound(9.5), 0.0)
    }
    @Test fun `duration never rounds up an uncompleted hour`() {
        assertEquals("59m", formatListeningDuration(3_599_999L))
        assertEquals("1h 0m", formatListeningDuration(3_600_000L))
        assertEquals("1h 35m", formatListeningDuration(5_700_000L))
    }
}
