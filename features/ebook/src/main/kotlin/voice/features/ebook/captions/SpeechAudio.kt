package voice.features.ebook.captions

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Reads the narrator's voice from the audio file, not from the microphone or the speaker. The file
 * is only read. It uses the same file readers as the player, so the times match.
 */
@OptIn(UnstableApi::class)
internal class SpeechAudio(
  context: Context,
  uri: Uri,
) : AutoCloseable {

  private val extractor = MediaExtractorCompat(
    DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
    DefaultDataSource.Factory(context),
  )
  private val format: MediaFormat
  private val codec: MediaCodec
  private val info = MediaCodec.BufferInfo()
  private var sampleRate: Int
  private var channels: Int
  private var floats = false
  private var inputDone = false

  /** The decoder got audio since its start, and it answered since its start. */
  private var fed = false
  private var answered = false
  private var outputDone = false
  private var resampler: Resampler? = null

  /** Decoded samples at 16 kHz. [heldStart] is the place of the first one in the file. */
  private val held = Samples()
  private var heldStart = -1L

  init {
    try {
      extractor.setDataSource(uri, 0)
      val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ?: error("There is no audio in this file.")
      extractor.selectTrack(track)
      format = extractor.getTrackFormat(track)
      sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
      codec.configure(format, null, null, 0)
      codec.start()
    } catch (e: Exception) {
      extractor.release()
      throw e
    }
  }

  /** The audio from [fromMs] to [toMs]. It is shorter, or empty, at the end of the file. */
  suspend fun read(
    fromMs: Long,
    toMs: Long,
  ): FloatArray {
    val from = fromMs * PER_MS
    val to = toMs * PER_MS
    // Reading on is cheaper than a jump, so a jump happens only backward or far forward.
    if (heldStart < 0 || from < heldStart || from > heldStart + held.size + JUMP) seek(fromMs)
    while (!outputDone && (heldStart < 0 || heldStart + held.size < to)) {
      coroutineContext.ensureActive()
      decodeStep()
      if (heldStart in 0 until from) {
        val skip = minOf(from - heldStart, held.size.toLong()).toInt()
        held.drop(skip)
        heldStart += skip
      }
    }
    if (heldStart < 0 || heldStart > to) return FloatArray(0)
    val skip = (from - heldStart).coerceIn(0, held.size.toLong()).toInt()
    held.drop(skip)
    heldStart += skip
    return held.first(minOf(held.size.toLong(), to - heldStart).coerceAtLeast(0).toInt())
  }

  private fun seek(ms: Long) {
    extractor.seekTo(ms * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
    if (answered) {
      codec.flush()
    } else if (fed) {
      // A flush before the first answer loses the setup data of the file, and then the decoder
      // stops with an error. A fresh start keeps it. A new decoder needs no flush at all.
      codec.stop()
      codec.configure(format, null, null, 0)
      codec.start()
      fed = false
    }
    inputDone = false
    outputDone = false
    resampler = null
    held.clear()
    heldStart = -1
  }

  private fun decodeStep() {
    // All free inputs are filled first. A wait for each small frame made a piece take seconds.
    while (!inputDone) {
      val index = codec.dequeueInputBuffer(0)
      if (index < 0) break
      fed = true
      val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
      if (size < 0) {
        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        inputDone = true
      } else {
        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
        val _ = extractor.advance()
      }
    }
    val index = codec.dequeueOutputBuffer(info, WAIT_US)
    if (index >= 0 || index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) answered = true
    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
      val format = codec.outputFormat
      sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      floats = format.containsKey(MediaFormat.KEY_PCM_ENCODING) && format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
      resampler = null
    } else if (index >= 0) {
      if (info.size > 0) {
        if (heldStart < 0) heldStart = info.presentationTimeUs.coerceAtLeast(0) * PER_MS / 1000
        val buffer = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder())
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        val converter = resampler ?: Resampler(sampleRate, TinyAsrEngine.SAMPLE_RATE).also { resampler = it }
        converter.add(mono(buffer), held)
      }
      codec.releaseOutputBuffer(index, false)
      if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
    }
  }

  /** Copies the whole buffer first: a read of one sample at a time from a buffer is slow. */
  private fun mono(buffer: ByteBuffer): FloatArray {
    val all = if (floats) {
      val input = buffer.asFloatBuffer()
      FloatArray(input.remaining()).also { input.get(it) }
    } else {
      val input = buffer.asShortBuffer()
      val shorts = ShortArray(input.remaining()).also { input.get(it) }
      FloatArray(shorts.size) { shorts[it] / 32768f }
    }
    if (channels == 1) return all
    val mono = FloatArray(all.size / channels)
    for (i in mono.indices) {
      var sum = 0f
      for (channel in 0 until channels) sum += all[i * channels + channel]
      mono[i] = sum / channels
    }
    return mono
  }

  override fun close() {
    val _ = runCatching { codec.stop() }
    codec.release()
    extractor.release()
  }

  internal companion object {
    private const val PER_MS = TinyAsrEngine.SAMPLE_RATE / 1000L
    private const val JUMP = 8L * TinyAsrEngine.SAMPLE_RATE
    private const val WAIT_US = 5_000L
    private const val FRAME = TinyAsrEngine.SAMPLE_RATE / 20
    private const val WINDOW = 7

    /**
     * The quietest moment between two places, so a cut does not go through a word. The window is
     * 0.35 seconds, about the length of a pause between two phrases.
     */
    fun quietest(
      samples: FloatArray,
      from: Int,
      to: Int,
    ): Int {
      val frames = (minOf(to, samples.size) - from) / FRAME
      if (frames < WINDOW) return minOf(to, samples.size)
      val loudness = FloatArray(frames) { frame ->
        var sum = 0f
        for (i in from + frame * FRAME until from + (frame + 1) * FRAME) sum += samples[i] * samples[i]
        sum
      }
      val best = (0..frames - WINDOW).minBy { start ->
        var sum = 0f
        for (i in start until start + WINDOW) sum += loudness[i]
        sum
      }
      return from + (best + WINDOW / 2) * FRAME + FRAME / 2
    }
  }
}

