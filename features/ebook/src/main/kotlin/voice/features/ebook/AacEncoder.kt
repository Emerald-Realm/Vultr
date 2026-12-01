package voice.features.ebook

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * Encodes mono 16-bit PCM into an AAC .m4a file while the audio is still being made, so a
 * chapter is saved the moment its last sentence is spoken.
 *
 * The earlier version encoded a finished chapter afterwards and waited 10 ms on every 8 KB, which
 * ran at about 4x real time with an idle CPU: a 23-minute chapter spent 6 minutes only saving.
 * This one waits only when the codec has neither a free input buffer nor finished output.
 */
internal class AacEncoder(
  sampleRate: Int,
  output: File,
) : AutoCloseable {

  private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
  private val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
  private val info = MediaCodec.BufferInfo()
  private val bytesPerSecond = sampleRate * 2L
  private var track = -1
  private var consumed = 0L
  private var ended = false

  init {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
    }
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
  }

  /** Adds little-endian 16-bit samples. */
  fun write(pcm: ByteArray) {
    var offset = 0
    var idleSince = 0L
    while (offset < pcm.size) {
      val index = codec.dequeueInputBuffer(0)
      if (index >= 0) {
        val buffer = codec.getInputBuffer(index)!!
        buffer.clear()
        val size = minOf(buffer.remaining(), pcm.size - offset) and 1.inv()
        buffer.put(pcm, offset, size)
        codec.queueInputBuffer(index, 0, size, presentationTimeUs(), 0)
        consumed += size
        offset += size
        idleSince = 0L
      }
      val drained = drain()
      if (index < 0 && !drained) idleSince = waitBriefly(idleSince)
    }
    @Suppress("UNUSED_VARIABLE")
    val ignored = drain()
  }

  /** Ends the stream and writes every remaining frame. */
  fun finish() {
    var idleSince = 0L
    while (true) {
      val index = codec.dequeueInputBuffer(WAIT_US)
      if (index >= 0) {
        codec.queueInputBuffer(index, 0, 0, presentationTimeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        break
      }
      if (!drain()) idleSince = waitBriefly(idleSince)
    }
    idleSince = 0L
    while (!ended) {
      if (!drain(waitUs = WAIT_US)) idleSince = waitBriefly(idleSince)
    }
  }

  /** Writes every finished frame. Returns whether anything came out. */
  private fun drain(waitUs: Long = 0): Boolean {
    var any = false
    while (!ended) {
      val index = codec.dequeueOutputBuffer(info, if (any) 0 else waitUs)
      when {
        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          track = muxer.addTrack(codec.outputFormat)
          muxer.start()
          any = true
        }
        index >= 0 -> {
          val encoded = codec.getOutputBuffer(index)!!
          if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
          if (info.size > 0 && track >= 0) muxer.writeSampleData(track, encoded, info)
          codec.releaseOutputBuffer(index, false)
          if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
          any = true
        }
        else -> return any
      }
    }
    return any
  }

  private fun presentationTimeUs() = consumed * 1_000_000 / bytesPerSecond

  /** A codec that makes no progress for this long is broken; failing beats hanging forever. */
  private fun waitBriefly(idleSince: Long): Long {
    val now = System.currentTimeMillis()
    val start = if (idleSince == 0L) now else idleSince
    check(now - start < STALL_LIMIT_MS) { "Saving the audio stopped responding." }
    Thread.sleep(1)
    return start
  }

  override fun close() {
    try {
      codec.stop()
    } catch (_: IllegalStateException) {
      // Already stopped after an error.
    }
    codec.release()
    try {
      if (track >= 0) muxer.stop()
    } catch (_: IllegalStateException) {
      // The muxer never received a frame.
    }
    muxer.release()
  }

  private companion object {
    const val WAIT_US = 5_000L
    const val STALL_LIMIT_MS = 15_000L
  }
}
