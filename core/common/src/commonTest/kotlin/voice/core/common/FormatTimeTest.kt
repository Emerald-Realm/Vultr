package voice.core.common

import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTimeTest {
    @Test
    fun minutesAndSeconds() = assertEquals("59:12", formatTime(ms(0, 59, 12)))

    @Test
    fun singleDigitMinutes() = assertEquals("5:07", formatTime(ms(0, 5, 7)))

    @Test
    fun manyHours() = assertEquals("123:59:12", formatTime(ms(123, 59, 12)))

    @Test
    fun paddedToDuration() = assertEquals("000:12:13", formatTime(ms(0, 12, 13), ms(999, 59, 12)))

    @Test
    fun zero() = assertEquals("0:00", formatTime(0))

    private fun ms(
        hours: Long,
        minutes: Long,
        seconds: Long,
    ): Long = ((hours * 60 + minutes) * 60 + seconds) * 1000
}
