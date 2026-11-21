package voice.features.ebook

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/** Encodes 16-bit PCM into an AAC .m4a file. */
internal object AacEncoder {
  fun encode(
    pcm: File,
    sampleRate: Int,
    channels: Int,
    output: File,
  ) {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
    val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var track = -1
    val info = MediaCodec.BufferInfo()
    val bytesPerSecond = sampleRate * channels * 2L
    try {
      pcm.inputStream().buffered().use { input ->
        var inputDone = false
        var outputDone = false
        var consumed = 0L
        val chunk = ByteArray(8 * 1024)
        while (!outputDone) {
          if (!inputDone) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
              val buffer = codec.getInputBuffer(index)!!
              buffer.clear()
              val read = input.read(chunk, 0, minOf(chunk.size, buffer.remaining()))
              val timeUs = consumed * 1_000_000 / bytesPerSecond
              if (read <= 0) {
                codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              } else {
                buffer.put(chunk, 0, read)
                codec.queueInputBuffer(index, 0, read, timeUs, 0)
                consumed += read
              }
            }
          }
          val outIndex = codec.dequeueOutputBuffer(info, 10_000)
          when {
            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              track = muxer.addTrack(codec.outputFormat)
              muxer.start()
            }
            outIndex >= 0 -> {
              val encoded = codec.getOutputBuffer(outIndex)!!
              if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
              if (info.size > 0 && track >= 0) muxer.writeSampleData(track, encoded, info)
              codec.releaseOutputBuffer(outIndex, false)
              if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
          }
        }
      }
    } finally {
      codec.stop()
      codec.release()
      if (track >= 0) muxer.stop()
      muxer.release()
    }
  }
}
