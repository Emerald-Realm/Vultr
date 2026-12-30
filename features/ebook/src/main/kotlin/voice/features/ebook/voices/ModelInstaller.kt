package voice.features.ebook.voices

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import voice.core.logging.api.Logger
import voice.features.ebook.captions.CaptionModel
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
  data object NotInstalled : ModelState

  data class Downloading(val doneBytes: Long, val totalBytes: Long) : ModelState

  data object Verifying : ModelState

  data object Installed : ModelState

  /** A stopped download. Its finished bytes are kept so it can resume. */
  data class Paused(val doneBytes: Long, val totalBytes: Long) : ModelState

  data class Failed(val message: String, val doneBytes: Long) : ModelState
}

/**
 * Downloads, checks and removes model packages. Installing a model never depends on the five
 * saved-voice limit; only free storage limits it.
 */
@SingleIn(AppScope::class)
@Inject
class ModelInstaller(
  private val context: Context,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  // Hugging Face's CDN can pause for several seconds mid-file on a slow network.
  private val client = OkHttpClient.Builder()
    .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
    .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
    .build()
  private val jobs = mutableMapOf<String, Job>()
  /** The voices and the model for live captions. */
  private val packages: List<ModelPackage> = VoiceCatalog.models + CaptionModel
  private val _states = MutableStateFlow(packages.associate { it.id to initialState(it) })
  val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

  init {
    scope.launch { tidyUp() }
  }

  /**
   * Deletes models Raven no longer offers, such as the old Kokoro download. It also tops up
   * an installed model whose voice list grew: only the missing voice files download.
   */
  private fun tidyUp() {
    val offered = packages.map { it.id }.toSet()
    File(context.filesDir, "tts-models").listFiles()?.filter { it.isDirectory && it.name !in offered }?.forEach { it.deleteRecursively() }
    packages.forEach { model ->
      val dir = modelDir(model.id)
      if (File(dir, MARKER).exists() && model.files.any { !File(dir, it.path).exists() }) {
        File(dir, MARKER).delete()
        set(model.id, ModelState.Paused(downloadedBytes(model), model.downloadBytes))
        install(model)
      }
    }
  }

  fun modelDir(modelId: String): File = File(context.filesDir, "tts-models/$modelId")

  fun isInstalled(modelId: String): Boolean = modelId == VoiceCatalog.SYSTEM || File(modelDir(modelId), MARKER).exists()

  fun freeBytes(): Long = context.filesDir.usableSpace

  fun install(model: ModelPackage) {
    if (jobs[model.id]?.isActive == true) return
    jobs[model.id] = scope.launch {
      val dir = modelDir(model.id).apply { mkdirs() }
      val total = model.downloadBytes
      // Shown at once, because the first answer of the server can take a few seconds.
      set(model.id, ModelState.Downloading(downloadedBytes(model), total))
      try {
        require(freeBytes() > total - downloadedBytes(model) + model.installedSizeBytes / 4) {
          "Not enough free storage for ${model.name}."
        }
        for (file in model.files) {
          val target = File(dir, file.path)
          if (File(dir, file.path + DONE).exists() || target.exists() && target.length() == file.sizeBytes) continue
          download(model, file, File(dir, file.path + PART))
        }
        set(model.id, ModelState.Verifying)
        for (file in model.files) {
          val part = File(dir, file.path + PART)
          val target = File(dir, file.path)
          if (part.exists()) {
            verify(file, part)
            target.parentFile?.mkdirs()
            if (file.unpack) unpack(file, dir) else check(part.renameTo(target)) { "Could not store ${file.path}." }
          }
        }
        File(dir, MARKER).writeText("1")
        set(model.id, ModelState.Installed)
      } catch (e: kotlinx.coroutines.CancellationException) {
        set(model.id, ModelState.Paused(downloadedBytes(model), total))
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Installing ${model.id} failed")
        set(model.id, ModelState.Failed(friendlyError(e), downloadedBytes(model)))
      }
    }
  }

  fun cancel(modelId: String) {
    jobs.remove(modelId)?.cancel()
  }

  /** Removes the model files. Saved voices stay saved and work again after a reinstall. */
  fun remove(modelId: String) {
    cancel(modelId)
    modelDir(modelId).deleteRecursively()
    set(modelId, ModelState.NotInstalled)
  }

  private suspend fun download(
    model: ModelPackage,
    file: ModelFile,
    part: File,
  ) {
    part.parentFile?.mkdirs()
    // A file finished before an earlier attempt stopped needs no request; asking for the bytes
    // after its end makes the server answer 416.
    if (part.exists() && part.length() == file.sizeBytes) return
    if (part.exists() && part.length() > file.sizeBytes) part.delete()
    val already = if (part.exists()) part.length() else 0L
    val request = Request.Builder().url(file.url).apply {
      if (already > 0) header("Range", "bytes=$already-")
    }.build()
    client.newCall(request).execute().use { response ->
      if (response.code == 416) {
        // The saved part no longer matches the server's file, so it starts over.
        part.delete()
        return download(model, file, part)
      }
      check(response.isSuccessful) { "The server answered ${response.code} for ${file.path}." }
      // A server that ignores Range sends the whole file again.
      val resume = already > 0 && response.code == 206
      RandomAccessFile(part, "rw").use { output ->
        if (resume) output.seek(already) else output.setLength(0)
        val body = response.body
        body.byteStream().use { input ->
          val buffer = ByteArray(256 * 1024)
          var lastReport = 0L
          while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            val now = System.currentTimeMillis()
            if (now - lastReport > 250) {
              lastReport = now
              set(model.id, ModelState.Downloading(downloadedBytes(model), model.downloadBytes))
            }
          }
        }
      }
    }
    check(part.length() == file.sizeBytes) { "${file.path} is incomplete. Tap retry to continue." }
  }

  private fun verify(
    file: ModelFile,
    part: File,
  ) {
    check(part.length() == file.sizeBytes) { "${file.path} has the wrong size." }
    val expected = file.sha256 ?: return
    val digest = MessageDigest.getInstance("SHA-256")
    part.inputStream().buffered().use { input ->
      val buffer = ByteArray(1024 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
      }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (actual != expected) {
      part.delete()
      error("${file.path} failed its integrity check and was deleted. Try again.")
    }
  }

  /** The unpacked file gets its name last, so a half-written one is never used. */
  private fun unpack(
    file: ModelFile,
    dir: File,
  ) {
    val part = File(dir, file.path + PART)
    val unpacked = File(dir, file.path + UNPACKED)
    GZIPInputStream(part.inputStream().buffered()).use { input -> unpacked.outputStream().use { val _ = input.copyTo(it) } }
    check(unpacked.renameTo(File(dir, file.path))) { "Could not store ${file.path}." }
    File(dir, file.path + DONE).writeText("1")
    val _ = part.delete()
  }

  private fun downloadedBytes(model: ModelPackage): Long {
    val dir = modelDir(model.id)
    return model.files.sumOf { file ->
      val target = File(dir, file.path)
      when {
        File(dir, file.path + DONE).exists() -> file.sizeBytes
        target.exists() -> target.length()
        else -> File(dir, file.path + PART).takeIf { it.exists() }?.length() ?: 0L
      }
    }
  }

  private fun initialState(model: ModelPackage): ModelState {
    if (File(modelDir(model.id), MARKER).exists()) return ModelState.Installed
    val done = downloadedBytes(model)
    return if (done > 0) ModelState.Paused(done, model.downloadBytes) else ModelState.NotInstalled
  }

  private fun set(
    modelId: String,
    state: ModelState,
  ) {
    _states.update { it + (modelId to state) }
  }

  private companion object {
    const val MARKER = ".installed"
    const val PART = ".part"
    const val DONE = ".done"
    const val UNPACKED = ".unpacked"
  }

  /** Network errors in words a listener understands; what is already saved is kept. */
  private fun friendlyError(e: Exception): String = when (e) {
    is java.net.SocketTimeoutException -> "The connection was too slow and timed out. Your progress is saved. Tap Try again."
    is java.net.UnknownHostException, is java.net.ConnectException -> "No internet connection. Connect and tap Try again."
    is java.io.IOException -> "The download was interrupted. Your progress is saved. Tap Try again."
    else -> e.message ?: "The download failed. Tap Try again."
  }
}
