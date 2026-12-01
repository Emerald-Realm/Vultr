package voice.core.common

/**
 * Formats a playback position as `m:ss` or `h:mm:ss`. When [durationMs] is longer than
 * [timeMs], the leading field is zero-padded so positions line up with the duration.
 */
fun formatTime(
    timeMs: Long,
    durationMs: Long = 0,
): String {
    val totalSeconds = timeMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds / 60) % 60
    val seconds = totalSeconds % 60
    val larger = maxOf(timeMs, durationMs) / 1000
    val hourDigits = (larger / 3600).digits()
    return if (hourDigits > 0) {
        "${hours.padded(hourDigits)}:${minutes.padded(2)}:${seconds.padded(2)}"
    } else {
        val minuteDigits = ((larger / 60) % 60).digits()
        "${minutes.padded(maxOf(minuteDigits, 1))}:${seconds.padded(2)}"
    }
}

private fun Long.digits(): Int = if (this == 0L) 0 else toString().length

private fun Long.padded(width: Int): String = toString().padStart(width, '0')
