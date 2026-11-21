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
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import voice.core.logging.api.Logger
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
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
  private val client = OkHttpClient()
  private val jobs = mutableMapOf<String, Job>()
  private val _states = MutableStateFlow(VoiceCatalog.models.associate { it.id to initialState(it) })
  val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

  fun modelDir(modelId: String): File = File(context.filesDir, "tts-models/$modelId")

  fun isInstalled(modelId: String): Boolean = modelId == VoiceCatalog.SYSTEM || File(modelDir(modelId), MARKER).exists()

  fun freeBytes(): Long = context.filesDir.usableSpace

  fun install(model: TtsModel) {
    if (jobs[model.id]?.isActive == true) return
    jobs[model.id] = scope.launch {
      val dir = modelDir(model.id).apply { mkdirs() }
      val total = model.downloadBytes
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
            check(part.renameTo(target)) { "Could not store ${file.path}." }
          }
          if (file.unpack && !File(dir, file.path + DONE).exists()) {
            unpack(target, dir)
            target.delete()
            // Keep a zero-byte stand-in so a later install sees this file as done.
            File(dir, file.path + DONE).writeText("")
          }
        }
        File(dir, MARKER).writeText("1")
        set(model.id, ModelState.Installed)
      } catch (e: kotlinx.coroutines.CancellationException) {
        set(model.id, ModelState.Paused(downloadedBytes(model), total))
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Installing ${model.id} failed")
        set(model.id, ModelState.Failed(e.message ?: "Download failed.", downloadedBytes(model)))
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
    model: TtsModel,
    file: ModelFile,
    part: File,
  ) {
    part.parentFile?.mkdirs()
    val already = if (part.exists()) part.length() else 0L
    val request = Request.Builder().url(file.url).apply {
      if (already > 0) header("Range", "bytes=$already-")
    }.build()
    client.newCall(request).execute().use { response ->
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

  private fun unpack(
    archive: File,
    dir: File,
  ) {
    val root = dir.canonicalFile
    TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
      while (true) {
        val entry = tar.nextEntry ?: break
        // Drop the archive's top folder, and refuse paths that leave the model folder.
        val relative = entry.name.substringAfter('/', "")
        if (relative.isEmpty()) continue
        val target = File(root, relative).canonicalFile
        if (!target.path.startsWith(root.path + File.separator)) continue
        if (entry.isDirectory) {
          target.mkdirs()
        } else {
          target.parentFile?.mkdirs()
          target.outputStream().use { tar.copyTo(it) }
        }
      }
    }
  }

  private fun downloadedBytes(model: TtsModel): Long {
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

  private fun initialState(model: TtsModel): ModelState {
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
  }
}
