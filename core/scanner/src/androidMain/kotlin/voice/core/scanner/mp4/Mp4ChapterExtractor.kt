package voice.core.scanner.mp4

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorInput
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import voice.core.data.MarkData
import voice.core.logging.api.Logger
import java.io.IOException

@Inject
internal class Mp4ChapterExtractor(
  private val context: Context,
  private val boxParser: Mp4BoxParser,
  private val chapterTrackProcessor: ChapterTrackProcessor,
) {

  suspend fun extractChapters(uri: Uri): List<MarkData> = withContext(Dispatchers.IO) {
    val dataSource = DefaultDataSource.Factory(context).createDataSource()

    try {
      val length = dataSource.open(DataSpec(uri))
      val input = DefaultExtractorInput(dataSource, 0, if (length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else length)
      val parsed = boxParser(input)
      val chpl = parsed.chplChapters
      val trackChapters = try {
        chapterTrackProcessor(uri, dataSource, parsed)
      } catch (e: Exception) {
        Logger.w(e, "Failed to read MP4 chapter track")
        emptyList()
      }
      Logger.d("MP4 chapters: chpl=${chpl.size}, chapter track=${trackChapters.size}")
      // chpl holds at most 255 entries, so a longer chapter track is the complete list.
      if (trackChapters.size > chpl.size) trackChapters else chpl
    } catch (e: Exception) {
      Logger.w(e, "Failed to extract MP4 chapters")
      emptyList()
    } finally {
      try {
        dataSource.close()
      } catch (e: IOException) {
        Logger.w(e, "Error closing data source")
      }
    }
  }
}
