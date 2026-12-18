package voice.features.ebook

import kotlinx.serialization.Serializable

@Serializable
data class ReadingSettings(
  val fontFamily: ReaderFont = ReaderFont.Serif,
  val fontSizeSp: Int = 18,
  val lineHeight: Float = 1.5f,
  val paragraphSpacingEm: Float = 0.8f,
  val horizontalPaddingDp: Int = 20,
  val verticalPaddingDp: Int = 24,
  val alignment: ReaderAlignment = ReaderAlignment.Start,
  val theme: ReaderTheme = ReaderTheme.System,
  val layout: ReaderLayout = ReaderLayout.Scroll,
  val highlight: ReadAlongHighlight = ReadAlongHighlight.Sentence,
  /** Turning to another chapter during read-along moves the audio there too. */
  val audioFollowsPages: Boolean = true,
) {
  /** Only these settings change how the page looks; read-along choices do not reload it. */
  fun pageLook(): ReadingSettings = copy(highlight = ReadAlongHighlight.Sentence, audioFollowsPages = true)
}

@Serializable
enum class ReadAlongHighlight(val label: String) {
  Sentence("Sentence"),
  Passage("Passage"),
}

@Serializable
enum class ReaderFont(val label: String, val css: String) {
  Serif("Serif", "Georgia, 'Noto Serif', serif"),
  Sans("Sans", "'Roboto', 'Noto Sans', sans-serif"),
  Mono("Monospace", "'Roboto Mono', monospace"),
  Original("Book's font", "inherit"),
}

@Serializable
enum class ReaderAlignment(val label: String, val css: String) {
  Start("Left", "start"),
  Justify("Justified", "justify"),
  Center("Center", "center"),
}

@Serializable
enum class ReaderTheme(val label: String, val background: String, val text: String) {
  System("System", "", ""),
  Light("Light", "#FFFFFF", "#1B1B1F"),
  Sepia("Sepia", "#F4ECD8", "#3B2F20"),
  Dark("Dark", "#121212", "#E4E2E6"),
  Black("Black", "#000000", "#D0D0D0"),
}

@Serializable
enum class ReaderLayout(val label: String) {
  Scroll("Scroll"),
  Paged("Pages"),
}
