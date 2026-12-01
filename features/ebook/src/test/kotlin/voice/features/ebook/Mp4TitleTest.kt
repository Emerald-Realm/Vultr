package voice.features.ebook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class Mp4TitleTest {

  private fun box(
    type: String,
    size: Int,
  ): ByteArray = ByteBuffer.allocate(size).putInt(size).put(type.toByteArray(Charsets.ISO_8859_1)).array()

  private fun file(vararg boxes: ByteArray): File = File.createTempFile("title", ".m4a").apply {
    deleteOnExit()
    writeBytes(boxes.fold(ByteArray(0)) { all, box -> all + box })
  }

  private fun types(bytes: ByteArray): List<Pair<String, Int>> {
    val result = mutableListOf<Pair<String, Int>>()
    var offset = 0
    while (offset < bytes.size) {
      val size = ByteBuffer.wrap(bytes, offset, 4).int
      result += String(bytes, offset + 4, 4, Charsets.ISO_8859_1) to size
      offset += size
    }
    return result
  }

  @Test
  fun `the title fills the free box after moov and the audio does not move`() {
    val mdat = box("mdat", 64).also { it.fill(7, 8) }
    val target = file(box("ftyp", 24), box("moov", 100), box("free", 400), mdat)
    val udtaSize = Mp4Title.udta("Chapter 5").size

    assertTrue(Mp4Title.write(target, "Chapter 5"))

    val bytes = target.readBytes()
    assertEquals(
      listOf("ftyp" to 24, "moov" to 100 + udtaSize, "free" to 400 - udtaSize, "mdat" to 64),
      types(bytes),
    )
    assertArrayEquals(mdat, bytes.copyOfRange(bytes.size - 64, bytes.size))
    assertTrue(String(bytes, Charsets.UTF_8).contains("Chapter 5"))
  }

  @Test
  fun `a file without room after moov is left unchanged`() {
    val target = file(box("ftyp", 24), box("moov", 100), box("mdat", 64))
    val before = target.readBytes()

    assertFalse(Mp4Title.write(target, "Chapter 5"))
    assertArrayEquals(before, target.readBytes())
  }
}
