package voice.core.data.listening

import voice.core.data.ReaderProfile

public enum class ListeningAchievement(public val hours: Int, public val title: String) {
  FIRST_LISTEN(1, "First Listen"),
  GETTING_STARTED(3, "Getting Started"),
  FINDING_RHYTHM(5, "Finding Rhythm"),
  CURIOUS_MIND(10, "Curious Mind"),
  WANDERER(20, "Wanderer"),
  PATHFINDER(35, "Pathfinder"),
  REGULAR(50, "Regular"),
  DEVOTED(75, "Devoted"),
  AVID_LISTENER(100, "Avid Listener"),
  SEASONED(150, "Seasoned"),
  CONNOISSEUR(250, "Connoisseur"),
  VIRTUOSO(400, "Virtuoso"),
  LUMINARY(500, "Luminary"),
  MASTERMIND(750, "Mastermind"),
  IMMORTAL(1000, "Immortal");

  public fun isEarned(listenedMs: Long): Boolean = listenedMs >= hours * LISTENING_HOUR_MS
}

public const val LISTENING_HOUR_MS: Long = 3_600_000L
public const val MAX_LISTENING_LEVEL: Int = 1000

public data class ListeningProgress(public val listenedMs: Long) {
  public val level: Int get() = (listenedMs.coerceAtLeast(0L) / LISTENING_HOUR_MS).coerceAtMost(MAX_LISTENING_LEVEL.toLong()).toInt()
  public val isMaxLevel: Boolean get() = level == MAX_LISTENING_LEVEL
  public val fraction: Float get() = (listenedMs.coerceIn(0L, MAX_LISTENING_LEVEL * LISTENING_HOUR_MS) / (MAX_LISTENING_LEVEL * LISTENING_HOUR_MS).toFloat())
  public val nextMilestoneHours: Int get() = ListeningAchievement.entries.firstOrNull { it.hours > level }?.hours ?: MAX_LISTENING_LEVEL
  public val milestoneFraction: Float get() = (listenedMs.coerceAtLeast(0L) / (nextMilestoneHours * LISTENING_HOUR_MS).toFloat()).coerceAtMost(1f)
  public val earned: List<ListeningAchievement> get() = ListeningAchievement.entries.filter { it.isEarned(listenedMs) }
}

public fun ReaderProfile.displayBadge(listenedMs: Long): ListeningAchievement =
  ListeningAchievement.entries.firstOrNull { it.name == selectedBadgeId && it.isEarned(listenedMs) }
    ?: ListeningProgress(listenedMs).earned.lastOrNull()
    ?: ListeningAchievement.FIRST_LISTEN

public fun ReaderProfile.unannouncedBadges(listenedMs: Long): List<ListeningAchievement> =
  ListeningProgress(listenedMs).earned.filterNot { it.name in celebratedBadgeIds }
