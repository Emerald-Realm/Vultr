package voice.features.ebook.voices

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import voice.core.logging.api.Logger
import voice.features.ebook.Timing
import java.io.File
import java.nio.ByteBuffer

/**
 * One short sentence per phone voice, made once and kept, so its play button starts at once
 * the next time. Raven's own voices ship a recorded clip instead. Requests run one at a time;
 * the most recent tap goes first.
 */
@SingleIn(AppScope::class)
@Inject
class SampleCache(
  private val context: Context,
  private val engines: EnginePool,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  // Guarded by itself; also guards waiting and worker.
  private val queue = ArrayDeque<SavedVoice>()
  private val waiting = mutableMapOf<String, CompletableDeferred<Sample>>()
  private var worker: Job? = null

  class Sample(val sampleRate: Int, val samples: FloatArray)

  fun cached(voice: SavedVoice): Sample? = read(file(voice))

  /** Returns the saved sample, making it first, ahead of every background voice, if needed. */
  suspend fun get(voice: SavedVoice): Sample {
    cached(voice)?.let { return it }
    val result = synchronized(queue) {
      queue.removeAll { it.key == voice.key }
      queue.addFirst(voice)
      waiting.getOrPut(voice.key) { CompletableDeferred() }
    }
    startWorker()
    return result.await()
  }

  private fun startWorker() {
    synchronized(queue) {
      if (worker != null || queue.isEmpty()) return
      worker = scope.launch { work() }
    }
  }

  private suspend fun work() {
    try {
      while (true) {
        val voice = synchronized(queue) {
          queue.removeFirstOrNull() ?: run {
            worker = null
            null
          }
        } ?: break
        val outcome = runCatching {
          cached(voice) ?: engines.use(voice) { engine ->
            make(voice, engine).also { check(it.samples.isNotEmpty()) { "No audio for ${voice.name}." } }
          }
        }
        val waiter = synchronized(queue) { waiting.remove(voice.key) }
        outcome.onSuccess { waiter?.complete(it) }.onFailure { error ->
          if (error is kotlinx.coroutines.CancellationException) throw error
          Logger.w(error, "Making the sample for ${voice.key} failed")
          waiter?.completeExceptionally(error)
        }
      }
    } finally {
      synchronized(queue) { if (worker == coroutineContext[Job]) worker = null }
    }
  }

  private suspend fun make(
    voice: SavedVoice,
    synthesizer: Synthesizer,
  ): Sample {
    val start = android.os.SystemClock.elapsedRealtime()
    val sample = Sample(synthesizer.sampleRate, synthesizer.speak(SAMPLE_SENTENCE))
    Timing.mark("sample.made ${voice.key} took=${android.os.SystemClock.elapsedRealtime() - start}ms audio=${sample.samples.size * 1000L / sample.sampleRate}ms")
    write(file(voice), sample)
    return sample
  }

  private fun file(voice: SavedVoice) = File(context.filesDir, "voice-samples/${voice.modelId}/${voice.voiceId.hashCode().toUInt()}.pcm")

  // One bulk read or write, in the big-endian layout the earlier stream format used, so old files stay valid.
  private fun write(
    file: File,
    sample: Sample,
  ) {
    file.parentFile?.mkdirs()
    val temp = File(file.path + ".tmp")
    val buffer = ByteBuffer.allocate(8 + sample.samples.size * 4)
    buffer.putInt(sample.sampleRate).putInt(sample.samples.size)
    buffer.asFloatBuffer().put(sample.samples)
    temp.writeBytes(buffer.array())
    temp.renameTo(file)
  }

  private fun read(file: File): Sample? {
    if (!file.exists()) return null
    return runCatching {
      val buffer = ByteBuffer.wrap(file.readBytes())
      val rate = buffer.int
      val count = buffer.int
      check(count >= 0 && buffer.remaining() == count * 4) { "Damaged sample file" }
      Sample(rate, FloatArray(count).also { buffer.asFloatBuffer().get(it) })
    }.getOrElse {
      file.delete()
      null
    }
  }

  companion object {
    const val SAMPLE_SENTENCE = "The quick brown fox jumped over the garden wall, and the story began."
  }
}
