package voice.features.ebook

/** One sentence of a chapter's audio, with its estimated time. */
internal data class SpokenSentence(
  val startMs: Long,
  val endMs: Long,
  val text: String,
)

/**
 * Read-along by sentence. The voice speaks a chapter in pieces of several sentences, and only
 * each piece's start and end are known. Inside a piece, the time is shared out by sentence
 * length, which is close because the voices read at an even pace.
 */
internal object ReadAlong {

  private val sentenceEnd = Regex("[^.!?…\\n]+(?:[.!?…]+[\"'”’)\\]]*)?\\s*|\\n")

  fun sentences(segments: List<SpokenSegment>): List<SpokenSentence> = segments.flatMap { segment ->
    val pieces = split(segment.text)
    val weights = pieces.map { weight(it).coerceAtLeast(1) }
    val total = weights.sum().toDouble()
    val span = (segment.endMs - segment.startMs).coerceAtLeast(0)
    var before = 0
    pieces.mapIndexed { index, piece ->
      val start = segment.startMs + (span * before / total).toLong()
      before += weights[index]
      val end = segment.startMs + (span * before / total).toLong()
      SpokenSentence(start, end, piece)
    }
  }

  /** Sentences of [text], with a stray closing quote or a very short piece joined to its neighbor. */
  fun split(text: String): List<String> {
    val raw = sentenceEnd.findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
    val result = mutableListOf<String>()
    raw.forEach { piece ->
      if (result.isNotEmpty() && piece.count { it.isLetterOrDigit() } < 3) {
        result[result.lastIndex] = result.last() + " " + piece
      } else {
        result += piece
      }
    }
    return result.ifEmpty { listOf(text.trim()).filter { it.isNotEmpty() } }
  }

  fun indexAt(
    sentences: List<SpokenSentence>,
    positionMs: Long,
  ): Int = sentences.indexOfLast { it.startMs <= positionMs }

  /**
   * The time of the sentence that holds [probe], text the listener tapped in the page. Both sides
   * are compared without spaces and with simple quotes, as the highlight script does.
   */
  fun startOf(
    sentences: List<SpokenSentence>,
    probe: String,
  ): Long? {
    val want = flat(probe).take(40)
    if (want.length < 4) return null
    val joined = StringBuilder()
    val owners = mutableListOf<Int>()
    sentences.forEachIndexed { index, sentence ->
      val text = flat(sentence.text)
      joined.append(text)
      repeat(text.length) { owners += index }
    }
    val at = joined.indexOf(want).takeIf { it >= 0 } ?: return null
    return sentences[owners[at]].startMs
  }

  private fun weight(text: String) = text.count { !it.isWhitespace() }

  fun flat(text: String): String = buildString {
    text.forEach { c ->
      when {
        c.isWhitespace() -> Unit
        c == '‘' || c == '’' -> append('\'')
        c == '“' || c == '”' -> append('"')
        else -> append(c.lowercaseChar())
      }
    }
  }
}
