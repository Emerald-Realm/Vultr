package voice.features.ebook.voices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceCatalogTest {

  @Test
  fun `one download holds five female and five male voices`() {
    assertEquals(mapOf("female" to 5, "male" to 5), VoiceCatalog.voices.groupingBy { it.gender }.eachCount())
    assertTrue(VoiceModel.downloadBytes < 100_000_000)
    VoiceCatalog.voices.forEach { voice ->
      assertTrue(voice.name, VoiceModel.files.any { it.path == "voices/${voice.voiceId}.safetensors" })
    }
  }

  @Test
  fun `every voice has a sample in the app`() {
    VoiceCatalog.voices.forEach { voice ->
      assertTrue(voice.name, File("src/main/assets/" + VoicePreviewer.clipPath(voice.toSaved())).length() > 1_000)
    }
  }

  @Test
  fun `filters combine a gender and an accent`() {
    fun shown(filter: VoiceFilter) = VoiceCatalog.voices.filter(filter::matches)
    assertEquals(10, shown(VoiceFilter()).size)
    val britishMale = shown(VoiceFilter(gender = "male", accent = "British"))
    assertTrue(britishMale.isNotEmpty())
    assertTrue(britishMale.all { it.gender == "male" && it.accent == "British" })
  }
}
