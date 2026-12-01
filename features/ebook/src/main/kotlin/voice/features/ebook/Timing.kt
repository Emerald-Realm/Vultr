package voice.features.ebook

import android.os.SystemClock
import android.util.Log

/**
 * One log line per step of the audiobook flow, read with `adb logcat -s RavenTiming`. A step's
 * duration is the difference between two lines. The text never includes book titles or text.
 */
internal object Timing {
  fun mark(event: String) {
    Log.i("RavenTiming", "$event t=${SystemClock.elapsedRealtime()}")
  }

  inline fun <T> measure(
    event: String,
    block: () -> T,
  ): T {
    val start = SystemClock.elapsedRealtime()
    return block().also { Log.i("RavenTiming", "$event took=${SystemClock.elapsedRealtime() - start}ms") }
  }
}
