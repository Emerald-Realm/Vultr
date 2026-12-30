package voice.core.ui.badge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgeSpinTest {

  private fun BadgeSpin.run(seconds: Int) = repeat(seconds * 60) { step(1f / 60f) }

  @Test
  fun `comes to rest on the front`() {
    val spin = BadgeSpin()
    spin.run(5)
    assertTrue(spin.resting)
    assertFalse(spin.showsBack)
  }

  @Test
  fun `a flip shows the back and a second flip shows the front`() {
    val spin = BadgeSpin()
    spin.run(5)
    spin.flip()
    spin.run(5)
    assertTrue(spin.showsBack)
    assertTrue(spin.resting)
    spin.flip()
    spin.run(5)
    assertFalse(spin.showsBack)
  }

  @Test
  fun `a fast throw also comes to rest on a face`() {
    val spin = BadgeSpin()
    spin.hold()
    spin.drag(1f, 0.5f)
    spin.release(100f)
    spin.run(15)
    assertTrue(spin.resting)
    assertEquals(0f, spin.pitch, 0f)
    assertEquals(1f, spin.size, 0f)
  }

  @Test
  fun `turns by itself after 30 seconds without a touch`() {
    val spin = BadgeSpin()
    spin.run(10)
    spin.rest(spin.secondsToSpin)
    assertTrue(spin.spinning)
    val before = spin.yaw
    spin.run(2)
    assertTrue(spin.yaw > before)
    spin.hold()
    assertFalse(spin.spinning)
  }

  @Test
  fun `a badge without animations turns over at once and never by itself`() {
    val spin = BadgeSpin(animated = false)
    spin.flip()
    assertTrue(spin.showsBack)
    spin.rest(60f)
    assertFalse(spin.spinning)
  }
}
