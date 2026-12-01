package voice.features.ebook

import java.util.zip.ZipInputStream

enum class DocumentFormat(
  val label: String,
  val mimeTypes: List<String>,
  val reflowable: Boolean,
  /** False where no reliable importer exists yet. */
  val supported: Boolean = true,
) {
  PDF("PDF", listOf("application/pdf"), reflowable = false),
  EPUB("EPUB", listOf("application/epub+zip"), reflowable = true),
  DOCX("Word (DOCX)", listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"), reflowable = true),
  DOC("Word 97–2003 (DOC)", listOf("application/msword"), reflowable = true, supported = false),
  TXT("Plain text", listOf("text/plain"), reflowable = true),
  RTF("Rich text (RTF)", listOf("application/rtf", "text/rtf"), reflowable = true),
  HTML("Web page (HTML)", listOf("text/html", "application/xhtml+xml"), reflowable = true),
  MARKDOWN("Markdown", listOf("text/markdown", "text/x-markdown"), reflowable = true),
  ;

  companion object {
    /**
     * Identifies the real type from the file content. The extension is only a tie-breaker
     * between text formats, which have no signature.
     */
    fun detect(
      head: ByteArray,
      fileName: String?,
      zipEntries: () -> List<String>,
    ): DocumentFormat? {
      val extension = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
      return when {
        head.startsWith("%PDF".toByteArray()) -> PDF
        head.startsWith(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) -> {
          val entries = zipEntries()
          when {
            "META-INF/container.xml" in entries || "mimetype" in entries && extension == "epub" -> EPUB
            "word/document.xml" in entries -> DOCX
            else -> null
          }
        }
        head.startsWith(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())) -> DOC
        head.startsWith("{\\rtf".toByteArray()) -> RTF
        !looksLikeText(head) -> null
        else -> {
          val text = head.toString(Charsets.UTF_8).trimStart('﻿').trimStart().lowercase()
          when {
            text.startsWith("<!doctype html") || text.startsWith("<html") || text.startsWith("<?xml") && "<html" in text -> HTML
            extension == "md" || extension == "markdown" -> MARKDOWN
            extension == "htm" || extension == "html" || extension == "xhtml" -> HTML
            else -> TXT
          }
        }
      }
    }

    fun zipEntryNames(zip: ZipInputStream): List<String> {
      val names = mutableListOf<String>()
      while (true) {
        val entry = zip.nextEntry ?: break
        names += entry.name
        if (names.size > 5_000) break
      }
      return names
    }

    private fun looksLikeText(head: ByteArray): Boolean {
      if (head.isEmpty()) return false
      val controls = head.count { byte ->
        val value = byte.toInt() and 0xFF
        value < 0x09 || value in 0x0E..0x1F
      }
      return controls * 100 / head.size < 2
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
  }
}
