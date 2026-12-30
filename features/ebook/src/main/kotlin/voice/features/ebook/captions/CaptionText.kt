package voice.features.ebook.captions

/** One heard word and the time in the audio file where it starts. */
data class CaptionWord(
  val startMs: Long,
  val text: String,
)

/** A piece of audio that was turned into text. [words] is empty when nobody speaks in it. */
data class CaptionChunk(
  val startMs: Long,
  val endMs: Long,
  val words: List<CaptionWord>,
)

/** What the listener sees as one line of the captions: a sentence, or a part of a long one. */
internal data class CaptionLine(
  val words: List<CaptionWord>,
  /** The audio between the line before and this one was not turned into text. */
  val afterGap: Boolean,
) {
  val startMs: Long get() = words.first().startMs
  val text: String by lazy { words.joinToString(" ") { it.text } }
}

/** The next piece of audio to turn into text. */
internal data class CaptionPlan(
  val startMs: Long,
  /** Text exists from here on, or the file ends here. */
  val limitMs: Long,
  /** No text is ready at the listening position, so a short piece comes first. */
  val fresh: Boolean,
  /** How much text is ready after the listening position. */
  val aheadMs: Long,
)

internal object CaptionText {

  private const val SAME_MS = 300L
  private const val LEAD_MS = 4_000L
  private const val PAUSE_MS = 900L
  private const val MAX_WORDS = 28
  private const val MIN_WORDS = 5

  private val abbreviations = setOf(
    "mr.", "mrs.", "ms.", "dr.", "st.", "prof.", "capt.", "col.", "gen.", "lt.", "sgt.", "rev.", "hon.", "jr.", "sr.", "vs.", "etc.", "no.",
  )

  /**
   * Finds the first audio after [positionMs] that has no text. It looks only from the listening
   * position on: a part the listener skipped stays without text until they go there. New text
   * starts [leadMs] before that position.
   */
  fun plan(
    chunks: List<CaptionChunk>,
    positionMs: Long,
    durationMs: Long,
    leadMs: Long = LEAD_MS,
  ): CaptionPlan? {
    val sorted = chunks.sortedBy { it.startMs }
    var cursor = -1L
    var previousEnd = 0L
    var limit = durationMs
    for (chunk in sorted) {
      if (cursor >= 0) {
        if (chunk.startMs <= cursor + SAME_MS) {
          cursor = maxOf(cursor, chunk.endMs)
        } else {
          limit = minOf(limit, chunk.startMs)
          break
        }
      } else if (chunk.endMs <= positionMs) {
        previousEnd = maxOf(previousEnd, chunk.endMs)
      } else if (chunk.startMs <= positionMs + SAME_MS) {
        cursor = chunk.endMs
      } else {
        limit = minOf(limit, chunk.startMs)
        break
      }
    }
    val fresh = cursor < 0
    val start = if (fresh) maxOf(previousEnd, positionMs - leadMs, 0L) else cursor
    if (start >= durationMs - SAME_MS) return null
    return CaptionPlan(
      startMs = start,
      limitMs = limit.coerceAtLeast(start),
      fresh = fresh,
      aheadMs = if (fresh) 0L else cursor - positionMs,
    )
  }

  /**
   * True when the text can show next to the narrator. It starts only when [neededMs] of text is
   * ready ahead, so the first lines never run behind the voice. It then stays until the listener
   * is at a place without text.
   */
  fun inSync(
    was: Boolean,
    chunks: List<CaptionChunk>,
    positionMs: Long,
    durationMs: Long,
    neededMs: Long,
  ): Boolean {
    val plan = plan(chunks, positionMs, durationMs) ?: return true
    return !plan.fresh && (was || plan.aheadMs >= neededMs)
  }

  /** Groups the words between [fromMs] and [toMs] into sentences. */
  fun lines(
    chunks: List<CaptionChunk>,
    fromMs: Long,
    toMs: Long,
  ): List<CaptionLine> {
    val lines = mutableListOf<CaptionLine>()
    var open = mutableListOf<CaptionWord>()
    var openAfterGap = false
    var previousEnd = -1L

    fun close(afterGap: Boolean) {
      divide(open).forEachIndexed { index, words -> lines += CaptionLine(words, openAfterGap && index == 0) }
      open = mutableListOf()
      openAfterGap = afterGap
    }

    for (chunk in chunks.sortedBy { it.startMs }) {
      if (chunk.endMs < fromMs || chunk.startMs > toMs) continue
      if (previousEnd >= 0 && chunk.startMs > previousEnd + SAME_MS) close(afterGap = true)
      previousEnd = maxOf(previousEnd, chunk.endMs)
      for (word in chunk.words) {
        if (word.startMs !in fromMs..toMs) continue
        val last = open.lastOrNull()
        if (last != null) {
          val pause = word.startMs - last.startMs - spokenMs(last.text)
          if (endsSentence(last.text) || pause > PAUSE_MS && open.size >= MIN_WORDS) close(afterGap = false)
        }
        open += word
      }
    }
    close(afterGap = false)
    return lines
  }

  /**
   * Divides a sentence that is too long for one line. The best place is a comma or a pause near
   * the middle, so no part is only two or three words.
   */
  private fun divide(words: List<CaptionWord>): List<List<CaptionWord>> {
    if (words.isEmpty()) return emptyList()
    if (words.size <= MAX_WORDS) return listOf(words)
    val middle = words.size / 2
    val cut = (MIN_WORDS..words.size - MIN_WORDS).minBy { index ->
      val before = words[index - 1]
      val pause = words[index].startMs - before.startMs - spokenMs(before.text)
      val natural = if (before.text.last() in ",;:") words.size / 3 else (pause / 100).coerceIn(0, 4).toInt()
      kotlin.math.abs(index - middle) - natural
    }
    return divide(words.subList(0, cut)) + divide(words.subList(cut, words.size))
  }

  /** The line that is being read at [positionMs], or -1 before the first one. */
  fun activeLine(
    lines: List<CaptionLine>,
    positionMs: Long,
  ): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
      val middle = (low + high) / 2
      if (lines[middle].startMs <= positionMs) low = middle + 1 else high = middle
    }
    return low - 1
  }

  fun endsSentence(word: String): Boolean {
    val bare = word.trimEnd('"', '\'', '”', '’', ')', ']')
    if (bare.isEmpty() || bare.last() !in ".?!…") return false
    if (bare.last() != '.') return true
    // "Mr." and the initials in "H. G. Wells" do not end a sentence.
    val plain = bare.trimStart('"', '\'', '“', '‘', '(', '[').lowercase()
    return plain !in abbreviations && !(plain.length == 2 && plain[0].isLetter() && plain != "i.")
  }

  fun encode(chunk: CaptionChunk): String = buildString {
    append(chunk.startMs).append('\t').append(chunk.endMs).append('\t')
    chunk.words.joinTo(this, " ") { "${it.startMs - chunk.startMs}:${it.text}" }
  }

  /** Reads a saved line. A line that was cut off, for example by a full phone, gives null. */
  fun decode(line: String): CaptionChunk? {
    val parts = line.split('\t')
    if (parts.size != 3) return null
    val start = parts[0].toLongOrNull() ?: return null
    val end = parts[1].toLongOrNull()?.takeIf { it > start } ?: return null
    val words = parts[2].split(' ').filter { it.isNotEmpty() }.map { entry ->
      val offset = entry.substringBefore(':').toLongOrNull() ?: return null
      CaptionWord(start + offset, entry.substringAfter(':'))
    }
    return CaptionChunk(start, end, words)
  }

  private fun spokenMs(word: String): Long = 150L + 55L * word.length
}
