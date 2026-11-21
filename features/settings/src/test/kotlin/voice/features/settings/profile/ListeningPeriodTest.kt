package voice.features.settings.profile

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ListeningPeriodTest {
    @Test fun `week is Monday through today and does not include future or old data`() {
        val data =
            mapOf(
                "2026-10-25" to 999_000L,
                "2026-10-26" to 3_600_000L,
                "2026-10-30" to 2_100_000L,
                "2026-10-31" to 500_000L,
                "invalid" to 20L,
            )
        val summary = periodSummary(data, ListeningPeriod.WEEK, LocalDate.of(2026, 10, 30))
        assertEquals(1L, summary.hours)
        assertEquals(35L, summary.minutes)
        assertEquals(7, summary.values.size)
    }

    @Test fun `month and year include only recorded dates within period`() {
        val data = mapOf("2025-12-31" to 100L, "2026-09-30" to 3_600_000L, "2026-10-01" to 3_600_000L)
        val date = LocalDate.of(2026, 10, 30)
        assertEquals(1L, periodSummary(data, ListeningPeriod.MONTH, date).hours)
        assertEquals(2L, periodSummary(data, ListeningPeriod.YEAR, date).hours)
        assertEquals(0L, periodSummary(emptyMap(), ListeningPeriod.TODAY, date).minutes)
    }
}
