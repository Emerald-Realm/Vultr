package voice.features.settings.profile

import org.junit.Assert.*
import org.junit.Test
import voice.core.data.ReaderProfile
import voice.core.data.listening.*

class ProfileViewStateTest {
  @Test fun `only completed hours award levels and books never award experience`() {
    val stats = ListeningStats(lifetimeListenedMs = 150 * LISTENING_HOUR_MS + LISTENING_HOUR_MS - 1, awardedBookIds = (1..99).map { it.toString() }.toSet())
    val state = ReaderProfile().toViewState(stats)
    assertEquals(150, state.level)
    assertEquals(150L, state.listenedHours)
    assertEquals(99, state.completedBooks)
    assertEquals(151, ReaderProfile().toViewState(stats.copy(lifetimeListenedMs = 151 * LISTENING_HOUR_MS)).level)
  }

  @Test fun `level and experience stop at a thousand while listening keeps counting`() {
    val state = ReaderProfile().toViewState(ListeningStats(lifetimeListenedMs = 1250 * LISTENING_HOUR_MS))
    assertEquals(1000, state.level)
    assertEquals(1f, state.barFraction)
    assertEquals(1250L, state.listenedHours)
    assertTrue(state.isMaxLevel)
  }

  @Test fun `experience is accumulated listening toward the next milestone`() {
    val state = ReaderProfile().toViewState(ListeningStats(lifetimeListenedMs = 27 * LISTENING_HOUR_MS))
    assertEquals(27, state.level)
    assertEquals(35, state.nextLevel)
    assertEquals(27f / 35f, state.barFraction, .00001f)
    assertEquals(1, ReaderProfile().toViewState(ListeningStats()).nextLevel)
    assertEquals(0f, ReaderProfile().toViewState(ListeningStats()).barFraction)
  }

  @Test fun `every milestone unlocks exactly at the required hour`() {
    ListeningAchievement.entries.forEach { badge ->
      assertFalse(badge.isEarned(badge.hours * LISTENING_HOUR_MS - 1))
      assertTrue(badge.isEarned(badge.hours * LISTENING_HOUR_MS))
    }
  }

  @Test fun `chosen earned badge persists while levels advance`() {
    val profile = ReaderProfile(selectedBadgeId = ListeningAchievement.GETTING_STARTED.name)
    assertEquals(ListeningAchievement.GETTING_STARTED, profile.displayBadge(1000 * LISTENING_HOUR_MS))
    assertEquals(ListeningAchievement.FIRST_LISTEN, profile.displayBadge(2 * LISTENING_HOUR_MS))
  }

  @Test fun `invalid and locked selections fall back to the highest earned badge`() {
    assertEquals(ListeningAchievement.AVID_LISTENER, ReaderProfile(selectedBadgeId = "unknown").displayBadge(100 * LISTENING_HOUR_MS))
    assertEquals(ListeningAchievement.AVID_LISTENER, ReaderProfile(selectedBadgeId = ListeningAchievement.IMMORTAL.name).displayBadge(100 * LISTENING_HOUR_MS))
    assertEquals(ListeningAchievement.FIRST_LISTEN, ReaderProfile().displayBadge(0))
  }

  @Test fun `celebrations include all newly earned badges but exclude acknowledged badges`() {
    val profile = ReaderProfile(celebratedBadgeIds = setOf(ListeningAchievement.FIRST_LISTEN.name))
    assertEquals(listOf(ListeningAchievement.GETTING_STARTED, ListeningAchievement.FINDING_RHYTHM), profile.unannouncedBadges(5 * LISTENING_HOUR_MS))
    assertEquals(emptyList<ListeningAchievement>(), profile.copy(celebratedBadgeIds = ListeningAchievement.entries.map { it.name }.toSet()).unannouncedBadges(2000 * LISTENING_HOUR_MS))
  }

  @Test fun `awarded books remain deduplicated independently of levels`() {
    assertEquals(2, ReaderProfile().toViewState(ListeningStats(awardedBookIds = setOf("a", "b", "b"))).completedBooks)
  }

  @Test fun `books read counts completed books and listening awards once each`() {
    val stats = ListeningStats(awardedBookIds = setOf("a", "b"))
    assertEquals(4, ReaderProfile().toViewState(stats, finishedBookIds = setOf("b", "c", "d")).completedBooks)
    assertEquals(3, ReaderProfile().toViewState(ListeningStats(), finishedBookIds = setOf("x", "y", "z")).completedBooks)
  }
}
