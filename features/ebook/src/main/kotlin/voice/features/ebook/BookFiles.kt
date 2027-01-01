package voice.features.ebook

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/** The files inside a book, by their path from the book's root. */
internal interface BookFiles {
  operator fun contains(path: String): Boolean

  fun read(path: String): ByteArray?

  /** Tells one edition of a book from another by its file names and sizes. Null when that is not known. */
  val edition: Long? get() = null
}

private fun editionOf(sizes: Map<String, Long>): Long = sizes.entries.sumOf { (name, size) -> name.hashCode() * 31L + size }

/** The unpacked copy that earlier versions of Raven made at import. Used only when the original is gone. */
internal class FolderFiles(folder: File) : BookFiles {
  private val root = folder.canonicalFile

  private fun file(path: String): File? =
    File(root, path).canonicalFile.takeIf { it.path.startsWith(root.path + File.separator) && it.isFile }

  override fun contains(path: String): Boolean = file(path) != null

  override fun read(path: String): ByteArray? = file(path)?.readBytes()
}

/** For a source that cannot be read at random places, such as cloud storage. Nothing is written to disk. */
internal class MemoryFiles(private val entries: Map<String, ByteArray>) : BookFiles {
  override fun contains(path: String): Boolean = path in entries

  override fun read(path: String): ByteArray? = entries[path]

  override val edition: Long get() = editionOf(entries.mapValues { it.value.size.toLong() })

  companion object {
    fun fromZip(input: InputStream): MemoryFiles = ZipInputStream(input).use { zip ->
      MemoryFiles(
        generateSequence { zip.nextEntry }.filter { !it.isDirectory }.associate { EpubPath.clean(it.name) to zip.readBytes() },
      )
    }
  }
}

internal object EpubPath {
  fun clean(name: String): String = name.replace('\\', '/').removePrefix("./").trimStart('/')
}

/**
 * Reads single entries straight from a ZIP file, without unpacking it. Android's ZipFile needs a
 * file path, and a book the listener picked has only an address, so the entry list is read here.
 */
internal class ZipFiles(private val open: () -> FileChannel) : BookFiles {

  private class Entry(
    val method: Int,
    val packedSize: Long,
    val size: Long,
    val headerOffset: Long,
  )

  private val length: Long
  private val entries: Map<String, Entry>

  init {
    open().use { channel ->
      length = channel.size()
      entries = readEntries(channel)
    }
  }

  override fun contains(path: String): Boolean = path in entries

  override val edition: Long get() = editionOf(entries.mapValues { it.value.size })

  /** False when the file is gone or was replaced. */
  fun isCurrent(): Boolean = runCatching { open().use { it.size() == length } }.getOrDefault(false)

  override fun read(path: String): ByteArray? {
    val entry = entries[path] ?: return null
    return open().use { channel ->
      if (channel.size() != length) throw IOException("The book file changed while it was open.")
      val header = channel.bytes(entry.headerOffset, LOCAL_HEADER)
      if (header.getInt(0) != LOCAL_SIGNATURE) throw IOException("Damaged ZIP entry.")
      val start = entry.headerOffset + LOCAL_HEADER + header.unsigned(26) + header.unsigned(28)
      val packed = channel.bytes(start, entry.packedSize.toIntSize()).array()
      when (entry.method) {
        0 -> packed
        8 -> {
          val inflater = Inflater(true)
          try {
            // The extra byte is what Inflater asks for when a ZIP entry has no zlib header.
            InflaterInputStream((packed + 0).inputStream(), inflater).use { it.readBytes() }
          } finally {
            inflater.end()
          }
        }
        else -> throw IOException("Unknown ZIP compression ${entry.method}.")
      }.also { if (it.size.toLong() != entry.size) throw IOException("Damaged ZIP entry.") }
    }
  }

  private fun readEntries(channel: FileChannel): Map<String, Entry> {
    val tailSize = minOf(channel.size(), END_RECORD + 0xFFFFL).toInt()
    val tail = channel.bytes(channel.size() - tailSize, tailSize)
    val end = (tailSize - END_RECORD downTo 0).firstOrNull { tail.getInt(it) == END_SIGNATURE } ?: throw IOException("No ZIP entry list.")
    val count = tail.unsigned(end + 10)
    val directory = channel.bytes(tail.unsignedInt(end + 16), tail.unsignedInt(end + 12).toIntSize())
    val found = LinkedHashMap<String, Entry>()
    var at = 0
    repeat(count) {
      if (at + CENTRAL_HEADER > directory.capacity() || directory.getInt(at) != CENTRAL_SIGNATURE) throw IOException("Damaged ZIP entry list.")
      val nameSize = directory.unsigned(at + 28)
      val name = String(directory.array(), at + CENTRAL_HEADER, nameSize, Charsets.UTF_8)
      if (!name.endsWith('/')) {
        found[EpubPath.clean(name)] = Entry(
          method = directory.unsigned(at + 10),
          packedSize = directory.unsignedInt(at + 20),
          size = directory.unsignedInt(at + 24),
          headerOffset = directory.unsignedInt(at + 42),
        )
      }
      at += CENTRAL_HEADER + nameSize + directory.unsigned(at + 30) + directory.unsigned(at + 32)
    }
    return found
  }

  private fun FileChannel.bytes(
    offset: Long,
    count: Int,
  ): ByteBuffer {
    if (offset < 0 || count < 0 || offset + count > size()) throw IOException("Damaged ZIP file.")
    val buffer = ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN)
    while (buffer.hasRemaining()) {
      if (read(buffer, offset + buffer.position()) < 0) throw IOException("The book file ends too early.")
    }
    return buffer
  }

  private fun ByteBuffer.unsigned(at: Int): Int = getShort(at).toInt() and 0xFFFF

  private fun ByteBuffer.unsignedInt(at: Int): Long = getInt(at).toLong() and 0xFFFFFFFFL

  private fun Long.toIntSize(): Int = if (this <= Int.MAX_VALUE - 8) toInt() else throw IOException("ZIP entry is too large.")

  private companion object {
    const val LOCAL_SIGNATURE = 0x04034b50
    const val CENTRAL_SIGNATURE = 0x02014b50
    const val END_SIGNATURE = 0x06054b50
    const val LOCAL_HEADER = 30
    const val CENTRAL_HEADER = 46
    const val END_RECORD = 22
  }
}