/** A growing list of samples that can also lose its first ones. */
internal class Samples {
  private var data = FloatArray(TinyAsrEngine.SAMPLE_RATE * 16)
  var size = 0
    private set

  fun add(value: Float) {
    if (size == data.size) data = data.copyOf(size * 2)
    data[size++] = value
  }

  fun drop(count: Int) {
    if (count <= 0) return
    data.copyInto(data, 0, count, size)
    size -= count
  }

  fun first(count: Int): FloatArray = data.copyOf(count)

  fun clear() {
    size = 0
  }
}

/**
 * Changes the sample rate. A low-pass filter goes first, because sounds above 8 kHz (every "s")
 * otherwise come back as noise in the speech.
 */
internal class Resampler(
  private val from: Int,
  private val to: Int,
) {
  private val divisor = gcd(from, to)
  private val up = to / divisor
  private val down = from / divisor
  private val cutoff = minOf(1.0, to.toDouble() / from) * 0.94
  private val half = ceil(10 / cutoff).toInt()
  private val filters: Array<FloatArray> = Array(up) { phase ->
    val raw = DoubleArray(2 * half) { tap ->
      val x = tap - half + 1 - phase.toDouble() / up
      val sinc = if (x == 0.0) cutoff else sin(PI * cutoff * x) / (PI * x)
      sinc * (0.5 + 0.5 * cos(PI * x / (half + 1)))
    }
    val sum = raw.sum()
    FloatArray(raw.size) { (raw[it] / sum).toFloat() }
  }
  private var tail = FloatArray(half - 1)

  /** The place of the next output sample: a whole input sample and [phase] parts of [up]. */
  private var index = 0
  private var phase = 0

  fun add(
    input: FloatArray,
    output: Samples,
  ) {
    if (from == to) {
      input.forEach(output::add)
      return
    }
    val data = tail + input
    while (index + 2 * half <= data.size) {
      val filter = filters[phase]
      var sum = 0f
      for (i in filter.indices) sum += filter[i] * data[index + i]
      output.add(sum)
      phase += down
      index += phase / up
      phase %= up
    }
    val used = minOf(index, data.size)
    tail = data.copyOfRange(used, data.size)
    index -= used
  }

  private fun gcd(
    a: Int,
    b: Int,
  ): Int = if (b == 0) a else gcd(b, a % b)
}
