package voice.core.scanner.silence

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import voice.core.logging.api.Logger
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Decodes an audio file once and stores the loudness of every [FRAME_MS] window in a cache
 * file (one byte per frame, about 72 KB per hour). The source file is only read. A cancelled
 * scan resumes from the last stored frame.
 */
@Inject
public class LoudnessReader(private val context: Context) {

  public suspend fun read(
    uri: Uri,
    fileLastModified: Long,
    onProgress: (Float) -> Unit,
  ): FloatArray = withContext(Dispatchers.Default) {
    val cache = cacheFile(uri, fileLastModified)
    val extractor = MediaExtractor()
    try {
      extractor.setDataSource(context, uri, null)
      val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
        extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
      } ?: error("No audio track in $uri")
      extractor.selectTrack(trackIndex)
      val inputFormat = extractor.getTrackFormat(trackIndex)
      val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) inputFormat.getLong(MediaFormat.KEY_DURATION) else 0L
      val totalFrames = (durationUs / 1000 / FRAME_MS).coerceAtLeast(1)

      RandomAccessFile(cache.partial, "rw").use { output ->
        val doneFrames = output.length()
        if (cache.complete.exists()) {
          return@withContext readEnvelope(cache.complete)
        }
        if (doneFrames > 0) {
          extractor.seekTo(doneFrames * FRAME_MS * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
          output.seek(doneFrames)
        }
        decode(extractor, inputFormat, doneFrames, totalFrames, output, onProgress)
      }
      cache.partial.renameTo(cache.complete)
      onProgress(1f)
      readEnvelope(cache.complete)
    } finally {
      extractor.release()
    }
  }

  private suspend fun decode(
    extractor: MediaExtractor,
    inputFormat: MediaFormat,
    startFrame: Long,
    totalFrames: Long,
    output: RandomAccessFile,
    onProgress: (Float) -> Unit,
  ) {
    val codec = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME)!!)
    codec.configure(inputFormat, null, null, 0)
    codec.start()
    try {
      val info = MediaCodec.BufferInfo()
      var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      var floatPcm = false
      val skipBeforeUs = startFrame * FRAME_MS * 1000
      var frameIndex = startFrame
      var samplesInFrame = 0
      var sumSquares = 0.0
      var inputDone = false
      var outputDone = false
      val pending = ByteArray(FRAMES_PER_WRITE)
      var pendingCount = 0
      var lastReported = -1

      fun flushFrame() {
        val rms = sqrt(sumSquares / samplesInFrame.coerceAtLeast(1))
        val db = if (rms <= 1e-5) -100.0 else 20 * log10(rms)
        pending[pendingCount++] = (-db).toInt().coerceIn(0, 100).toByte()
        frameIndex++
        samplesInFrame = 0
        sumSquares = 0.0
        if (pendingCount == pending.size) {
          output.write(pending, 0, pendingCount)
          pendingCount = 0
        }
      }

      while (!outputDone) {
        coroutineContext.ensureActive()
        if (!inputDone) {
          val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
          if (inputIndex >= 0) {
            val buffer = codec.getInputBuffer(inputIndex)!!
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) {
              codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
              extractor.advance()
            }
          }
        }
        val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)
        when {
          outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            val format = codec.outputFormat
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            floatPcm = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
              format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
          }
          outputIndex >= 0 -> {
            if (info.size > 0 && info.presentationTimeUs >= skipBeforeUs) {
              val buffer = codec.getOutputBuffer(outputIndex)!!.order(ByteOrder.nativeOrder())
              buffer.position(info.offset)
              buffer.limit(info.offset + info.size)
              val samplesPerFrame = sampleRate * FRAME_MS / 1000
              if (floatPcm) {
                val floats = buffer.asFloatBuffer()
                while (floats.remaining() >= channels) {
                  var mono = 0.0
                  repeat(channels) { mono += floats.get() }
                  mono /= channels
                  sumSquares += mono * mono
                  if (++samplesInFrame >= samplesPerFrame) flushFrame()
                }
              } else {
                val shorts = buffer.asShortBuffer()
                while (shorts.remaining() >= channels) {
                  var mono = 0.0
                  repeat(channels) { mono += shorts.get() / 32768.0 }
                  mono /= channels
                  sumSquares += mono * mono
                  if (++samplesInFrame >= samplesPerFrame) flushFrame()
                }
              }
              val percent = (frameIndex * 100 / totalFrames).toInt()
              if (percent != lastReported) {
                lastReported = percent
                onProgress((frameIndex.toFloat() / totalFrames).coerceAtMost(0.99f))
              }
            }
            codec.releaseOutputBuffer(outputIndex, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
          }
        }
      }
      if (samplesInFrame > 0) flushFrame()
      output.write(pending, 0, pendingCount)
    } catch (e: Exception) {
      Logger.w(e, "Decoding stopped at frame; progress kept for resume")
      throw e
    } finally {
      codec.stop()
      codec.release()
    }
  }

  private fun readEnvelope(file: File): FloatArray {
    val bytes = file.readBytes()
    return FloatArray(bytes.size) { -(bytes[it].toInt() and 0xFF).toFloat() }
  }

  private class CacheFiles(val partial: File, val complete: File)

  private fun cacheFile(
    uri: Uri,
    fileLastModified: Long,
  ): CacheFiles {
    val directory = File(context.cacheDir, "loudness").apply { mkdirs() }
    val key = "${uri.toString().hashCode().toUInt()}-$fileLastModified-v$FORMAT_VERSION"
    return CacheFiles(File(directory, "$key.part"), File(directory, "$key.env"))
  }

  public companion object {
    public const val FRAME_MS: Int = 50
    private const val FORMAT_VERSION = 1
    private const val TIMEOUT_US = 10_000L
    private const val FRAMES_PER_WRITE = 1200
  }
}
