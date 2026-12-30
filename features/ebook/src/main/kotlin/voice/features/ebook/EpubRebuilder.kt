package voice.features.ebook

import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Packs the chapters that Raven unpacked at import into an EPUB again, for a book whose original file is gone. */
internal object EpubRebuilder {

  fun canRebuild(workDir: File): Boolean = File(workDir, "META-INF/container.xml").isFile

  fun rebuild(
    workDir: File,
    output: OutputStream,
  ) {
    ZipOutputStream(output).use { zip ->
      // The EPUB standard wants this entry first and not compressed.
      val mimetype = "application/epub+zip".toByteArray()
      zip.putNextEntry(
        ZipEntry("mimetype").apply {
          method = ZipEntry.STORED
          size = mimetype.size.toLong()
          crc = CRC32().apply { update(mimetype) }.value
        },
      )
      zip.write(mimetype)
      zip.closeEntry()
      workDir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { file ->
        val name = file.relativeTo(workDir).invariantSeparatorsPath
        if (name == "mimetype" || isRavenFile(file.name)) return@forEach
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
      }
    }
  }

  private fun isRavenFile(name: String) = name == "raven_manifest.json" || name == "raven_return.txt" || name.matches(Regex("raven_chapter_\\d+\\.html"))
}
