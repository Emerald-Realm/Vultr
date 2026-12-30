package voice.features.ebook

import android.content.Context
import android.util.AtomicFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import voice.core.logging.api.Logger
import java.io.File
import kotlin.math.abs

@Serializable
enum class ReadingAction(val label: String) {
  Opened("Opened the book"),
  Jumped("You left this place for"),
  NewChapter("Started this chapter"),
  Listened("Started to listen"),
  Stopped("Stopped here"),
}

/** One place in a book. [chapter] is the page for a PDF, and [target] is where a jump went. */
@Serializable
data class ReadingPlace(
  val at: Long,
  val action: ReadingAction,
  val chapter: Int,
  val fraction: Float = 0f,
  val target: String? = null,
)

/** The places the listener was in each e-book, newest first, so a jump never loses their place. */
@SingleIn(AppScope::class)
@Inject
class ReadingHistory(private val context: Context) {
  private val json = Json { ignoreUnknownKeys = true }
  private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
  private val flows = mutableMapOf<String, MutableStateFlow<List<ReadingPlace>>>()

  fun places(documentId: String): StateFlow<List<ReadingPlace>> = flow(documentId)

  fun add(
    documentId: String,
    place: ReadingPlace,
  ) = change(documentId) { it.with(place) }

  fun remove(
    documentId: String,
    place: ReadingPlace,
  ) = change(documentId) { it - place }

  private fun change(
    documentId: String,
    transform: (List<ReadingPlace>) -> List<ReadingPlace>,
  ) {
    val flow = flow(documentId)
    flow.update(transform)
    writer.launch {
      val file = AtomicFile(file(documentId).apply { parentFile?.mkdirs() })
      val stream = file.startWrite()
      try {
        stream.write(json.encodeToString(ListSerializer(ReadingPlace.serializer()), flow.value).toByteArray())
        file.finishWrite(stream)
      } catch (e: java.io.IOException) {
        file.failWrite(stream)
        Logger.w(e, "Could not save the reading history")
      }
    }
  }

  private fun flow(documentId: String): MutableStateFlow<List<ReadingPlace>> = synchronized(flows) {
    flows.getOrPut(documentId) {
      val saved = runCatching {
        json.decodeFromString(ListSerializer(ReadingPlace.serializer()), AtomicFile(file(documentId)).readFully().decodeToString())
      }
      MutableStateFlow(saved.getOrDefault(emptyList()))
    }
  }

  private fun file(documentId: String) = File(context.filesDir, "reading-history/$documentId.json")
}

/** Newest first. The same place twice in a row stays one entry, with the newer time and action. */
internal fun List<ReadingPlace>.with(place: ReadingPlace): List<ReadingPlace> {
  val last = firstOrNull()
  val same = last != null && last.chapter == place.chapter && abs(last.fraction - place.fraction) < 0.01f
  // A theme change or a rotated phone closes and opens the reader. That is not a new visit.
  if (!same && place.action == ReadingAction.Opened && last?.action == ReadingAction.Stopped && place.at - last.at < SAME_VISIT_MS) {
    return this
  }
  // "Opened" and "Stopped" say nothing new about a place that is already on top, but a jump does.
  val rest = if (same && (last.action == place.action || last.action in quiet)) drop(1) else this
  if (same && rest === this && place.action in quiet) return this
  return (listOf(place) + rest).take(MAX_PLACES)
}

private val quiet = setOf(ReadingAction.Opened, ReadingAction.Stopped, ReadingAction.NewChapter)
private const val SAME_VISIT_MS = 60_000L
private const val MAX_PLACES = 200
