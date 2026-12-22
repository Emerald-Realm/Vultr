package voice.core.data.ebook

public object ReadingSentences {
  private val sentenceEnd = Regex("[.!?…]*[^.!?…\\n]+(?:[.!?…]+[\"'”’)\\]]*[^\\S\\n]*)*\\s*|\\n")

  /** Sentences of [text], with a stray closing quote or a very short piece joined to its neighbor. */
  public fun split(text: String): List<String> {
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
}
