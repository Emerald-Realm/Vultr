package voice.features.ebook.voices

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger
import voice.features.ebook.Timing

/**
 * Keeps the last voice model loaded for a short while after use. Loading Phonon takes up to half
 * a second, so several conversions in a row load it once. Only one idle engine is kept, so
 * memory stays bounded. An engine is lent to one caller at a time, because engines are not
 * thread safe.
 */
@SingleIn(AppScope::class)
@Inject
class EnginePool(private val factory: SynthesizerFactory) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val lock = Any()
  private var idle: Pair<String, Synthesizer>? = null
  private var closeTimer: Job? = null

  /** Lends an engine for [voice], loaded already when possible, and keeps it warm afterwards. */
  suspend fun <T> use(
    voice: SavedVoice,
    block: suspend (Synthesizer) -> T,
  ): T {
    // The warm-up itself also comes through here, so it must not wait for itself.
    synchronized(lock) { warmups[voice.modelId] }?.takeIf { it != kotlin.coroutines.coroutineContext[Job] }?.join()
    val engine = take(voice)?.also { Timing.mark("engine.warm ${voice.modelId}") }
      ?: Timing.measure("engine.load ${voice.modelId}") { factory.open(voice) }
    var healthy = false
    try {
      return block(engine).also { healthy = true }
    } catch (e: kotlinx.coroutines.CancellationException) {
      // A stopped chapter leaves the engine intact, so the next chapter needs no reload.
      healthy = true
      throw e
    } finally {
      if (healthy) giveBack(voice.modelId, engine) else engine.close()
    }
  }

  /** Loads the model for [voice] ahead of time, for example when the Make audiobook sheet opens. */
  fun warm(voice: SavedVoice) {
    if (!factory.isInstalled(voice) || voice.modelId == VoiceCatalog.SYSTEM) return
    // A second request while the first still loads would load the model twice.
    synchronized(lock) {
      if (idle?.first == voice.modelId || !warming.add(voice.modelId)) return
    }
    val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      try {
        use(voice) { }
      } catch (e: Exception) {
        Logger.w(e, "Could not load ${voice.key} ahead of time")
      } finally {
        synchronized(lock) {
          warming.remove(voice.modelId)
          warmups.remove(voice.modelId)
        }
      }
    }
    synchronized(lock) { warmups[voice.modelId] = job }
    job.start()
  }

  private val warming = mutableSetOf<String>()

  // A chapter that starts during a warm-up waits for it. Loading the model twice doubled memory.
  private val warmups = mutableMapOf<String, Job>()

  private fun take(voice: SavedVoice): Synthesizer? = synchronized(lock) {
    val (modelId, engine) = idle ?: return null
    if (modelId != voice.modelId || !engine.useVoice(voice.voiceId)) return null
    idle = null
    closeTimer?.cancel()
    engine
  }

  private fun giveBack(
    modelId: String,
    engine: Synthesizer,
  ) {
    val replaced = synchronized(lock) {
      val old = idle?.second
      idle = modelId to engine
      closeTimer?.cancel()
      closeTimer = scope.launch {
        delay(IDLE_MS)
        val expired = synchronized(lock) { idle?.second?.takeIf { it === engine }?.also { idle = null } }
        expired?.close()
      }
      old
    }
    replaced?.close()
  }

  private companion object {
    const val IDLE_MS = 90_000L
  }
}
