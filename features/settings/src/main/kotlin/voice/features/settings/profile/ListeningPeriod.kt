package voice.features.settings.profile

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

internal enum class ListeningPeriod(
    val label: String,
) {
    TODAY("Today"),
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year"),
}

internal data class PeriodSummary(
    val title: String,
    val totalMs: Long,
    val values: List<Pair<String, Long>>,
) {
    val hours: Long get() = totalMs / 3_600_000L
    val minutes: Long get() = totalMs / 60_000L % 60L
}

internal fun periodSummary(
    daily: Map<String, Long>,
    period: ListeningPeriod,
    today: LocalDate,
): PeriodSummary {
    val start =
        when (period) {
            ListeningPeriod.TODAY -> today
            ListeningPeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            ListeningPeriod.MONTH -> today.withDayOfMonth(1)
            ListeningPeriod.YEAR -> today.withDayOfYear(1)
        }
    val eligible =
        daily.mapNotNull { (date, ms) ->
            val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return@mapNotNull null
            if (parsed < start || parsed > today) null else parsed to ms.coerceAtLeast(0L)
        }
    val values =
        if (period == ListeningPeriod.YEAR) {
            (1..12).map { month ->
                java.time.Month
                    .of(month)
                    .name
                    .take(3)
                    .lowercase()
                    .replaceFirstChar { it.titlecase() } to
                    eligible.filter { it.first.monthValue == month }.sumOf { it.second }
            }
        } else {
            val end = if (period == ListeningPeriod.WEEK) start.plusDays(6) else today
            generateSequence(start) { it.plusDays(1).takeIf { next -> next <= end } }
                .map { day ->
                    (if (period == ListeningPeriod.WEEK) day.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.titlecase() } else if (period == ListeningPeriod.TODAY) "Today" else day.dayOfMonth.toString()) to
                        eligible.filter { it.first == day }.sumOf { it.second }
                }.toList()
        }
    return PeriodSummary(
        when (period) {
            ListeningPeriod.TODAY -> "Listening today"
            ListeningPeriod.WEEK -> "Listening this week"
            ListeningPeriod.MONTH -> "Listening this month"
            ListeningPeriod.YEAR -> "Listening this year"
        },
        eligible.sumOf { it.second },
        values,
    )
}
