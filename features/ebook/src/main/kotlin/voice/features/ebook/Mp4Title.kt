package voice.features.ebook

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Writes an iTunes-style title (`moov/udta/meta/ilst/©nam`) into an .m4a file made by
 * MediaMuxer, which cannot write tags itself. Without a title the library shows the file name,
 * for example "005 Chapter 5" instead of "Chapter 5".
 *
 * MediaMuxer leaves a `free` box right after `moov`. The title goes into that space, so no
 * other byte of the file moves and the audio offsets stay valid. A file without that layout is
 * left unchanged.
 */
internal object Mp4Title {

  /** Returns whether the title was written. */
  fun write(
    file: File,
    title: String,
  ): Boolean = RandomAccessFile(file, "rw").use { io ->
    val boxes = topLevelBoxes(io)
    val moovIndex = boxes.indexOfFirst { it.type == "moov" }
    if (moovIndex < 0) return false
    val moov = boxes[moovIndex]
    val free = boxes.getOrNull(moovIndex + 1)?.takeIf { it.type == "free" } ?: return false
    val udta = udta(title)
    val left = free.size - udta.size
    // A box needs at least its 8-byte header, so a gap of 1 to 7 bytes cannot be described.
    if (left < 0 || left in 1..7) return false
    io.seek(moov.offset + moov.size)
    io.write(udta)
    if (left > 0) {
      io.writeInt(left.toInt())
      io.write("free".toByteArray(Charsets.ISO_8859_1))
    }
    io.seek(moov.offset)
    io.writeInt((moov.size + udta.size).toInt())
    true
  }

  private data class Box(val offset: Long, val size: Long, val type: String)

  private fun topLevelBoxes(io: RandomAccessFile): List<Box> {
    val boxes = mutableListOf<Box>()
    var offset = 0L
    val header = ByteArray(8)
    while (offset + 8 <= io.length()) {
      io.seek(offset)
      io.readFully(header)
      var size = ByteBuffer.wrap(header, 0, 4).int.toLong() and 0xFFFFFFFFL
      val type = String(header, 4, 4, Charsets.ISO_8859_1)
      if (size == 1L) size = io.readLong()
      if (size == 0L) size = io.length() - offset
      if (size < 8) break
      boxes += Box(offset, size, type)
      offset += size
    }
    return boxes
  }

  internal fun udta(title: String): ByteArray {
    val text = title.toByteArray(Charsets.UTF_8)
    // "data" carries type 1 (UTF-8) and locale 0.
    val data = box("data", int(1) + int(0) + text)
    val name = box("©nam", data)
    val ilst = box("ilst", name)
    // The "mdir" handler marks the iTunes metadata layout.
    val hdlr = box("hdlr", int(0) + int(0) + "mdir".latin1() + "appl".latin1() + int(0) + int(0) + byteArrayOf(0))
    val meta = box("meta", int(0) + hdlr + ilst)
    return box("udta", meta)
  }

  private fun box(
    type: String,
    body: ByteArray,
  ): ByteArray = int(8 + body.size) + type.latin1() + body

  private fun int(value: Int) = ByteBuffer.allocate(4).putInt(value).array()

  private fun String.latin1() = toByteArray(Charsets.ISO_8859_1)
}
