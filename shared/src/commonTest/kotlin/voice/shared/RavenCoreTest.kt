package voice.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RavenCoreTest {
    @Test
    fun recognizesAudiobookFilesCaseInsensitively() {
        assertTrue(RavenCore.isAudioFile("Project Hail Mary.M4B"))
        assertFalse(RavenCore.isAudioFile("cover.jpg"))
    }

    @Test
    fun extensionsAreSorted() = assertEquals(RavenCore.audioFileExtensions.sorted(), RavenCore.audioFileExtensions)

    @Test
    fun formatsPlaybackTime() = assertEquals("1:02:03", RavenCore.formatPlaybackTime(3_723_000, 3_723_000))

    @Test
    fun newListenerIsLevelZeroWithFirstBadgeLocked() {
        val snapshot = RavenCore.listeningProgress(listenedMs = 0, selectedBadgeId = null)
        assertEquals(0, snapshot.level)
        assertEquals(1, snapshot.nextMilestoneHours)
        assertEquals("FIRST_LISTEN", snapshot.displayBadge.id)
        assertFalse(snapshot.badges.first().earned)
    }

    @Test
    fun selectedBadgeIsShownOnlyWhenEarned() {
        val fiveHours = 5 * 3_600_000L
        assertEquals("FINDING_RHYTHM", RavenCore.listeningProgress(fiveHours, "IMMORTAL").displayBadge.id)
        assertEquals("FIRST_LISTEN", RavenCore.listeningProgress(fiveHours, "FIRST_LISTEN").displayBadge.id)
    }
}
